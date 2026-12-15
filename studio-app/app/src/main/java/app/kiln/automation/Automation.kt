package app.kiln.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.kiln.KilnApp
import app.kiln.MainActivity
import app.kiln.R
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class AutomationTask(
    val id: String,
    val name: String,
    val prompt: String,
    /** Model ref as in the gateway; blank = first local model. */
    val modelRef: String,
    /** 0 = run only on demand. WorkManager's minimum is 15 minutes. */
    val intervalMinutes: Int,
    val requireCharging: Boolean,
    val enabled: Boolean,
    val notify: Boolean = true,
)

data class AutomationResult(val at: Long, val ms: Long, val output: String, val error: String?)

/**
 * Automation Center: saved prompts that run on a schedule (WorkManager) or on demand,
 * through the same model gateway as everything else (processing mode enforced). Results
 * are kept on the device; a notification says when one finishes.
 */
class AutomationService(private val context: Context) {
    private val dir = File(context.filesDir, "automation").apply { mkdirs() }
    private val _tasks = MutableStateFlow(load())
    val tasks: StateFlow<List<AutomationTask>> = _tasks.asStateFlow()
    private val _running = MutableStateFlow<Set<String>>(emptySet())
    val running: StateFlow<Set<String>> = _running.asStateFlow()
    private val _resultsVersion = MutableStateFlow(0)
    val resultsVersion: StateFlow<Int> = _resultsVersion.asStateFlow()

    fun save(t: AutomationTask) {
        val list = _tasks.value.filter { it.id != t.id } + t
        persist(list)
        schedule(t)
    }

    fun delete(t: AutomationTask) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(t.id))
        File(dir, "${t.id}.results.json").delete()
        persist(_tasks.value.filter { it.id != t.id })
    }

    fun newId() = UUID.randomUUID().toString()

    fun runNow(t: AutomationTask) {
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<AutomationWorker>().setInputData(workDataOf("id" to t.id)).build())
    }

    private fun schedule(t: AutomationTask) {
        val wm = WorkManager.getInstance(context)
        if (!t.enabled || t.intervalMinutes <= 0) { wm.cancelUniqueWork(uniqueName(t.id)); return }
        val req = PeriodicWorkRequestBuilder<AutomationWorker>(t.intervalMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setInputData(workDataOf("id" to t.id))
            .setInitialDelay(t.intervalMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiresCharging(t.requireCharging).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(uniqueName(t.id), ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun results(id: String): List<AutomationResult> = runCatching {
        val a = JSONArray(File(dir, "$id.results.json").readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { AutomationResult(it.getLong("at"), it.getLong("ms"), it.getString("output"), it.optString("error").ifEmpty { null }) }
    }.getOrDefault(emptyList())

    /** Runs [id] now in the calling coroutine. Used by the worker and by tests. */
    suspend fun execute(app: KilnApp, id: String): AutomationResult? {
        val t = _tasks.value.firstOrNull { it.id == id } ?: return null
        _running.value = _running.value + id
        val start = System.currentTimeMillis()
        val r = try {
            val out = app.gateway.ask(t.modelRef.ifBlank { null }, listOf(PromptMessage(Role.User, expand(t.prompt, start))))
            AutomationResult(start, System.currentTimeMillis() - start, out, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            AutomationResult(start, System.currentTimeMillis() - start, "", "Stopped")
        } catch (e: Exception) {
            AutomationResult(start, System.currentTimeMillis() - start, "", e.message ?: e.toString())
        } finally { _running.value = _running.value - id }
        val list = (listOf(r) + results(id)).take(50)
        File(dir, "$id.results.json").writeText(JSONArray().apply {
            list.forEach { put(JSONObject().put("at", it.at).put("ms", it.ms).put("output", it.output).put("error", it.error ?: "")) }
        }.toString())
        _resultsVersion.value++
        if (t.notify) notifyDone(t, r)
        return r
    }

    private fun notifyDone(t: AutomationTask, r: AutomationResult) {
        val nm = context.getSystemService(NotificationManager::class.java)
        ensureChannel(context)
        val pi = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java).putExtra("route", "automation"), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(t.id.hashCode(), Notification.Builder(context, Channel).setSmallIcon(R.drawable.ic_stat_kiln)
                .setContentTitle(if (r.error == null) "${t.name} finished" else "${t.name} failed")
                .setContentText((r.error ?: r.output).take(200)).setStyle(Notification.BigTextStyle().bigText((r.error ?: r.output).take(1000)))
                .setContentIntent(pi).setAutoCancel(true).build())
        }
    }

    private fun persist(list: List<AutomationTask>) {
        _tasks.value = list.sortedBy { it.name.lowercase() }
        File(dir, "tasks.json").writeText(JSONArray().apply {
            list.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("prompt", it.prompt).put("model", it.modelRef)
                .put("interval", it.intervalMinutes).put("charging", it.requireCharging).put("enabled", it.enabled).put("notify", it.notify)) }
        }.toString())
    }

    private fun load(): List<AutomationTask> = runCatching {
        val a = JSONArray(File(dir, "tasks.json").readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            AutomationTask(it.getString("id"), it.getString("name"), it.getString("prompt"), it.optString("model"), it.optInt("interval"),
                it.optBoolean("charging"), it.optBoolean("enabled", true), it.optBoolean("notify", true))
        }
    }.getOrDefault(emptyList())

    companion object {
        const val Channel = "automation"
        fun uniqueName(id: String) = "automation-$id"

        /** {date} and {time} in a prompt are replaced at run time. */
        fun expand(prompt: String, at: Long): String {
            val d = java.util.Date(at)
            return prompt.replace("{date}", java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(d))
                .replace("{time}", java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(d))
        }

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(Channel) == null)
                nm.createNotificationChannel(NotificationChannel(Channel, "Automation results", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }
}

/** Runs one automation as foreground work, so a long local generation is not killed. */
class AutomationWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as KilnApp
        val id = inputData.getString("id") ?: return Result.failure()
        runCatching { setForeground(getForegroundInfo()) }
        app.automation.execute(app, id)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        AutomationService.ensureChannel(applicationContext)
        val n = Notification.Builder(applicationContext, AutomationService.Channel).setSmallIcon(R.drawable.ic_stat_kiln)
            .setContentTitle("Running an automation…").setOngoing(true).build()
        return if (Build.VERSION.SDK_INT >= 34) ForegroundInfo(7301, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else ForegroundInfo(7301, n)
    }
}
