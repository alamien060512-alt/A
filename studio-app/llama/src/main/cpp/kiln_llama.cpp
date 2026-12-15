// JNI bridge between Kiln and llama.cpp.
//
// One Session = one loaded model + one context. Kotlin serialises every call
// onto a single thread, except requestStop(), which only flips an atomic.
// Text crosses the boundary as UTF-8 byte arrays (JNI's "modified UTF-8"
// mangles characters outside the BMP, such as emoji).

#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstring>
#include <string>
#include <mutex>
#include <dlfcn.h>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#define TAG "kiln-llama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::string g_last_error;
bool g_initialized = false;
// Global, not per session: stop() may race with unload() on another thread,
// and must never touch freed memory.
std::atomic<bool> g_abort{false};
int g_offloaded = 0;
int g_offloadable = 0;

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_batch_ext * batch = nullptr;
    std::vector<llama_token> cached;  // tokens currently held in KV sequence 0
    int n_ctx = 0;
    int n_batch = 0;
    mtmd_context * mtmd = nullptr;    // vision/audio projector, when loaded
};

// Status codes shared with Kotlin (LlamaNative.Status).
constexpr int ST_OK = 0;
constexpr int ST_STOPPED = 1;
constexpr int ST_CONTEXT_FULL = 2;
constexpr int ST_MAX_TOKENS = 3;
constexpr int ST_ERR_TOKENIZE = -1;
constexpr int ST_ERR_PROMPT_TOO_LONG = -2;
constexpr int ST_ERR_DECODE = -3;

bool abort_cb(void *) { return g_abort.load(); }

// Backend start-up log, shown in Hardware diagnostics so "why CPU?" has a real answer.
std::mutex g_log_mu;
std::string g_log;

void keep_log(const char * text) {
    std::lock_guard<std::mutex> lk(g_log_mu);
    if (g_log.size() < 64 * 1024) g_log += text;
}

void log_cb(ggml_log_level level, const char * text, void *) {
    if (text && level != GGML_LOG_LEVEL_DEBUG) {
        // Keep everything the accelerator backends say, plus warnings and errors.
        if (level >= GGML_LOG_LEVEL_WARN || strstr(text, "opencl") || strstr(text, "OpenCL") || strstr(text, "hexagon") ||
            strstr(text, "HTP") || strstr(text, "htp") || strstr(text, "Adreno") || strstr(text, "ggml_backend") || strstr(text, "offloaded"))
            keep_log(text);
    }
    int prio = ANDROID_LOG_DEBUG;
    if (level == GGML_LOG_LEVEL_ERROR) prio = ANDROID_LOG_ERROR;
    else if (level == GGML_LOG_LEVEL_WARN) prio = ANDROID_LOG_WARN;
    else if (level == GGML_LOG_LEVEL_INFO) prio = ANDROID_LOG_INFO;
    __android_log_print(prio, TAG, "%s", text);
    if (level == GGML_LOG_LEVEL_ERROR) g_last_error = text;
    // Truthful backend reporting: remember exactly how many layers llama.cpp put on the accelerator.
    if (text) {
        const char * p = strstr(text, "offloaded ");
        int a = 0, b = 0;
        if (p && sscanf(p, "offloaded %d/%d layers", &a, &b) == 2) { g_offloaded = a; g_offloadable = b; }
    }
}

std::string from_bytes(JNIEnv * env, jbyteArray arr) {
    if (!arr) return {};
    jsize n = env->GetArrayLength(arr);
    std::string s(static_cast<size_t>(n), '\0');
    env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(s.data()));
    return s;
}

jbyteArray to_bytes(JNIEnv * env, const std::string & s) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(s.size()));
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return arr;
}

