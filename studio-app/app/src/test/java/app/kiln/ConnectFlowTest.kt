package app.kiln

import androidx.test.core.app.ApplicationProvider
import app.kiln.automation.AutomationService
import app.kiln.automation.AutomationTask
import app.kiln.build.BuildTask
import app.kiln.core.agent.ToolCall
import app.kiln.core.agent.ToolRisk
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.settings.Settings
import app.kiln.mcp.McpService
import app.kiln.mcp.McpStatus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** MCP over Streamable HTTP, the Build Manager and Automation, against local fakes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectFlowTest {
    private lateinit var server: ServerSocket
    private val seen = mutableListOf<Pair<Map<String, String>, JSONObject>>()

    @Before fun start() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { s ->
                    val input = BufferedInputStream(s.getInputStream())
                    fun line(): String { val sb = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                    val path = line().split(' ')[1]
                    val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val len = headers["content-length"]?.toInt() ?: 0
                    val body = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) break; o += n } }.decodeToString()
                    val out = s.getOutputStream()
                    fun reply(code: Int, type: String, text: String, extra: String = "") {
                        val b = text.toByteArray()
                        out.write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\n${extra}Connection: close\r\n\r\n".toByteArray()); out.write(b); out.flush()
                    }
                    if (path.endsWith("/chat/completions")) {
                        reply(200, "text/event-stream", listOf(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", "Daily note")))).toString(), "[DONE]").joinToString("") { "data: $it\n\n" })
                        return@use
                    }
                    val req = JSONObject(body)
                    synchronized(seen) { seen += headers to req }
                    val id = req.opt("id")
                    when (req.optString("method")) {
                        "initialize" -> reply(200, "application/json", JSONObject().put("jsonrpc", "2.0").put("id", id).put("result",
                            JSONObject().put("protocolVersion", McpService.ProtocolVersion).put("serverInfo", JSONObject().put("name", "fake-mcp"))).toString(), "Mcp-Session-Id: s-1\r\n")
                        "notifications/initialized" -> reply(202, "application/json", "")
                        "tools/list" -> {
                            val props = JSONObject().put("a", JSONObject().put("type", "integer")).put("b", JSONObject().put("type", "integer"))
                            val tool = JSONObject().put("name", "add").put("description", "Adds numbers")
                                .put("inputSchema", JSONObject().put("type", "object").put("properties", props))
                            val res = JSONObject().put("tools", JSONArray().put(tool))
                            reply(200, "application/json", JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", res).toString())
                        }
                        // Answer tools/call as an SSE stream, with a progress notification first.
                        "tools/call" -> {
                            val a = req.getJSONObject("params").getJSONObject("arguments")
                            val sum = a.getLong("a") + a.getLong("b")
                            reply(200, "text/event-stream",
                                "data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\",\"params\":{}}\n\n" +
                                "data: " + JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", JSONObject().put("content",
                                    JSONArray().put(JSONObject().put("type", "text").put("text", "sum=$sum")))).toString() + "\n\n")
                        }
                        else -> reply(200, "application/json", JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", JSONObject().put("code", -32601).put("message", "no")).toString())
                    }
                }
            }
        }
    }

    @After fun stop() { server.close(); ApplicationProvider.getApplicationContext<KilnApp>().db.close() }

    private suspend fun mode(app: KilnApp, m: String) {
        app.settingsRepo.set(Settings.processingMode, m)
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != m) kotlinx.coroutines.delay(20) }
    }

    @Test fun mcpToolsReachTheAgentWithTypedArgsAndSession() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        mode(app, "lan")
        val s = app.mcp.save(null, "Calc", "http://127.0.0.1:${server.localPort}/mcp", ProcessingLocation.Lan, null)
        val st = app.mcp.refresh(s)
        assertTrue(st.toString(), st is McpStatus.Ready)
        assertEquals("fake-mcp", (st as McpStatus.Ready).serverName)

        val spec = app.toolProviders.flatMap { it.tools() }.single { it.name == "mcp_calc__add" }
        assertEquals(ToolRisk.Network, spec.risk)
        assertEquals(setOf("a", "b"), spec.params.keys)

        assertEquals("sum=5", app.mcp.call(ToolCall("mcp_calc__add", mapOf("a" to "2", "b" to "3"))))
        val (h, call) = seen.last()
        assertEquals("s-1", h["mcp-session-id"])
        assertEquals(2, call.getJSONObject("params").getJSONObject("arguments").get("a"))

        // Local-only mode blocks MCP servers too.
        mode(app, "local")
        val before = seen.size
        val r = runCatching { app.mcp.call(ToolCall("mcp_calc__add", mapOf("a" to "1", "b" to "1"))) }
        assertTrue(r.exceptionOrNull()?.message.orEmpty().startsWith("Blocked"))
        assertEquals(before, seen.size)
    }

    @Test fun typedArgumentConversion() {
        val schema = JSONObject("""{"properties":{"n":{"type":"number"},"f":{"type":"boolean"},"l":{"type":"array"},"o":{"type":"object"},"s":{"type":"string"}}}""")
        val o = McpService.typed(schema, mapOf("n" to "1.5", "f" to "true", "l" to "x, y", "o" to "{\"k\":1}", "s" to "12"))
        assertEquals(1.5, o.get("n")); assertEquals(true, o.get("f")); assertEquals("y", o.getJSONArray("l").get(1))
        assertEquals(1, o.getJSONObject("o").get("k")); assertEquals("12", o.get("s"))
    }

    @Test fun buildTasksRunStreamAndLog() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val p = app.projects.create("buildme", "python")
        assertTrue(app.builds.suggestions(p).any { it.command == "python3 main.py" })
        val t = BuildTask("Echo", "echo building; echo oops 1>&2; exit 3")
        app.builds.saveTasks(p, listOf(t))
        assertEquals(listOf(t), app.builds.tasks(p))
        app.builds.run(p, t)
        val r = withTimeout(15_000) { while (app.builds.current.value?.logFile == null) kotlinx.coroutines.delay(20); app.builds.current.value!! }
        assertEquals(3, r.exitCode)
        assertTrue(r.output.contains("building") && r.output.contains("oops"))
        assertEquals("Failed (exit 3)", r.status)
        assertTrue(app.builds.history(p).single().readText().contains("$ echo building"))

        // Stop kills a long command.
        app.builds.run(p, BuildTask("Sleep", "sleep 30"))
        kotlinx.coroutines.delay(300)
        val t0 = System.currentTimeMillis()
        app.builds.stop()
        val s = withTimeout(10_000) { while (app.builds.current.value?.running != false) kotlinx.coroutines.delay(20); app.builds.current.value!! }
        assertTrue(s.stopped)
        assertTrue(System.currentTimeMillis() - t0 < 5000)
    }

    @Test fun automationRunsThroughTheGatewayAndKeepsResults() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        mode(app, "lan")
        val p = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true)
        val t = AutomationTask(app.automation.newId(), "Note", "Write a note for {date}", "provider:${p.id}", 0, requireCharging = false, enabled = true, notify = false)
        app.automation.save(t)
        val r = app.automation.execute(app, t.id)!!
        assertEquals(null, r.error)
        assertEquals("Daily note", r.output)
        assertEquals(listOf("Daily note"), app.automation.results(t.id).map { it.output })
        assertTrue(!AutomationService.expand("x {date} {time}", 0).contains("{"))

        mode(app, "local")
        val blocked = app.automation.execute(app, t.id)!!
        assertTrue(blocked.error!!.startsWith("Blocked"))
        assertEquals(2, app.automation.results(t.id).size)
    }
}
