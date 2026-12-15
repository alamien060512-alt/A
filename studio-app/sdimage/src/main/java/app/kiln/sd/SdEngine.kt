package app.kiln.sd

import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class SdException(message: String) : Exception(message)

/** One finished picture: RGB bytes. */
class SdPicture(val width: Int, val height: Int, val rgb: ByteArray) {
    fun toBitmap(): Bitmap {
        val px = IntArray(width * height) { i -> (0xFF shl 24) or ((rgb[i * 3].toInt() and 255) shl 16) or ((rgb[i * 3 + 1].toInt() and 255) shl 8) or (rgb[i * 3 + 2].toInt() and 255) }
        return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888)
    }
}

data class SdRequest(
    val prompt: String,
    val negative: String = "",
    val width: Int = 512,
    val height: Int = 512,
    /** Turbo/distilled models need 1-4 steps. */
    val steps: Int = 4,
    /** 1.0 for turbo/distilled models (they are trained without guidance). */
    val cfg: Float = 1.0f,
    val seed: Long = -1,
)

sealed interface SdState {
    data object Idle : SdState
    data class Loading(val path: String) : SdState
    data class Ready(val path: String) : SdState
    data class Working(val path: String, val step: Int, val steps: Int) : SdState
    data class Failed(val message: String) : SdState
}

/**
 * Makes pictures with stable-diffusion.cpp on the CPU. One model is held in memory at a time;
 * every call runs on a single dedicated thread. [stop] ends a running picture within one sampling
 * step; the model is then reloaded on the next request.
 */
class SdEngine {
    // Created on first use, so merely having an engine never loads the native library.
    private val native by lazy { SdNative() }
    private val dispatcher: CoroutineDispatcher = Executors.newSingleThreadExecutor { r -> Thread(null, r, "kiln-sd", 64L * 1024 * 1024) }.asCoroutineDispatcher()
    private var handle = 0L
    private var loadedPath: String? = null
    private var inited = false
    @Volatile private var generating = false

    private val _state = MutableStateFlow<SdState>(SdState.Idle)
    val state: StateFlow<SdState> = _state.asStateFlow()

    val loadedModel: String? get() = loadedPath
    val isBusy: Boolean get() = generating

    private fun ensureInit() {
        if (inited) return
        try { native.nativeInit() }
        catch (e: UnsatisfiedLinkError) { throw SdException("The picture engine could not start on this device.") }
        catch (e: NoClassDefFoundError) { throw SdException("The picture engine could not start on this device.") }
        inited = true
    }

    /** Makes one picture with the checkpoint at [modelPath], loading it first if needed. */
    suspend fun generate(modelPath: String, request: SdRequest, threads: Int, onStep: (step: Int, steps: Int) -> Unit = { _, _ -> }): SdPicture = withContext(dispatcher) {
        ensureInit()
        if (handle == 0L || loadedPath != modelPath) {
            unloadLocked()
            _state.value = SdState.Loading(modelPath)
            val h = native.nativeLoad(modelPath, threads, true)
            if (h == 0L) {
                val msg = native.nativeLastError().trim().ifEmpty { "The image model failed to load." }
                _state.value = SdState.Failed(msg); throw SdException(msg)
            }
            handle = h; loadedPath = modelPath
        }
        val seed = if (request.seed >= 0) request.seed else (0L..Int.MAX_VALUE.toLong()).random()
        _state.value = SdState.Working(modelPath, 0, request.steps)
        generating = true
        val rgb = try {
            native.nativeGenerate(handle, request.prompt, request.negative, request.width, request.height, request.steps, request.cfg, seed, -1) { s, st, _ ->
                _state.value = SdState.Working(modelPath, s, st); onStep(s, st)
            }
        } finally { generating = false }
        if (rgb == null) {
            val err = native.nativeLastError().trim()
            if (err == "stopped") { unloadLocked(); _state.value = SdState.Idle; throw kotlinx.coroutines.CancellationException("Stopped") }
            _state.value = SdState.Failed(err.ifEmpty { "No picture was made." }); throw SdException(err.ifEmpty { "No picture was made." })
        }
        _state.value = SdState.Ready(modelPath)
        SdPicture(request.width, request.height, rgb)
    }

    /** Ends the picture being made, if any. */
    fun stop() { if (generating) native.nativeRequestStop() }

    suspend fun unload() = withContext(dispatcher) { unloadLocked(); _state.value = SdState.Idle }

    private fun unloadLocked() {
        if (handle != 0L) { native.nativeUnload(handle); handle = 0L; loadedPath = null }
    }

    /** Start-up log of the engine, for diagnostics. */
    fun log(): String = if (inited) native.nativeLog() else ""
}