std::string jstr(JNIEnv * env, jstring s) {
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

Session * S(jlong h) { return reinterpret_cast<Session *>(h); }

int64_t now_us() {
    return std::chrono::duration_cast<std::chrono::microseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}

// Evaluate tokens[from..) at positions starting at pos0, in n_batch chunks.
// Logits are produced only for the final token.
int eval_tokens(Session * s, const std::vector<llama_token> & tokens, size_t from, llama_pos pos0) {
    for (size_t i = from; i < tokens.size(); i += static_cast<size_t>(s->n_batch)) {
        size_t end = std::min(tokens.size(), i + static_cast<size_t>(s->n_batch));
        llama_batch_ext_clear(s->batch);
        int32_t last_idx = -1;
        for (size_t j = i; j < end; ++j) {
            last_idx = llama_batch_ext_add_token(s->batch, 0, tokens[j]);
            if (last_idx < 0) return ST_ERR_DECODE;
            llama_pos pos = pos0 + static_cast<llama_pos>(j - from);
            llama_batch_ext_set_pos(s->batch, last_idx, &pos);
        }
        if (end == tokens.size()) llama_batch_ext_set_output_logits(s->batch, last_idx, true);
        int rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (rc == 2) return ST_STOPPED;
        if (rc == 1) return ST_CONTEXT_FULL;
        if (rc != 0) return ST_ERR_DECODE;
    }
    return ST_OK;
}

std::string piece(const llama_vocab * vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(static_cast<size_t>(-n), '\0');
        n = llama_token_to_piece(vocab, t, big.data(), -n, 0, false);
        return n > 0 ? big.substr(0, static_cast<size_t>(n)) : std::string();
    }
    return std::string(buf, static_cast<size_t>(n));
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_app_kiln_llama_LlamaNative_nativeLog(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lk(g_log_mu);
    return env->NewStringUTF(g_log.c_str());
}

JNIEXPORT jstring JNICALL
Java_app_kiln_llama_LlamaNative_nativeInit(JNIEnv * env, jobject, jstring libDir) {
    if (!g_initialized) {
        llama_log_set(log_cb, nullptr);
        std::string dir = jstr(env, libDir);
        ggml_backend_load_all_from_path(dir.c_str());
        // Release builds load backends silently. If the GPU/NPU module did not register,
        // try it once more, loudly, and record why (e.g. a vendor library not exposed to apps).
        auto has_dev = [](const char * needle) {
            for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
                const char * n = ggml_backend_dev_name(ggml_backend_dev_get(i));
                if (n && strstr(n, needle)) return true;
            }
            return false;
        };
        struct Probe { const char * file; const char * dev; const char * label; };
        const Probe probes[] = { {"libggml-opencl.so", "OpenCL", "GPU (OpenCL)"}, {"libggml-hexagon.so", "HTP", "NPU (Hexagon)"} };
        for (const auto & pr : probes) {
            if (has_dev(pr.dev)) { keep_log((std::string(pr.label) + ": registered\n").c_str()); continue; }
            std::string path = dir + "/" + pr.file;
            void * h = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
            if (!h) {
                const char * e = dlerror();
                keep_log((std::string(pr.label) + ": cannot load " + pr.file + ": " + (e ? e : "unknown error") + "\n").c_str());
                continue;
            }
            dlclose(h);
            ggml_backend_reg_t reg = ggml_backend_load(path.c_str());
            if (!reg) { keep_log((std::string(pr.label) + ": module loads but did not initialise (see lines above)\n").c_str()); continue; }
            keep_log((std::string(pr.label) + ": " + (has_dev(pr.dev) ? "registered on retry" : "backend loaded but reported no usable device") + "\n").c_str());
        }
        llama_backend_init();
        g_initialized = true;
    }
    return env->NewStringUTF(llama_print_system_info());
}

