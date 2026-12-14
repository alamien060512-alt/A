package app.kiln

import app.kiln.chat.ChatExport
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.Role
import app.kiln.data.ConversationEntity
import app.kiln.data.MessageEntity
import app.kiln.providers.OpenAiCompatibleClient
import app.kiln.providers.ProviderException
import app.kiln.providers.RemoteEvent
import app.kiln.providers.RemoteSampling
import java.io.BufferedInputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderAndExportTest {
    private lateinit var server: ServerSocket
    @Volatile private var lastAuth: String? = null
    @Volatile private var lastBody: String? = null
    private val base get() = "http://127.0.0.1:${server.localPort}/v1"

    /** Minimal HTTP/1.1 server: one request per connection, enough for the client under test. */
    @Before fun start() {
        server = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { handle(it) }
            }
        }
    }

    private fun handle(sock: Socket) {
        val input = BufferedInputStream(sock.getInputStream())
        fun line(): String { val sb = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
        val request = line()
        val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        lastAuth = headers["authorization"]
        val len = headers["content-length"]?.toInt() ?: 0
        val body = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) break; o += n } }
        val out = sock.getOutputStream()
        fun respond(code: Int, type: String, payload: String) {
            val b = payload.toByteArray()
            out.write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(b); out.flush()
        }
        when {
            request.startsWith("GET /v1/models") -> respond(200, "application/json", """{"data":[{"id":"qwen"},{"id":"llama"}]}""")
            request.startsWith("POST /v1/chat/completions") -> {
                lastBody = body.decodeToString()
                if (JSONObject(lastBody!!).getString("model") == "bad") respond(404, "application/json", """{"error":{"message":"model not found"}}""")
                else respond(200, "text/event-stream", listOf(
                    """{"choices":[{"delta":{"role":"assistant"}}]}""",
                    """{"choices":[{"delta":{"content":"Hel"}}]}""",
                    """{"choices":[{"delta":{"content":"lo 🔥"},"finish_reason":null}]}""",
                    """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
                    """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":3}}""",
                    "[DONE]",
                ).joinToString("") { "data: $it\n\n" })
            }
            else -> respond(404, "text/plain", "no")
        }
    }

    @After fun stop() = server.close()

    private val client = OpenAiCompatibleClient { 10 }
    private val sampling = RemoteSampling(0.5f, 0.9f, 64, 7, listOf("END"))

    @Test fun `streams deltas, usage and finish reason`() = runBlocking {
        val events = client.streamChat(base, "sk-test", "qwen", listOf(PromptMessage(Role.User, "hi")), sampling).toList()
        val text = events.filterIsInstance<RemoteEvent.Text>().joinToString("") { it.text }
        assertEquals("Hello 🔥", text)
        val done = events.last() as RemoteEvent.Done
        assertEquals(12L, done.promptTokens); assertEquals(3L, done.completionTokens); assertEquals("stop", done.finishReason)
        assertEquals("Bearer sk-test", lastAuth)
        val body = JSONObject(lastBody!!)
        assertEquals(true, body.getBoolean("stream")); assertEquals(64, body.getInt("max_tokens")); assertEquals(7, body.getInt("seed"))
        assertEquals("user", body.getJSONArray("messages").getJSONObject(0).getString("role"))
    }

    @Test fun `no key means no authorization header`() = runBlocking {
        client.streamChat(base, null, "qwen", listOf(PromptMessage(Role.User, "hi")), sampling).toList()
        assertNull(lastAuth)
    }

    @Test fun `server errors surface the provider message`() = runBlocking {
        val e = runCatching { client.streamChat(base, null, "bad", listOf(PromptMessage(Role.User, "hi")), sampling).toList() }.exceptionOrNull()
        assertTrue(e is ProviderException)
        assertTrue(e!!.message!!.contains("404") && e.message!!.contains("model not found"))
    }

    @Test fun `lists models`() = runBlocking {
        assertEquals(listOf("qwen", "llama"), client.listModels(base, "k"))
    }

    @Test fun `export and import round trip with fresh ids and branches kept`() {
        val c = ConversationEntity("c1", "Trip", 1, 2, folder = "Work", tags = "a, b", systemPrompt = "be brief", activeLeafId = "a2")
        val msgs = listOf(
            MessageEntity("u1", "c1", null, "user", "Hi", 10),
            MessageEntity("a1", "c1", "u1", "assistant", "Hello", 11, location = "Local", modelLabel = "Qwen"),
            MessageEntity("a2", "c1", "u1", "assistant", "Hey there", 12, location = "Lan", modelLabel = "Server"),
        )
        val (c2, m2) = ChatExport.fromJson(ChatExport.toJson(c, msgs))
        assertNotEquals("c1", c2.id)
        assertEquals(3, m2.size)
        assertTrue(m2.all { it.conversationId == c2.id && it.id !in setOf("u1", "a1", "a2") })
        val root = m2.single { it.parentId == null }
        assertEquals(2, m2.count { it.parentId == root.id })
        assertEquals("Hey there", m2.single { it.id == c2.activeLeafId }.content)
        assertEquals("be brief", c2.systemPrompt); assertEquals("Work", c2.folder)
        val md = ChatExport.toMarkdown(c, msgs)
        assertTrue(md.contains("Hey there") && !md.contains("**Assistant (Qwen"))
    }

    @Test fun `import rejects foreign json`() {
        assertTrue(runCatching { ChatExport.fromJson("""{"messages":[]}""") }.isFailure)
    }
}
