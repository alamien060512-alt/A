package app.kiln.llama;
// Host mirror of the Kotlin object's JNI surface (same symbol names).
public class LlamaNative {
    public native String nativeInit(String libDir);
    public native String[] nativeDevices();
    public native String nativeLastError();
    public native String nativeLog();
    public native long nativeLoad(String path, int nCtx, int nThreads, int nBatch, boolean useMmap, int flashAttn, String device, int nGpuLayers);
    public native int[] nativeOffload();
    public native void nativeUnload(long h);
    public native String nativeModelInfo(long h);
    public native byte[] nativeApplyTemplate(long h, byte[][] roles, byte[][] contents, boolean addAssistant);
    public native int nativeCountTokens(long h, byte[] text);
    public native void nativeRequestStop(long h);
    public native int nativeGenerate(long h, byte[] prompt, float temp, float topP, int topK, float minP,
        float repeatPenalty, int repeatLastN, int seed, int maxTokens, TokenSink sink, long[] stats);
    public native int nativeBench(long h, int pp, int tg, long[] out);
    public native String nativeMediaMarker();
    public native int nativeMtmdLoad(long h, String path, int nThreads, boolean useGpu);
    public native void nativeMtmdUnload(long h);
    public native int nativeGenerateMedia(long h, byte[] prompt, byte[][] media, float temp, float topP, int topK, float minP,
        float repeatPenalty, int repeatLastN, int seed, int maxTokens, TokenSink sink, long[] stats);
}