// One line per device: name \t description \t type \t free bytes \t total bytes
JNIEXPORT jobjectArray JNICALL
Java_app_kiln_llama_LlamaNative_nativeDevices(JNIEnv * env, jobject) {
    size_t n = ggml_backend_dev_count();
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(n), env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; i < n; ++i) {
        ggml_backend_dev_t d = ggml_backend_dev_get(i);
        size_t fr = 0, tot = 0;
        ggml_backend_dev_memory(d, &fr, &tot);
        const char * type = "other";
        switch (ggml_backend_dev_type(d)) {
            case GGML_BACKEND_DEVICE_TYPE_CPU: type = "cpu"; break;
            case GGML_BACKEND_DEVICE_TYPE_GPU: type = "gpu"; break;
            case GGML_BACKEND_DEVICE_TYPE_IGPU: type = "igpu"; break;
            case GGML_BACKEND_DEVICE_TYPE_ACCEL: type = "accel"; break;
            default: break;
        }
        std::string line = std::string(ggml_backend_dev_name(d)) + "\t" + ggml_backend_dev_description(d) + "\t" +
                           type + "\t" + std::to_string(fr) + "\t" + std::to_string(tot);
        env->SetObjectArrayElement(out, static_cast<jsize>(i), env->NewStringUTF(line.c_str()));
    }
    return out;
}

// [offloaded layers, offloadable layers] reported by llama.cpp for the last load.
JNIEXPORT jintArray JNICALL
Java_app_kiln_llama_LlamaNative_nativeOffload(JNIEnv * env, jobject) {
    jint v[2] = { g_offloaded, g_offloadable };
    jintArray out = env->NewIntArray(2);
    env->SetIntArrayRegion(out, 0, 2, v);
    return out;
}

