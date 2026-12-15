package app.kiln.sd

/** JNI entry points of libkiln_sd.so (stable-diffusion.cpp). Use [SdEngine], not this. */
internal class SdNative {
    /** Called from native code after each sampling step. */
    fun interface Sink { fun onStep(step: Int, steps: Int, seconds: Float) }

    external fun nativeInit(): String
    external fun nativeLastError(): String
    external fun nativeLog(): String
    external fun nativeLoad(path: String, threads: Int, vaeTiling: Boolean): Long
    external fun nativeUnload(handle: Long)
    external fun nativeRequestStop()
    external fun nativeGenerate(handle: Long, prompt: String, negative: String, width: Int, height: Int, steps: Int, cfg: Float, seed: Long, method: Int, sink: Sink?): ByteArray?

    companion object { init { System.loadLibrary("kiln_sd") } }
}
