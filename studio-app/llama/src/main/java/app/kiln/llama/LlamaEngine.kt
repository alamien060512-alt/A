package app.kiln.llama

import android.content.Context
import app.kiln.core.chat.ChatMlFormatter
import app.kiln.core.chat.PromptMessage
import app.kiln.core.text.StopSequenceFilter
import app.kiln.core.text.Utf8StreamDecoder
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class LlamaException(message: String) : Exception(message)

data class LoadParams(
    val contextLength: Int = 4096,
    val threads: Int = 4,
    val batchSize: Int = 256,
    val useMmap: Boolean = true,
    /** -1 auto, 0 off, 1 on (llama_flash_attn_type). */
    val flashAttention: Int = -1,
    /** ggml device name to offload to (e.g. "GPUOpenCL", "HTP0"); empty = CPU only. */
    val device: String = "",
    /** Layers to offload to [device]; 999 = all that fit. Ignored on CPU. */
    val gpuLayers: Int = 999,
)

data class SamplingParams(
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val topK: Int = 40,
    val minP: Float = 0.05f,
    val repeatPenalty: Float = 1.1f,
    val repeatLastN: Int = 64,
    val seed: Int = -1,
    val maxTokens: Int = 1024,
    val stopSequences: List<String> = emptyList(),
)

data class BackendDevice(val name: String, val description: String, val type: String, val freeBytes: Long, val totalBytes: Long) {
    val isCpu get() = type == "cpu"
    /** What a person would call it. */
    val kind: String get() = when {
        isCpu -> "CPU"
        name.startsWith("HTP") -> "NPU (Hexagon)"
        name.contains("OpenCL", true) -> "GPU (OpenCL)"
        name.contains("Vulkan", true) -> "GPU (Vulkan)"
        type == "gpu" || type == "igpu" -> "GPU"
        type == "accel" -> "Accelerator"
        else -> "Device"
    }
    val label: String get() = "$kind · ${description.ifBlank { name }}"
}

data class RuntimeInfo(val systemInfo: String, val devices: List<BackendDevice>, val acceleratorLog: String = "") {
    /** The ggml CPU variant line, e.g. "CPU : NEON = 1 | ARM_FMA = 1 | DOTPROD = 1 ...". */
    val cpuFeatures: List<String> get() = systemInfo.split('|').map { it.trim() }
        .filter { it.endsWith("= 1") }.map { it.removeSuffix("= 1").trim().removePrefix("CPU :").trim() }
}

data class LoadedModel(
    val path: String,
    val description: String,
    val parameters: Long,
    val sizeBytes: Long,
    val trainedContext: Int,
    val context: Int,
    val hasChatTemplate: Boolean,
    val params: LoadParams,
    /** Where the weights really are, from llama.cpp's own load report, e.g. "NPU (Hexagon) 29/29 layers" or "CPU". */
    val backend: String,
    val offloadedLayers: Int = 0,
    val totalLayers: Int = 0,
    val loadMillis: Long,
)

data class GenerationStats(
    val promptTokens: Long,
    val cachedTokens: Long,
    val promptMillis: Double,
    val generatedTokens: Long,
    val generationMillis: Double,
) {
    val promptTokensPerSecond get() = if (promptMillis > 0) promptTokens / (promptMillis / 1000) else 0.0
    val tokensPerSecond get() = if (generationMillis > 0) generatedTokens / (generationMillis / 1000) else 0.0
}

enum class FinishReason { EndOfText, Stopped, StopSequence, MaxTokens, ContextFull }

sealed interface GenerationEvent {
    data class Text(val text: String) : GenerationEvent
    data class Finished(val reason: FinishReason, val stats: GenerationStats, val usedFallbackTemplate: Boolean) : GenerationEvent
}

data class BenchResult(val promptTokens: Int, val genTokens: Int, val ppTokensPerSecond: Double, val tgTokensPerSecond: Double)

sealed interface EngineState {
    data object Idle : EngineState
    data class Loading(val path: String) : EngineState
    data class Ready(val model: LoadedModel) : EngineState
    data class Failed(val message: String) : EngineState
}

/**
 * The one place llama.cpp is driven from. Every native call runs on a single
 * dedicated thread; only [stop] crosses threads. One model at a time: loading
 * a new one unloads the previous model first, so two large models never sit
 * in memory together.
 */
