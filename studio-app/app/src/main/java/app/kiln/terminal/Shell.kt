package app.kiln.terminal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.concurrent.TimeUnit

data class CommandResult(val exitCode: Int?, val output: String, val timedOut: Boolean)

/**
 * A real shell (Android's /system/bin/sh with toybox) running as Kiln's own app user, in a
 * project folder. It has exactly the app's permissions: it can't reach other apps' data
 * or system files. There is no root and no package manager.
 */
class ShellSession(val cwd: File, private val scope: CoroutineScope, private val env: Map<String, String>) {
    private val _output = MutableStateFlow("")
    val output: StateFlow<String> = _output.asStateFlow()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private var process: Process? = null

    private fun append(s: String) {
        val v = _output.value + s
        _output.value = if (v.length > MaxBuffer) v.takeLast(MaxBuffer) else v
    }

    fun start() {
        if (process?.isAlive == true) return
        val pb = ProcessBuilder(Sh).directory(cwd).redirectErrorStream(true)
        pb.environment().putAll(env)
        val p = pb.start()
        process = p
        _running.value = true
        append("Shell started in ${cwd.name}. Commands run with Kiln's app permissions.\n")
        scope.launch(Dispatchers.IO) {
            val buf = ByteArray(8192)
            val inp = p.inputStream
            while (true) {
                val n = runCatching { inp.read(buf) }.getOrDefault(-1)
                if (n < 0) break
                append(String(buf, 0, n, Charsets.UTF_8))
            }
            val code = runCatching { p.waitFor() }.getOrNull()
            append("\n[shell exited${code?.let { " with code $it" } ?: ""}]\n")
            _running.value = false
        }
    }

    fun send(line: String) {
        val p = process ?: return start().also { send(line) }
        if (!p.isAlive) { start(); return send(line) }
        append("$ $line\n")
        runCatching { p.outputStream.apply { write((line + "\n").toByteArray()); flush() } }
    }

    /** Ctrl-C: interrupts what the shell is running, not the shell itself. */
    fun interrupt() {
        val pid = process?.let { pidOf(it) } ?: return
        runCatching { Runtime.getRuntime().exec(arrayOf(Sh, "-c", "pkill -INT -P $pid")).waitFor(2, TimeUnit.SECONDS) }
        append("^C\n")
    }

    fun clear() { _output.value = "" }

    fun close() { process?.destroy(); process = null }

    companion object {
        const val MaxBuffer = 200_000
        /** Android's shell; /bin/sh only when running in JVM tests. */
        val Sh: String = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "/bin/sh"

        private fun pidOf(p: Process): Long? = runCatching {
            p.javaClass.getDeclaredField("pid").apply { isAccessible = true }.getInt(p).toLong()
        }.getOrNull()

        /** One command with a time limit, for the agent and build tasks. Output is capped. */
        suspend fun run(cwd: File, command: String, env: Map<String, String>, timeoutSeconds: Long = 120, onOutput: ((String) -> Unit)? = null): CommandResult =
            withContext(Dispatchers.IO) {
                val pb = ProcessBuilder(Sh, "-c", command).directory(cwd).redirectErrorStream(true)
                pb.environment().putAll(env)
                val p = pb.start()
                p.outputStream.close()
                val out = StringBuilder()
                val reader = Thread {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = runCatching { p.inputStream.read(buf) }.getOrDefault(-1)
                        if (n < 0) break
                        val s = String(buf, 0, n, Charsets.UTF_8)
                        synchronized(out) { if (out.length < 400_000) out.append(s) }
                        onOutput?.invoke(s)
                    }
                }.apply { start() }
                // Poll so that cancelling the coroutine (Stop) kills the process.
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
                var finished = false
                try {
                    while (!finished && System.nanoTime() < deadline) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        finished = p.waitFor(200, TimeUnit.MILLISECONDS)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    p.destroyForcibly(); throw e
                }
                if (!finished) p.destroyForcibly()
                reader.join(2000)
                CommandResult(if (finished) p.exitValue() else null, synchronized(out) { out.toString() }, !finished)
            }
    }
}
