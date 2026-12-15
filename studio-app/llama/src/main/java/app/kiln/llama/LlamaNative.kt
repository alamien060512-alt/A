package app.kiln.llama

/** Receives UTF-8 bytes of each generated token. Return false to stop. */
fun interface TokenSink {
    fun onBytes(bytes: ByteArray): Boolean
}

/**
 * Raw JNI surface of libkiln_llama. Not thread-safe: call it only through
 * [LlamaEngine], which runs everything on one dedicated thread.
 */
internal object LlamaNative {
    init {
        // OpenMP worker threads otherwise busy-spin ~200 ms after every token,
        // starving the UI thread. Inside a token ggml syncs on its own barriers,
        // so sleeping immediately between tokens costs no speed.
        runCatching { android.system.Os.setenv("KMP_BLOCKTIME", "0", true) }
        // Hexagon NPU: FastRPC looks for the DSP-side libraries (libggml-htp-v*.so) here.
        runCatching {
            val dir = System.getProperty("kiln.nativeLibraryDir")
            if (dir != null) {
                android.system.Os.setenv("GGML_HEXAGON_LIBHTP_DIR", dir, true)
                android.system.Os.setenv("ADSP_LIBRARY_PATH", "$dir;/vendor/dsp/cdsp;/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp", true)
            }
        }
        System.loadLibrary("kiln_llama")
    }

    object Status {
        const val OK = 0
        const val STOPPED = 1
        const val CONTEXT_FULL = 2
        const val MAX_TOKENS = 3
        const val ERR_TOKENIZE = -1
        const val ERR_PROMPT_TOO_LONG = -2
        const val ERR_DECODE = -3
    }

    external fun nativeInit(libDir: String): String
    external fun nativeDevices(): Array<String>
    external fun nativeLastError(): String
    /** What the GPU/NPU backends said at start-up, and why one is missing. */
    external fun nativeLog(): String
    external fun nativeLoad(path: String, nCtx: Int, nThreads: Int, nBatch: Int, useMmap: Boolean, flashAttn: Int, device: String, nGpuLayers: Int): Long
    external fun nativeOffload(): IntArray
    external fun nativeUnload(handle: Long)
    external fun nativeModelInfo(handle: Long): String
    external fun nativeApplyTemplate(handle: Long, roles: Array<ByteArray>, contents: Array<ByteArray>, addAssistant: Boolean): ByteArray?
    external fun nativeCountTokens(handle: Long, text: ByteArray): Int
    external fun nativeRequestStop(handle: Long)
    external fun nativeGenerate(
        handle: Long, prompt: ByteArray,
        temp: Float, topP: Float, topK: Int, minP: Float,
        repeatPenalty: Float, repeatLastN: Int, seed: Int,
        maxTokens: Int, sink: TokenSink, stats: LongArray,
    ): Int
    external fun nativeBench(handle: Long, pp: Int, tg: Int, out: LongArray): Int
    external fun nativeMediaMarker(): String
    external fun nativeMtmdLoad(handle: Long, path: String, nThreads: Int, useGpu: Boolean): Int
    external fun nativeMtmdUnload(handle: Long)
    external fun nativeGenerateMedia(
        handle: Long, prompt: ByteArray, media: Array<ByteArray>,
        temp: Float, topP: Float, topK: Int, minP: Float,
        repeatPenalty: Float, repeatLastN: Int, seed: Int,
        maxTokens: Int, sink: TokenSink, stats: LongArray,
    ): Int
}