JNIEXPORT jstring JNICALL
Java_app_kiln_llama_LlamaNative_nativeLastError(JNIEnv * env, jobject) {
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jlong JNICALL
Java_app_kiln_llama_LlamaNative_nativeLoad(JNIEnv * env, jobject, jstring path, jint nCtx, jint nThreads,
                                           jint nBatch, jboolean useMmap, jint flashAttn,
                                           jstring deviceName, jint nGpuLayers) {
    g_last_error.clear();
    g_offloaded = 0;
    g_offloadable = 0;
    std::string p = jstr(env, path);
    std::string want = jstr(env, deviceName);

    llama_model_params mp = llama_model_default_params();
    mp.load_mode = useMmap ? LLAMA_LOAD_MODE_MMAP : LLAMA_LOAD_MODE_NONE;
    // Exactly the device the user chose, or none (CPU). Never "all available".
    std::vector<ggml_backend_dev_t> devs;
    if (!want.empty()) {
        ggml_backend_dev_t d = ggml_backend_dev_by_name(want.c_str());
        if (!d) {
            g_last_error = "compute device '" + want + "' is not available in this runtime";
            return 0;
        }
        devs.push_back(d);
        mp.n_gpu_layers = nGpuLayers;
    } else {
        mp.n_gpu_layers = 0;
    }
    devs.push_back(nullptr);
    mp.devices = devs.data();

    llama_model * model = llama_model_load_from_file(p.c_str(), mp);
    if (!model) {
        if (g_last_error.empty()) g_last_error = "llama.cpp could not load the model file";
        return 0;
    }

    auto * s = new Session();
    s->model = model;
    s->vocab = llama_model_get_vocab(model);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(nCtx);
    cp.n_batch = static_cast<uint32_t>(nBatch);
    cp.n_ubatch = static_cast<uint32_t>(std::min(nBatch, 512));
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    cp.flash_attn_type = static_cast<llama_flash_attn_type>(flashAttn);
    cp.abort_callback = abort_cb;
    cp.abort_callback_data = s;
    cp.no_perf = false;

    s->ctx = llama_init_from_model(model, cp);
    if (!s->ctx) {
        if (g_last_error.empty()) g_last_error = "could not create a context (likely not enough memory for this context size)";
        llama_model_free(model);
        delete s;
        return 0;
    }
    s->n_ctx = static_cast<int>(llama_n_ctx(s->ctx));
    s->n_batch = nBatch;
    s->batch = llama_batch_ext_init(s->ctx);
    LOGI("loaded %s n_ctx=%d threads=%d device=%s offloaded=%d/%d", p.c_str(), s->n_ctx, nThreads,
         want.empty() ? "CPU" : want.c_str(), g_offloaded, g_offloadable);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_app_kiln_llama_LlamaNative_nativeUnload(JNIEnv *, jobject, jlong h) {
    Session * s = S(h);
    if (!s) return;
    if (s->mtmd) mtmd_free(s->mtmd);
    if (s->batch) llama_batch_ext_free(s->batch);
    if (s->ctx) llama_free(s->ctx);
    if (s->model) llama_model_free(s->model);
    delete s;
}

// key=value lines
JNIEXPORT jstring JNICALL
Java_app_kiln_llama_LlamaNative_nativeModelInfo(JNIEnv * env, jobject, jlong h) {
    Session * s = S(h);
    char desc[256] = {0};
    llama_model_desc(s->model, desc, sizeof(desc));
    const char * tmpl = llama_model_chat_template(s->model, nullptr);
    std::string out;
    out += "desc=" + std::string(desc) + "\n";
    out += "params=" + std::to_string(llama_model_n_params(s->model)) + "\n";
    out += "size=" + std::to_string(llama_model_size(s->model)) + "\n";
    out += "ctx_train=" + std::to_string(llama_model_n_ctx_train(s->model)) + "\n";
    out += "ctx=" + std::to_string(s->n_ctx) + "\n";
    out += "chat_template=" + std::string(tmpl ? "yes" : "no") + "\n";
    return env->NewStringUTF(out.c_str());
}

// Formats a conversation with the model's own chat template. Returns null if
// the model has no template or llama.cpp does not recognise it.
JNIEXPORT jbyteArray JNICALL
Java_app_kiln_llama_LlamaNative_nativeApplyTemplate(JNIEnv * env, jobject, jlong h, jobjectArray roles,
                                                    jobjectArray contents, jboolean addAssistant) {
    Session * s = S(h);
    const char * tmpl = llama_model_chat_template(s->model, nullptr);
    if (!tmpl) return nullptr;
    jsize n = env->GetArrayLength(roles);
    std::vector<std::string> r(n), c(n);
    std::vector<llama_chat_message> msgs(n);
    size_t total = 0;
    for (jsize i = 0; i < n; ++i) {
        r[i] = from_bytes(env, static_cast<jbyteArray>(env->GetObjectArrayElement(roles, i)));
        c[i] = from_bytes(env, static_cast<jbyteArray>(env->GetObjectArrayElement(contents, i)));
        total += r[i].size() + c[i].size();
    }
    for (jsize i = 0; i < n; ++i) msgs[i] = {r[i].c_str(), c[i].c_str()};
    std::vector<char> buf(total * 2 + 1024);
    int len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant, buf.data(), static_cast<int32_t>(buf.size()));
    if (len < 0) return nullptr;
    if (static_cast<size_t>(len) > buf.size()) {
        buf.resize(static_cast<size_t>(len));
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), addAssistant, buf.data(), static_cast<int32_t>(buf.size()));
        if (len < 0) return nullptr;
    }
    return to_bytes(env, std::string(buf.data(), static_cast<size_t>(len)));
}

JNIEXPORT jint JNICALL
Java_app_kiln_llama_LlamaNative_nativeCountTokens(JNIEnv * env, jobject, jlong h, jbyteArray text) {
    std::string t = from_bytes(env, text);
    return -llama_tokenize(S(h)->vocab, t.c_str(), static_cast<int32_t>(t.size()), nullptr, 0, true, true);
}

JNIEXPORT void JNICALL
Java_app_kiln_llama_LlamaNative_nativeRequestStop(JNIEnv *, jobject, jlong) {
    g_abort.store(true);
}

// Generates a completion for `prompt`, reusing whatever prefix of it is
// already in the KV cache. Each token's UTF-8 bytes go to sink.onBytes();
// returning false from it stops generation.
// stats: [promptTokensEvaluated, promptMicros, generatedTokens, genMicros, cachedPrefix]