class LlamaEngine(private val context: Context) {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "kiln-llama").apply { priority = Thread.NORM_PRIORITY } }
    private val dispatcher = thread.asCoroutineDispatcher()
    private var handle = 0L
    @Volatile var runtime: RuntimeInfo? = null; private set

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    suspend fun runtimeInfo(): RuntimeInfo = withContext(dispatcher) {
        runtime ?: run {
            System.setProperty("kiln.nativeLibraryDir", context.applicationInfo.nativeLibraryDir)
            val sys = LlamaNative.nativeInit(context.applicationInfo.nativeLibraryDir)
            val devs = LlamaNative.nativeDevices().map {
                val p = it.split('\t')
                BackendDevice(p[0], p.getOrElse(1) { "" }, p.getOrElse(2) { "other" }, p.getOrElse(3) { "0" }.toLong(), p.getOrElse(4) { "0" }.toLong())
            }
            RuntimeInfo(sys, devs, LlamaNative.nativeLog()).also { runtime = it }
        }
    }

    suspend fun load(path: String, params: LoadParams, note: String? = null): LoadedModel {
        runtimeInfo()
        return withContext(dispatcher) {
            if (handle != 0L) { LlamaNative.nativeUnload(handle); handle = 0L }
            projector = null
            _state.value = EngineState.Loading(path)
            val t0 = System.nanoTime()
            val h = LlamaNative.nativeLoad(path, params.contextLength, params.threads, params.batchSize, params.useMmap, params.flashAttention, params.device, params.gpuLayers)
            if (h == 0L) {
                val msg = LlamaNative.nativeLastError().trim().ifEmpty { "Model failed to load." }
                _state.value = EngineState.Failed(msg)
                throw LlamaException(msg)
            }
            handle = h
            val offload = LlamaNative.nativeOffload()
            val info = LlamaNative.nativeModelInfo(h).lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            val model = LoadedModel(
                path = path,
                description = info["desc"].orEmpty(),
                parameters = info["params"]?.toLongOrNull() ?: 0,
                sizeBytes = info["size"]?.toLongOrNull() ?: 0,
                trainedContext = info["ctx_train"]?.toIntOrNull() ?: 0,
                context = info["ctx"]?.toIntOrNull() ?: params.contextLength,
                hasChatTemplate = info["chat_template"] == "yes",
                params = params,
                backend = backendLabel(params) + (note?.let { " — $it" } ?: ""),
                offloadedLayers = offload[0],
                totalLayers = offload[1],
                loadMillis = (System.nanoTime() - t0) / 1_000_000,
            )
            _state.value = EngineState.Ready(model)
            model
        }
    }

    private fun backendLabel(p: LoadParams): String {
        if (p.device.isEmpty()) return "CPU"
        val o = LlamaNative.nativeOffload()
        val kind = runtime?.devices?.firstOrNull { it.name == p.device }?.kind ?: p.device
        return when {
            o[0] <= 0 -> "CPU (nothing offloaded to $kind)"
            o[0] < o[1] -> "$kind ${o[0]}/${o[1]} layers + CPU"
            else -> "$kind ${o[0]}/${o[1]} layers"
        }
    }

    suspend fun unload() = withContext(dispatcher) {
        if (handle != 0L) { LlamaNative.nativeUnload(handle); handle = 0L }
        projector = null
        _state.value = EngineState.Idle
    }

    val loaded: LoadedModel? get() = (state.value as? EngineState.Ready)?.model

    /** Formats with the model's own template, or ChatML when it has none it can apply. */
    private fun format(messages: List<PromptMessage>): Pair<String, Boolean> {
        val roles = messages.map { it.role.wire.toByteArray() }.toTypedArray()
        val contents = messages.map { it.content.toByteArray() }.toTypedArray()
        val bytes = LlamaNative.nativeApplyTemplate(handle, roles, contents, true)
        return if (bytes != null) String(bytes, Charsets.UTF_8) to false else ChatMlFormatter.format(messages) to true
    }

    suspend fun countPromptTokens(messages: List<PromptMessage>): Int = withContext(dispatcher) {
        check(handle != 0L) { "No model loaded" }
        LlamaNative.nativeCountTokens(handle, format(messages).first.toByteArray())
    }

    /**
     * Streams a reply. Cancelling the collector stops generation at the next
     * token; [stop] also interrupts prompt processing.
     */
    fun generate(messages: List<PromptMessage>, sampling: SamplingParams): Flow<GenerationEvent> = run(messages, sampling, null)

    /**
     * Streams a reply about [media] (image or audio file bytes) using the attached projector.
     * The last user message gets one media marker per item, placed before its text.
     */
    fun generateWithMedia(messages: List<PromptMessage>, media: List<ByteArray>, sampling: SamplingParams): Flow<GenerationEvent> = run(messages, sampling, media)

    private fun run(messages: List<PromptMessage>, sampling: SamplingParams, media: List<ByteArray>?): Flow<GenerationEvent> = callbackFlow {
        val job = launch(dispatcher) {
            if (handle == 0L) { close(LlamaException("No model is loaded.")); return@launch }
            if (media != null && projector == null) { close(LlamaException("No vision/audio projector is attached to this model.")); return@launch }
            val msgs = if (media == null) messages else {
                val marker = LlamaNative.nativeMediaMarker()
                val i = messages.indexOfLast { it.role == app.kiln.core.chat.Role.User }
                messages.mapIndexed { j, m -> if (j == i) m.copy(content = marker.repeat(media.size) + "\n" + m.content) else m }
            }
            val (prompt, fallback) = format(msgs)
            val stops = sampling.stopSequences + if (fallback) ChatMlFormatter.stops else emptyList()
            val decoder = Utf8StreamDecoder()
            val filter = StopSequenceFilter(stops)
            val stats = LongArray(5)
            val scope = this
            val sink = TokenSink { bytes ->
                val shown = filter.push(decoder.feed(bytes))
                if (shown.isNotEmpty()) trySend(GenerationEvent.Text(shown))
                !filter.stopped && scope.isActive
            }
            val rc = if (media == null) LlamaNative.nativeGenerate(
                handle, prompt.toByteArray(),
                sampling.temperature, sampling.topP, sampling.topK, sampling.minP,
                sampling.repeatPenalty, sampling.repeatLastN, sampling.seed, sampling.maxTokens, sink, stats,
            ) else LlamaNative.nativeGenerateMedia(
                handle, prompt.toByteArray(), media.toTypedArray(),
                sampling.temperature, sampling.topP, sampling.topK, sampling.minP,
                sampling.repeatPenalty, sampling.repeatLastN, sampling.seed, sampling.maxTokens, sink, stats,
            )
            val tail = filter.push(decoder.finish()) + filter.finish()
            if (tail.isNotEmpty()) trySend(GenerationEvent.Text(tail))
            val s = GenerationStats(stats[0], stats[4], stats[1] / 1000.0, stats[2], stats[3] / 1000.0)
            val detail = LlamaNative.nativeLastError().trim()
            when (rc) {
                LlamaNative.Status.ERR_TOKENIZE -> close(LlamaException(if (media != null && detail.isNotEmpty()) "Media input failed: $detail" else "The prompt could not be tokenized."))
                LlamaNative.Status.ERR_PROMPT_TOO_LONG -> close(LlamaException(if (detail.isNotEmpty() && media != null) "Too long: $detail" else "The conversation is longer than the model's context window."))
                LlamaNative.Status.ERR_DECODE -> close(LlamaException("Inference failed: $detail"))
                else -> {
                    val reason = when {
                        filter.stopped -> FinishReason.StopSequence
                        rc == LlamaNative.Status.STOPPED -> FinishReason.Stopped
                        rc == LlamaNative.Status.CONTEXT_FULL -> FinishReason.ContextFull
                        rc == LlamaNative.Status.MAX_TOKENS -> FinishReason.MaxTokens
                        else -> FinishReason.EndOfText
                    }
                    trySend(GenerationEvent.Finished(reason, s, fallback))
                    close()
                }
            }
        }
        awaitClose { if (job.isActive) stop() }
    }

    /** The projector attached to the loaded model: its path and what it accepts. */
    data class Projector(val path: String, val vision: Boolean, val audio: Boolean)
    @Volatile var projector: Projector? = null; private set

    /** Attaches a projector (mmproj) to the loaded model; it is dropped when the model unloads. */
    suspend fun attachProjector(path: String, threads: Int, useGpu: Boolean): Projector = withContext(dispatcher) {
        check(handle != 0L) { "No model loaded" }
        projector?.takeIf { it.path == path }?.let { return@withContext it }
        val caps = LlamaNative.nativeMtmdLoad(handle, path, threads, useGpu)
        if (caps < 0) { projector = null; throw LlamaException(LlamaNative.nativeLastError().trim().ifEmpty { "The projector does not fit this model." }) }
        Projector(path, caps and 1 != 0, caps and 2 != 0).also { projector = it }
    }

    /** Safe from any thread at any time, including while a model is unloading. */
    fun stop() {
        if (runtime != null) LlamaNative.nativeRequestStop(0)
    }

    suspend fun bench(promptTokens: Int = 256, genTokens: Int = 64): BenchResult = withContext(dispatcher) {
        check(handle != 0L) { "No model loaded" }
        val out = LongArray(2)
        val rc = LlamaNative.nativeBench(handle, promptTokens, genTokens, out)
        if (rc != 0) throw LlamaException("Benchmark failed (code $rc).")
        BenchResult(promptTokens, genTokens, promptTokens / (out[0] / 1e6), genTokens / (out[1] / 1e6))
    }
}
