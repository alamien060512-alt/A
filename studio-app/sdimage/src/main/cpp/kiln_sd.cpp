// JNI bridge to stable-diffusion.cpp: load a model, make one picture, stop, unload.
// The ggml inside is a private copy (see CMakeLists.txt); nothing here touches llama.cpp.
#include <jni.h>

#include <atomic>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "stable-diffusion.h"

#ifdef __ANDROID__
#include <android/log.h>
#define KLOG(prio, ...) __android_log_print(prio, "kiln_sd", __VA_ARGS__)
#else
#define KLOG(prio, ...) do { fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); } while (0)
#define ANDROID_LOG_INFO 0
#define ANDROID_LOG_ERROR 0
#endif

namespace {

std::atomic<bool> g_stop{false};
std::atomic<bool> g_generating{false};   // Stop only applies while a picture is being made (the callback also fires while loading)
std::mutex g_mu;
std::string g_error;
std::string g_log;

struct StopRequested {};

struct Progress {
    JNIEnv * env = nullptr;
    jobject sink = nullptr;
    jmethodID mid = nullptr;
};
Progress * g_progress = nullptr;   // only set while generate runs, on the calling thread

std::string jstr(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

void log_cb(enum sd_log_level_t level, const char * text, void *) {
    if (!text) return;
    std::lock_guard<std::mutex> lk(g_mu);
    if (g_log.size() < 32 * 1024) g_log += text;
    if (level == SD_LOG_ERROR) { g_error = text; KLOG(ANDROID_LOG_ERROR, "%s", text); }
    else if (level != SD_LOG_DEBUG) KLOG(ANDROID_LOG_INFO, "%s", text);
}

// Called after every sampling step. The library has no cancel call, so Stop works by
// unwinding out of here; the caller then frees the context (see nativeGenerate).
void progress_cb(int step, int steps, float seconds, void *) {
    if (g_generating.load() && g_stop.load()) throw StopRequested{};
    Progress * p = g_progress;
    if (p && p->sink) p->env->CallVoidMethod(p->sink, p->mid, (jint) step, (jint) steps, (jfloat) seconds);
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_app_kiln_sd_SdNative_nativeInit(JNIEnv * env, jobject) {
    sd_set_log_callback(log_cb, nullptr);
    sd_set_progress_callback(progress_cb, nullptr);
    return env->NewStringUTF(sd_get_system_info());
}

JNIEXPORT jstring JNICALL Java_app_kiln_sd_SdNative_nativeLastError(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lk(g_mu);
    return env->NewStringUTF(g_error.c_str());
}

JNIEXPORT jstring JNICALL Java_app_kiln_sd_SdNative_nativeLog(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lk(g_mu);
    return env->NewStringUTF(g_log.c_str());
}

/** Loads a checkpoint (.gguf or .safetensors). Returns a handle, or 0 (see nativeLastError). */
JNIEXPORT jlong JNICALL Java_app_kiln_sd_SdNative_nativeLoad(JNIEnv * env, jobject, jstring path, jint threads, jboolean vaeTiling) {
    { std::lock_guard<std::mutex> lk(g_mu); g_error.clear(); }
    std::string p = jstr(env, path);
    sd_ctx_params_t cp;
    sd_ctx_params_init(&cp);
    cp.model_path = p.c_str();
    cp.n_threads = threads > 0 ? threads : get_num_physical_cores();
    cp.vae_decode_only = true;
    cp.free_params_immediately = false;   // keep the weights so several pictures can follow
    cp.vae_tiling = vaeTiling;            // decode in tiles: far less peak memory
    g_stop.store(false);
    sd_ctx_t * ctx = nullptr;
    try { ctx = new_sd_ctx(&cp); } catch (const std::exception & e) { std::lock_guard<std::mutex> lk(g_mu); g_error = e.what(); }
    if (!ctx) {
        std::lock_guard<std::mutex> lk(g_mu);
        if (g_error.empty()) g_error = "The image model failed to load.";
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL Java_app_kiln_sd_SdNative_nativeUnload(JNIEnv *, jobject, jlong handle) {
    if (handle) free_sd_ctx(reinterpret_cast<sd_ctx_t *>(handle));
}

JNIEXPORT void JNICALL Java_app_kiln_sd_SdNative_nativeRequestStop(JNIEnv *, jobject) { if (g_generating.load()) g_stop.store(true); }

/**
 * Makes one picture. Returns RGB bytes (width*height*3), or null: on error (see nativeLastError)
 * or when stopped, in which case nativeLastError is "stopped" and the context must be unloaded.
 * sink.onStep(step, steps, seconds) is called after each sampling step.
 */
JNIEXPORT jbyteArray JNICALL Java_app_kiln_sd_SdNative_nativeGenerate(JNIEnv * env, jobject, jlong handle, jstring prompt, jstring negative,
                                                                      jint width, jint height, jint steps, jfloat cfg, jlong seed, jint method, jobject sink) {
    { std::lock_guard<std::mutex> lk(g_mu); g_error.clear(); }
    g_stop.store(false);
    auto * ctx = reinterpret_cast<sd_ctx_t *>(handle);
    if (!ctx) { g_error = "No image model is loaded."; return nullptr; }
    std::string pr = jstr(env, prompt), ne = jstr(env, negative);

    sd_img_gen_params_t gp;
    sd_img_gen_params_init(&gp);
    gp.prompt = pr.c_str();
    gp.negative_prompt = ne.c_str();
    gp.width = width;
    gp.height = height;
    gp.seed = seed;
    gp.batch_count = 1;
    gp.sample_params.sample_steps = steps;
    gp.sample_params.guidance.txt_cfg = cfg;
    gp.sample_params.sample_method = method >= 0 ? (enum sample_method_t) method : sd_get_default_sample_method(ctx);

    Progress prog;
    if (sink) {
        jclass cls = env->GetObjectClass(sink);
        prog.env = env; prog.sink = sink; prog.mid = env->GetMethodID(cls, "onStep", "(IIF)V");
        g_progress = &prog;
    }
    sd_image_t * out = nullptr;
    g_generating.store(true);
    try {
        out = generate_image(ctx, &gp);
    } catch (const StopRequested &) {
        g_generating.store(false);
        g_progress = nullptr;
        std::lock_guard<std::mutex> lk(g_mu); g_error = "stopped";
        return nullptr;
    } catch (const std::exception & e) {
        g_generating.store(false);
        g_progress = nullptr;
        std::lock_guard<std::mutex> lk(g_mu); g_error = e.what();
        return nullptr;
    }
    g_generating.store(false);
    g_progress = nullptr;
    if (!out || !out[0].data) {
        std::lock_guard<std::mutex> lk(g_mu);
        if (g_error.empty()) g_error = "The image model produced no picture.";
        if (out) free(out);
        return nullptr;
    }
    const size_t n = (size_t) out[0].width * out[0].height * out[0].channel;
    jbyteArray arr = env->NewByteArray((jsize) n);
    if (arr) env->SetByteArrayRegion(arr, 0, (jsize) n, reinterpret_cast<const jbyte *>(out[0].data));
    free(out[0].data);
    free(out);
    return arr;
}

}  // extern "C"