// Samples and decodes up to maxTokens tokens after the prompt, streaming each piece to the sink.
// pos is the position of the next token. When track is true, s->cached follows the KV contents
// (text prompts); for media prompts positions are not token counts, so the cache is reset later.
static int sample_loop(JNIEnv * env, Session * s, float temp, float topP, int topK, float minP,
                       float repeatPenalty, int repeatLastN, int seed, int maxTokens, jobject sink,
                       llama_pos pos, bool track, int & generated) {
    llama_memory_t mem = llama_get_memory(s->ctx);
    jclass sinkCls = env->GetObjectClass(sink);
    jmethodID onBytes = env->GetMethodID(sinkCls, "onBytes", "([B)Z");
    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (repeatPenalty != 1.0f && repeatLastN != 0)
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(s->vocab), repeatLastN, repeatPenalty, 0.0f, 0.0f));
    if (temp <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        if (topK > 0) llama_sampler_chain_add(smpl, llama_sampler_init_top_k(topK));
        if (topP < 1.0f) llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP, 1));
        if (minP > 0.0f) llama_sampler_chain_add(smpl, llama_sampler_init_min_p(minP, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(seed < 0 ? LLAMA_DEFAULT_SEED : static_cast<uint32_t>(seed)));
    }

    int status = ST_MAX_TOKENS;
    while (generated < maxTokens) {
        if (g_abort.load()) { status = ST_STOPPED; break; }
        llama_token t = llama_sampler_sample(smpl, s->ctx, -1);
        if (llama_vocab_is_eog(s->vocab, t)) { status = ST_OK; break; }
        ++generated;

        std::string pc = piece(s->vocab, t);
        jbyteArray arr = to_bytes(env, pc);
        jboolean more = env->CallBooleanMethod(sink, onBytes, arr);
        env->DeleteLocalRef(arr);
        if (env->ExceptionCheck()) { status = ST_ERR_DECODE; break; }

        if (static_cast<int>(pos) + 1 >= s->n_ctx) { status = ST_CONTEXT_FULL; break; }
        std::vector<llama_token> one{t};
        int r = eval_tokens(s, one, 0, pos);
        if (r != ST_OK) {
            status = r;
            if (r < 0 || !track) { llama_memory_clear(mem, true); s->cached.clear(); }
            else {
                // An aborted decode can roll back KV entries; keep our record in step.
                llama_pos maxp = llama_memory_seq_pos_max(mem, 0);
                s->cached.resize(std::min(s->cached.size(), static_cast<size_t>(maxp + 1)));
            }
            break;
        }
        if (track) s->cached.push_back(t);
        ++pos;
        if (!more) { status = ST_STOPPED; break; }
    }
    llama_sampler_free(smpl);

    return status;
}

JNIEXPORT jint JNICALL
Java_app_kiln_llama_LlamaNative_nativeGenerate(JNIEnv * env, jobject, jlong h, jbyteArray promptBytes,
                                               jfloat temp, jfloat topP, jint topK, jfloat minP,
                                               jfloat repeatPenalty, jint repeatLastN, jint seed,
                                               jint maxTokens, jobject sink, jlongArray statsOut) {
    Session * s = S(h);
    g_abort.store(false);
    std::string prompt = from_bytes(env, promptBytes);

    int n = -llama_tokenize(s->vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    if (n <= 0) return ST_ERR_TOKENIZE;
    std::vector<llama_token> tokens(static_cast<size_t>(n));
    if (llama_tokenize(s->vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), tokens.data(), n, true, true) < 0)
        return ST_ERR_TOKENIZE;
    if (n >= s->n_ctx) return ST_ERR_PROMPT_TOO_LONG;

    // Reuse the common prefix already in the KV cache.
    size_t keep = 0;
    while (keep < s->cached.size() && keep < tokens.size() && s->cached[keep] == tokens[keep]) ++keep;
    if (keep == tokens.size()) --keep;  // need at least one token evaluated to get logits
    llama_memory_t mem = llama_get_memory(s->ctx);
    if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(keep), -1)) {
        llama_memory_clear(mem, true);
        keep = 0;
    }
    s->cached.assign(tokens.begin(), tokens.begin() + static_cast<long>(keep));

    int64_t t0 = now_us();
    int rc = eval_tokens(s, tokens, keep, static_cast<llama_pos>(keep));
    int64_t t1 = now_us();
    if (rc != ST_OK) {
        llama_memory_clear(mem, true);
        s->cached.clear();
        return rc;
    }
    s->cached = tokens;

    int generated = 0;
    int status = sample_loop(env, s, temp, topP, topK, minP, repeatPenalty, repeatLastN, seed, maxTokens, sink,
                             static_cast<llama_pos>(s->cached.size()), true, generated);
    int64_t t2 = now_us();

    jlong stats[5] = {static_cast<jlong>(tokens.size() - keep), t1 - t0, generated, t2 - t1, static_cast<jlong>(keep)};
    env->SetLongArrayRegion(statsOut, 0, 5, stats);
    return status;
}

