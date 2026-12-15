package app.kiln

import androidx.test.core.app.ApplicationProvider
import app.kiln.agent.ActionState
import app.kiln.agent.AgentStep
import app.kiln.agent.RunStatus
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.settings.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A full agent run against a real project with a scripted model behind a fake
 * OpenAI-compatible LAN server: read, approve an edit, run a command, answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AgentFlowTest {
    private lateinit var server: ServerSocket
    private val turn = AtomicInteger(0)
    private val requests = mutableListOf<String>()

    private var script = listOf(
        "Let me look first.\n```tool\n{\"tool\": \"read_file\", \"path\": \"main.py\"}\n```",
        "```tool\n{\"tool\": \"edit_file\", \"path\": \"main.py\", \"find\": \"Hello from demo\", \"replace\": \"Hello, agent\"}\n```",
        "```tool\n{\"tool\": \"run_command\", \"command\": \"cat main.py | grep -c agent\"}\n```",
        "Changed the greeting in main.py.",
    )

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { s ->
                    val input = BufferedInputStream(s.getInputStream())
                    fun line(): String { val sb = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                    line()
                    val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val len = headers["content-length"]?.toInt() ?: 0
                    val body = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) break; o += n } }
                    synchronized(requests) { requests += body.decodeToString() }
                    val reply = script[minOf(turn.getAndIncrement(), script.lastIndex)]
                    val sse = listOf(JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("delta", JSONObject().put("content", reply)))).toString(), "[DONE]")
                        .joinToString("") { "data: $it\n\n" }.toByteArray()
                    s.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${sse.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(sse); flush()
                    }
                }
            }
        }
    }

    @After fun stop() { server.close(); ApplicationProvider.getApplicationContext<KilnApp>().db.close() }

    @Test fun agentReadsEditsRunsAndAnswers() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        app.settingsRepo.set(Settings.processingMode, "lan")
        app.settingsRepo.set(Settings.agentPermission, "read")
        val provider = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true)
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != "lan") kotlinx.coroutines.delay(20) }
        val project = app.projects.create("demo", "python")

        app.agent.start(project, "provider:${provider.id}", "Change the greeting", continueRun = false)

        suspend fun waitFor(cond: (app.kiln.agent.AgentRun) -> Boolean) = withTimeout(20_000) {
            while (true) { val r = app.agent.run.value; if (r != null && cond(r)) return@withTimeout r; kotlinx.coroutines.delay(20) }
            @Suppress("UNREACHABLE_CODE") error("")
        }
        // The read runs on its own (mode "read freely"); the edit must wait for approval.
        var r = waitFor { it.status == RunStatus.WaitingForYou }
        val edit = r.steps.last() as AgentStep.Action
        assertEquals("edit_file", edit.call.tool)
        assertTrue("diff preview shown", edit.preview!!.any { it.op == '+' && "Hello, agent" in it.text })
        assertTrue("not written before approval", "Hello from demo" in project.fs.read("main.py"))
        app.agent.approve(true)
        // The command always needs approval too.
        r = waitFor { it.status == RunStatus.WaitingForYou && (it.steps.last() as? AgentStep.Action)?.call?.tool == "run_command" }
        app.agent.approve(true)
        r = waitFor { it.status == RunStatus.Finished }

        assertTrue("Hello, agent" in project.fs.read("main.py"))
        val actions = r.steps.filterIsInstance<AgentStep.Action>()
        assertEquals(listOf(ActionState.Done, ActionState.Done, ActionState.Done), actions.map { it.state })
        assertTrue("command output returned: ${actions[2].output}", actions[2].output!!.startsWith("1"))
        assertEquals("Changed the greeting in main.py.", (r.steps.last() as AgentStep.Answer).text)
        // The model saw the file content (with line numbers) after reading it.
        assertTrue(synchronized(requests) { requests[1] }.contains("1| def main():"))
        assertTrue(java.io.File(project.dir, ".kiln/agent-log.md").readText().contains("Change the greeting"))
        // Undo restores the original.
        assertEquals(1, app.agent.undoRun())
        assertTrue("Hello from demo" in project.fs.read("main.py"))
    }

    @Test fun repeatedCallsAreStoppedAndGitToolsHiddenOutsideRepos() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        app.settingsRepo.set(Settings.processingMode, "lan")
        app.settingsRepo.set(Settings.agentPermission, "read")
        val provider = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true)
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != "lan") kotlinx.coroutines.delay(20) }
        val project = app.projects.create("loopy", "empty")
        script = listOf("```tool\n{\"tool\": \"git_status\"}\n```")   // the model repeats this forever

        app.agent.start(project, "provider:${provider.id}", "Check git", continueRun = false)
        val r = withTimeout(20_000) {
            while (true) { val r = app.agent.run.value; if (r != null && r.status == RunStatus.Stopped) return@withTimeout r; kotlinx.coroutines.delay(20) }
            @Suppress("UNREACHABLE_CODE") error("")
        }
        assertTrue(r.steps.filterIsInstance<AgentStep.Problem>().any { "repeating" in it.text })
        assertTrue("stopped early, not at the step limit", r.toolCalls <= 2)
        // Not a Git repository: the Git tools are not offered to the model at all.
        val system = org.json.JSONObject(synchronized(requests) { requests.first() }).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue("- git_status" !in system && "- list_files" in system)
    }

    @Test fun codePastedInAnAnswerIsNotSilentlyLost() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        app.settingsRepo.set(Settings.processingMode, "lan")
        app.settingsRepo.set(Settings.agentPermission, "edit")
        val provider = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true)
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != "lan") kotlinx.coroutines.delay(20) }
        val project = app.projects.create("site", "empty")
        script = listOf(
            "Here is the page:\n**index.html**\n```html\n<h1>Hi</h1>\n```",   // pasted, not saved
            "```tool\n{\"tool\": \"write_file\", \"path\": \"index.html\", \"content\": \"<h1>Hi</h1>\\n\"}\n```",
            "Saved index.html.",
        )
        app.agent.start(project, "provider:${provider.id}", "make a website", continueRun = false)
        val r = withTimeout(20_000) {
            while (true) { val r = app.agent.run.value; if (r != null && r.status == RunStatus.Finished) return@withTimeout r; kotlinx.coroutines.delay(20) }
            @Suppress("UNREACHABLE_CODE") error("")
        }
        assertTrue(r.steps.filterIsInstance<AgentStep.Problem>().any { "saved nothing" in it.text })
        assertTrue("<h1>Hi</h1>" in project.fs.read("index.html"))
        val prompt = org.json.JSONObject(synchronized(requests) { requests.first() }).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue("write_file" in prompt && "Never just describe changes" in prompt)
    }
}
