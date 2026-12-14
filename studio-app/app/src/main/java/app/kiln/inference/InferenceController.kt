package app.kiln.inference

import android.content.Context
import android.os.PowerManager
import app.kiln.core.model.ModelCompatibility
import app.kiln.core.settings.ResourceProfile
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.hardware.HardwareReport
import app.kiln.llama.LlamaEngine
import app.kiln.llama.LlamaException
import app.kiln.llama.LoadParams
import app.kiln.llama.LoadedModel
import app.kiln.models.InstalledModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Decides how models are loaded (from settings and measured hardware), keeps
 * a single model resident, unloads it when idle, and watches thermal status.
 */
class InferenceController(
    context: Context,
    val engine: LlamaEngine,
    private val settings: StateFlow<SettingsSnapshot>,
    private val hardware: StateFlow<HardwareReport?>,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    @Volatile private var lastUsed = System.currentTimeMillis()
    @Volatile var busy = false

    private val _thermal = MutableStateFlow(PowerManager.THERMAL_STATUS_NONE)
    val thermalStatus: StateFlow<Int> = _thermal.asStateFlow()

    init {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        _thermal.value = pm.currentThermalStatus
        pm.addThermalStatusListener(context.mainExecutor) { status ->
            _thermal.value = status
            if (status >= PowerManager.THERMAL_STATUS_SEVERE && settings.value[Settings.pauseWhenHot]) engine.stop()
        }
        scope.launch {
            while (true) {
                delay(60_000)
                val minutes = settings.value[Settings.idleUnloadMinutes].toIntOrNull() ?: 0
                if (minutes > 0 && !busy && engine.loaded != null && System.currentTimeMillis() - lastUsed > minutes * 60_000L) {
                    lock.withLock { engine.unload() }
                }
            }
        }
    }

    fun touch() { lastUsed = System.currentTimeMillis() }

    val tooHot: Boolean get() = settings.value[Settings.pauseWhenHot] && thermalStatus.value >= PowerManager.THERMAL_STATUS_SEVERE

    fun loadParams(): LoadParams {
        val s = settings.value
        val hw = hardware.value
        val r = ResourceProfile.resolve(
            s[Settings.profile], hw?.cores ?: Runtime.getRuntime().availableProcessors(), hw?.fastCores ?: 4,
            s[Settings.threads], s[Settings.batchSize].toInt(),
        )
        return LoadParams(
            contextLength = s[Settings.contextLength].toInt(),
            threads = r.threads,
            batchSize = r.batch,
            useMmap = s[Settings.useMmap],
            flashAttention = s[Settings.flashAttention].toInt(),
        )
    }

    /** Loads [model] unless it is already loaded with the same parameters. */
    suspend fun ensureLoaded(model: InstalledModel, availableRam: Long?): LoadedModel = lock.withLock {
        touch()
        val params = loadParams()
        engine.loaded?.let { if (it.path == model.file.absolutePath && it.params == params) return it }
        val info = model.info ?: throw LlamaException(model.error ?: "The model header could not be read.")
        val blocking = ModelCompatibility.check(info, model.bytes, params.contextLength, availableRam).filter { it.blocking }
        if (blocking.isNotEmpty()) throw LlamaException(blocking.joinToString(" ") { it.message })
        engine.load(model.file.absolutePath, params)
    }

    suspend fun unload() = lock.withLock { engine.unload() }
}