// ---- Multimodal (vision / audio) through libmtmd ----

JNIEXPORT jstring JNICALL
Java_app_kiln_llama_LlamaNative_nativeMediaMarker(JNIEnv * env, jobject) {
    return env->NewStringUTF(mtmd_default_marker());
}

// Loads a projector (mmproj GGUF) for the loaded model. Returns capability bits: 1 vision, 2 audio; -1 on failure.
JNIEXPORT jint JNICALL
Java_app_kiln_llama_LlamaNative_nativeMtmdLoad(JNIEnv * env, jobject, jlong h, jstring path, jint nThreads, jboolean useGpu) {
    Session * s = S(h);
    g_last_error.clear();
    if (s->mtmd) { mtmd_free(s->mtmd); s->mtmd = nullptr; }
    mtmd_context_params p = mtmd_context_params_default();
    p.use_gpu = useGpu;
    p.n_threads = nThreads;
    p.print_timings = false;
    p.warmup = false;
    std::string fp = jstr(env, path);
    s->mtmd = mtmd_init_from_file(fp.c_str(), s->model, p);
    if (!s->mtmd) {
        if (g_last_error.empty()) g_last_error = "the projector file could not be loaded for this model";
        return -1;
    }
    return (mtmd_support_vision(s->mtmd) ? 1 : 0) | (mtmd_support_audio(s->mtmd) ? 2 : 0);
}

JNIEXPORT void JNICALL
Java_app_kiln_llama_LlamaNative_nativeMtmdUnload(JNIEnv *, jobject, jlong h) {
    Session * s = S(h);
    if (s && s->mtmd) { mtmd_free(s->mtmd); s->mtmd = nullptr; }
}

