package app.kiln.sd;

/** Host-test mirror of SdNative.kt: same JNI class name and methods. */
public class SdNative {
    public interface Sink { void onStep(int step, int steps, float seconds); }
    public native String nativeInit();
    public native String nativeLastError();
    public native String nativeLog();
    public native long nativeLoad(String path, int threads, boolean vaeTiling);
    public native void nativeUnload(long handle);
    public native void nativeRequestStop();
    public native byte[] nativeGenerate(long handle, String prompt, String negative, int width, int height, int steps, float cfg, long seed, int method, Sink sink);
}
