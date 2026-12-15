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
        // The thermal service can be missing or fail; that must never crash the app.
        runCatching { _thermal.value = pm.currentThermalStatus }
        runCatching {
            pm.addThermalStatusListener(context.mainExecutor) { status ->
                _thermal.value = status
                if (status >= PowerManager.THERMAL_STATUS_SEVERE && settings.value[Settings.pauseWhenHot]) engine.stop()
            }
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

    private var refused: Pair<String, LoadParams>? = null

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
            device = resolveDevice(s[Settings.computeDevice]),
            gpuLayers = s[Settings.gpuLayers],
        ).let { p ->
            // The NPU reads weights from its own buffers; llama.cpp recommends loading without mmap there.
            if (p.device.startsWith("HTP")) p.copy(useMmap = false) else p
        }
    }

    /** Short reason shown next to "CPU" in a reply's badge, or null when an accelerator ran it. */
    fun cpuReason(loaded: app.kiln.llama.LoadedModel): String? {
        if (loaded.params.device.isNotEmpty() && loaded.offloadedLayers > 0) return null
        return when {
            loaded.backend.contains(" — ") -> "${loaded.params.device.ifEmpty { "GPU/NPU" }.let { if (it.startsWith("HTP")) "NPU" else "GPU" }} refused this model"
            loaded.params.device.isNotEmpty() -> "nothing offloaded"
            settings.value[Settings.computeDevice] == "cpu" -> "chosen in Settings"
            accelerators().isEmpty() -> "no GPU/NPU available, see Usage › Hardware diagnostics"
            else -> null
        }
    }

    /** Devices llama.cpp registered at runtime that can hold model layers, best first (NPU, GPU). */
    fun accelerators(): List<app.kiln.llama.BackendDevice> =
        (engine.runtime ?: hardware.value?.runtime)?.devices.orEmpty().filter { !it.isCpu && (it.name.startsWith("HTP") || it.type == "gpu" || it.type == "igpu") }
            .sortedBy { if (it.name.startsWith("HTP")) 0 else 1 }

    private fun resolveDevice(choice: String): String = when (choice) {
        "cpu" -> ""
        "auto" -> accelerators().firstOrNull()?.name.orEmpty()
        else -> choice.takeIf { c -> accelerators().any { it.name == c } }.orEmpty()
    }

    /** Loads [model] unless it is already loaded with the same parameters. */
    suspend fun ensureLoaded(model: InstalledModel, availableRam: Long?): LoadedModel = lock.withLock {
        touch()
        // Make sure the backends are registered before Auto picks a device (the hardware probe may still be running).
        runCatching { engine.runtimeInfo() }
        val requested = loadParams()
        // Once an accelerator refused this model, keep using the CPU for it until settings change.
        val params = if (refused == model.file.absolutePath to requested) requested.copy(device = "") else requested
        engine.loaded?.let { if (it.path == model.file.absolutePath && it.params == params) return it }
        val info = model.info ?: throw LlamaException(model.error ?: "The model header could not be read.")
        val blocking = ModelCompatibility.check(info, model.bytes, params.contextLength, availableRam).filter { it.blocking }
        if (blocking.isNotEmpty()) throw LlamaException(blocking.joinToString(" ") { it.message })
        try {
            engine.load(model.file.absolutePath, params)
        } catch (e: LlamaException) {
            if (params.device.isEmpty()) throw e
            // The accelerator refused this model. Run on the CPU and say why, in the backend label.
            refused = model.file.absolutePath to params
            engine.load(model.file.absolutePath, params.copy(device = ""), note = "${params.device} could not run this model: ${e.message?.take(160)}")
        }
    }

    suspend fun unload() = lock.withLock { engine.unload() }

    /** Attaches [projector] to the loaded model (once) and checks it accepts the media being sent. */
    suspend fun ensureProjector(model: InstalledModel, projector: InstalledModel?, image: Boolean, audio: Boolean) {
        val loaded = engine.loaded ?: throw LlamaException("No model is loaded.")
        val proj = projector ?: throw LlamaException("${model.name} can't look at pictures. In Get models, download a vision model (for example Qwen2.5-VL 3B) and pick it at the top of the chat.")
        val attached = engine.projector?.takeIf { it.path == proj.file.absolutePath }
            ?: engine.attachProjector(proj.file.absolutePath, loaded.params.threads, loaded.params.device.isNotEmpty())
        if (image && !attached.vision) throw LlamaException("${proj.name} does not accept images.")
        if (audio && !attached.audio) throw LlamaException("${proj.name} does not accept audio. Use an audio model such as Qwen2.5-Omni.")
    }
}
