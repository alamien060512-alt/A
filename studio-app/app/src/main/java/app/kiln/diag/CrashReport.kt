package app.kiln.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Explains an unexpected close. Android records why each of the app's processes ended (a Java
 * crash, a native crash, being killed for memory...), and a Java crash also leaves its stack trace.
 * On the next launch Kiln shows that, with a Copy button, so a problem can be reported exactly.
 * Nothing is sent anywhere.
 */
object CrashReport {
    fun reasonName(reason: Int) = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
        ApplicationExitInfo.REASON_ANR -> "Not responding (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Killed: low memory"
        ApplicationExitInfo.REASON_SIGNALED -> "Killed by a signal"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Used too many resources"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Failed to start"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "A service it needed died"
        ApplicationExitInfo.REASON_EXIT_SELF -> "Exited normally"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "Closed by the user"
        ApplicationExitInfo.REASON_USER_STOPPED -> "Stopped by the user"
        else -> "Other ($reason)"
    }

    /** Which exits are worth showing. Closing the app, updating it, or Kiln ending its own picture process on purpose are not. */
    fun isUnexpected(reason: Int, status: Int, process: String): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE, ApplicationExitInfo.REASON_DEPENDENCY_DIED -> true
        // The picture process ends itself with a kill signal when it is let go of; the main process being signalled is unexpected.
        ApplicationExitInfo.REASON_SIGNALED -> !(process.endsWith(":sd") && status == 9)
        else -> false
    }

    private val crashFile = "last-crash.txt"

    /** Remembers the stack trace of a Java crash (the process is about to end). */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val dir = context.filesDir
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { File(dir, crashFile).writeText("Thread: ${t.name}\n" + e.stackTraceToString().take(8000)) }
            previous?.uncaughtException(t, e)
        }
    }

    /** A report for exits since the last time this was called, or null if there was nothing unexpected. */
    fun collect(context: Context): String? = runCatching {
        val prefs = context.getSharedPreferences("diag", Context.MODE_PRIVATE)
        val seen = prefs.getLong("lastExit", 0L)
        val am = context.getSystemService(ActivityManager::class.java)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 10).filter { it.timestamp > seen }
        if (exits.isNotEmpty()) prefs.edit().putLong("lastExit", exits.maxOf { it.timestamp }).apply()
        val bad = exits.filter { isUnexpected(it.reason, it.status, it.processName) }
        val javaStack = File(context.filesDir, crashFile).takeIf { it.exists() }?.let { f -> f.readText().also { f.delete() } }
        if (bad.isEmpty() && javaStack == null) return@runCatching null
        buildString {
            appendLine("Kiln closed unexpectedly.")
            bad.forEach { e ->
                appendLine()
                appendLine("${DateFormat.getDateTimeInstance().format(Date(e.timestamp))} · ${e.processName}")
                appendLine("Reason: ${reasonName(e.reason)} (status ${e.status})")
                if (!e.description.isNullOrBlank()) appendLine("Detail: ${e.description}")
                appendLine("Memory when it ended: ${e.rss / 1024} MB resident, ${e.pss / 1024} MB proportional")
                if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                    runCatching { e.traceInputStream?.use { it.readNBytes(24_000) } }.getOrNull()
                        ?.let { String(it, Charsets.ISO_8859_1).filter { c -> c == '\n' || c in ' '..'~' }.lineSequence().filter { l -> l.length > 3 }.take(40).joinToString("\n") }
                        ?.takeIf { it.isNotBlank() }?.let { appendLine("Native trace:"); appendLine(it) }
                }
            }
            if (javaStack != null) { appendLine(); appendLine("Java stack trace:"); appendLine(javaStack) }
            appendLine()
            append("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}")
        }
    }.getOrNull()
}
