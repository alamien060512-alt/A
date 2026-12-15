package app.kiln.media

import android.app.ActivityManager
import android.content.Context
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.core.text.PictureQuality
import app.kiln.core.text.PicturePrompt
import app.kiln.inference.InferenceController
import app.kiln.models.InstalledModel
import app.kiln.models.ModelRepository
import app.kiln.sd.SdClient
import app.kiln.sd.SdRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ImageGenException(message: String) : Exception(message)

/**
 * Makes pictures on this device with the installed picture model (stable-diffusion.cpp, CPU).
 * Private and offline. It frees the chat model first when memory is tight, and lets go of the
 * picture model after a few idle minutes so the next chat has the RAM back.
 */
class ImageGenService(
    private val context: Context,
    private val scope: CoroutineScope,
    private val models: ModelRepository,
    private val inference: InferenceController,
    private val settings: StateFlow<SettingsSnapshot>,
    private val outputDir: File,
) {
    /** The picture engine runs in its own process, so a crash or out-of-memory kill there cannot take Kiln down. */
    private val client = SdClient(context)
    @Volatile private var generating = false
    private val _busy = MutableStateFlow<String?>(null)
    /** Notification text while a picture is being made (for the foreground service). */
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private var idle: Job? = null

    fun model(): InstalledModel? = models.images.value.firstOrNull()
    val available: Boolean get() = model() != null

    /** Makes a picture of [request] (what the person typed) and returns the saved PNG. [onProgress] gets short status text. */
    suspend fun generate(request: String, onProgress: (String) -> Unit = {}): File {
        val model = model() ?: throw ImageGenException("No picture model is installed. Download SD-Turbo in Get models.")
        val q = PictureQuality.of(settings.value[Settings.pictureQuality])
        idle?.cancel()
        _busy.value = "Making a picture…"
        try {
            // A picture needs about 4 GB. If that is not free, let go of the chat model first.
            val am = context.getSystemService(ActivityManager::class.java)
            val avail = ActivityManager.MemoryInfo().also(am::getMemoryInfo).availMem
            if (avail < 4_500_000_000L && inference.engine.loaded != null) { onProgress("Making room in memory…"); inference.unload() }
            if (!client.isLoaded) onProgress("Loading the picture model (the first picture takes longer)…")
            val out = File(outputDir, "image-${System.currentTimeMillis()}.png")
            generating = true
            return client.generate(model.file.absolutePath, SdRequest(PicturePrompt.build(request), "", q.size, q.size, q.steps, 1.0f), inference.loadParams().threads, out) { step, steps ->
                // The decode of the finished picture reports progress too, with a different total.
                onProgress(if (steps == q.steps) "on this device, step ${step.coerceAtLeast(1)} of $steps…" else "finishing the picture…")
            }
        } finally {
            generating = false
            _busy.value = null
            // Let go of the picture process after a few idle minutes: that returns all of its memory.
            idle = scope.launch { delay(4 * 60_000L); if (!generating) client.release() }
        }
    }

    /** Ends the picture being made; the picture process exits at once. */
    fun stop() = client.stop()
}