// Generates from a formatted prompt containing one media marker per item in media (image or
// audio file bytes: jpg/png/gif/bmp, wav/mp3/flac). stats as in nativeGenerate.
JNIEXPORT jint JNICALL
Java_app_kiln_llama_LlamaNative_nativeGenerateMedia(JNIEnv * env, jobject, jlong h, jbyteArray promptBytes, jobjectArray media,
                                                    jfloat temp, jfloat topP, jint topK, jfloat minP,
                                                    jfloat repeatPenalty, jint repeatLastN, jint seed,
                                                    jint maxTokens, jobject sink, jlongArray statsOut) {
    Session * s = S(h);
    g_abort.store(false);
    g_last_error.clear();
    if (!s->mtmd) { g_last_error = "no projector loaded"; return ST_ERR_TOKENIZE; }
    std::string prompt = from_bytes(env, promptBytes);

    std::vector<mtmd_bitmap *> bitmaps;
    auto free_all = [&]() { for (auto * b : bitmaps) mtmd_bitmap_free(b); };
    jsize n = media ? env->GetArrayLength(media) : 0;
    for (jsize i = 0; i < n; ++i) {
        auto arr = static_cast<jbyteArray>(env->GetObjectArrayElement(media, i));
        std::string bytes = from_bytes(env, arr);
        env->DeleteLocalRef(arr);
        mtmd_helper_bitmap_wrapper w = mtmd_helper_bitmap_init_from_buf(s->mtmd,
            reinterpret_cast<const unsigned char *>(bytes.data()), bytes.size(), false, mtmd_helper_init_opt_default());
        if (!w.bitmap) { free_all(); g_last_error = "media item " + std::to_string(i + 1) + " could not be decoded"; return ST_ERR_TOKENIZE; }
        bitmaps.push_back(w.bitmap);
    }

    // The KV cache no longer matches any text prefix.
    llama_memory_t mem = llama_get_memory(s->ctx);
    llama_memory_clear(mem, true);
    s->cached.clear();

    mtmd_input_chunks * chunks = mtmd_input_chunks_init();
    mtmd_input_text text{prompt.c_str(), prompt.size(), true, true};
    int32_t tr = mtmd_tokenize(s->mtmd, chunks, &text, const_cast<const mtmd_bitmap **>(bitmaps.data()), bitmaps.size());
    free_all();
    if (tr != 0) {
        mtmd_input_chunks_free(chunks);
        g_last_error = tr == 1 ? "the number of media markers does not match the media" : "media preprocessing failed";
        return ST_ERR_TOKENIZE;
    }
    size_t n_tokens = mtmd_helper_get_n_tokens(chunks);
    if (static_cast<int>(mtmd_helper_get_n_pos(chunks)) + 8 >= s->n_ctx) {
        mtmd_input_chunks_free(chunks);
        g_last_error = "the media and prompt need " + std::to_string(n_tokens) + " tokens; the context holds " + std::to_string(s->n_ctx);
        return ST_ERR_PROMPT_TOO_LONG;
    }
    int64_t t0 = now_us();
    llama_pos n_past = 0;
    int32_t er = mtmd_helper_eval_chunks(s->mtmd, s->ctx, chunks, 0, 0, s->n_batch, true, &n_past);
    mtmd_input_chunks_free(chunks);
    int64_t t1 = now_us();
    if (er != 0) {
        llama_memory_clear(mem, true);
        if (g_abort.load()) return ST_STOPPED;
        if (g_last_error.empty()) g_last_error = "evaluating the media failed";
        return ST_ERR_DECODE;
    }
    int generated = 0;
    int status = sample_loop(env, s, temp, topP, topK, minP, repeatPenalty, repeatLastN, seed, maxTokens, sink, n_past, false, generated);
    int64_t t2 = now_us();
    // Leave no stale media in the cache for the next text prompt.
    llama_memory_clear(mem, true);
    s->cached.clear();
    jlong stats[5] = {static_cast<jlong>(n_tokens), t1 - t0, generated, t2 - t1, 0};
    env->SetLongArrayRegion(statsOut, 0, 5, stats);
    return status;
}

// Measures prompt processing (pp) and generation (tg) speed with synthetic
// tokens. Clears the KV cache. out: [ppMicros, tgMicros]
JNIEXPORT jint JNICALL
Java_app_kiln_llama_LlamaNative_nativeBench(JNIEnv * env, jobject, jlong h, jint pp, jint tg, jlongArray out) {
    Session * s = S(h);
    g_abort.store(false);
    llama_memory_t mem = llama_get_memory(s->ctx);
    llama_memory_clear(mem, true);
    s->cached.clear();
    int nv = llama_vocab_n_tokens(s->vocab);
    std::vector<llama_token> toks(static_cast<size_t>(pp));
    for (int i = 0; i < pp; ++i) toks[static_cast<size_t>(i)] = (i * 31 + 7) % nv;
    int64_t t0 = now_us();
    int rc = eval_tokens(s, toks, 0, 0);
    int64_t t1 = now_us();
    if (rc != ST_OK) { llama_memory_clear(mem, true); return rc; }
    for (int i = 0; i < tg; ++i) {
        std::vector<llama_token> one{(i * 17 + 3) % nv};
        rc = eval_tokens(s, one, 0, pp + i);
        if (rc != ST_OK) break;
    }
    int64_t t2 = now_us();
    llama_memory_clear(mem, true);
    jlong r[2] = {t1 - t0, t2 - t1};
    env->SetLongArrayRegion(out, 0, 2, r);
    return rc;
}

}  // extern "C"
