package app.kiln.inference

import android.app.ActivityManager
import android.content.Context
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.ContextWindow
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.llama.GenerationEvent
import app.kiln.llama.SamplingParams
import app.kiln.models.ModelRepository
import app.kiln.providers.ProviderRepository
import app.kiln.providers.OpenAiCompatibleClient
import app.kiln.providers.RemoteEvent
import app.kiln.providers.RemoteSampling
import app.kiln.core.chat.ProviderRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

data class ModelTarget(val ref: String, val label: String, val location: ProcessingLocation)

class GatewayException(message: String) : Exception(message)

/**
 * One way for every feature other than chat (agent, documents, automation, ...) to ask a
 * model for text, with the same rules as chat: the processing mode is enforced (nothing
 * is sent to a LAN or cloud provider the mode does not allow, and there is no silent
 * fallback), provider limits apply, and usage is recorded.
 */
class ModelGateway(
    private val context: Context,
    private val settings: StateFlow<SettingsSnapshot>,
    private val inference: InferenceController,
    private val models: ModelRepository,
    private val providers: ProviderRepository,
) {
    suspend fun targets(): List<ModelTarget> =
        models.installed.value.map { ModelTarget(it.ref, it.name, ProcessingLocation.Local) } +
            providers.providers.first().filter { it.enabled }.map { ModelTarget("provider:${it.id}", "${it.name} · ${it.model}", providers.location(it)) }

    suspend fun resolve(ref: String?): ModelTarget {
        val all = targets()
        return (if (ref.isNullOrBlank()) all.firstOrNull { it.location == ProcessingLocation.Local } ?: all.firstOrNull() else all.firstOrNull { it.ref == ref })
            ?: throw GatewayException(if (ref.isNullOrBlank()) "No model is available. Install one in Model Library or add a provider." else "The model $ref is no longer available.")
    }

    /** Streams text from [ref]. The flow ends when the model stops; collecting cancellation stops generation. */
    fun complete(ref: String?, messages: List<PromptMessage>, maxTokens: Int? = null, temperature: Float? = null,
                 media: List<OpenAiCompatibleClient.Attachment> = emptyList()): Flow<String> = flow {
        val s = settings.value
        val target = resolve(ref)
        val mode = ProcessingMode.of(s[Settings.processingMode])
        if (!mode.allows(target.location))
            throw GatewayException("Blocked: ${target.label} is ${target.location.label}, but Settings › Network allows ${mode.label}. Nothing was sent.")
        val maxT = maxTokens ?: s[Settings.maxTokens].toInt()
        val temp = temperature ?: (s[Settings.temperature] / 100f)
        if (target.location == ProcessingLocation.Local) {
            val model = models.find(target.ref) ?: throw GatewayException("Model file missing.")
            if (inference.tooHot) throw GatewayException("The device is too hot; generation is paused (Settings › Hardware).")
            inference.busy = true
            try {
                val loaded = inference.ensureLoaded(model, availableRam())
                if (media.isNotEmpty())
                    inference.ensureProjector(model, models.projectorFor(model), media.any { it.mime.startsWith("image/") }, media.any { !it.mime.startsWith("image/") })
                val fit = ContextWindow.fit(messages, loaded.context - maxT.coerceAtMost(loaded.context / 2)) { inference.engine.countPromptTokens(it) }
                if (!fit.fits) throw GatewayException("The input is too long for this model's ${loaded.context}-token context.")
                val sampling = SamplingParams(temperature = temp, topP = s[Settings.topP] / 100f, topK = s[Settings.topK],
                    minP = s[Settings.minP] / 100f, repeatPenalty = s[Settings.repeatPenalty] / 100f, seed = s[Settings.seed], maxTokens = maxT)
                (if (media.isEmpty()) inference.engine.generate(fit.messages, sampling)
                 else inference.engine.generateWithMedia(fit.messages, media.map { it.bytes }, sampling)).collect { ev ->
                    when (ev) {
                        is GenerationEvent.Text -> emit(ev.text)
                        is GenerationEvent.Finished -> providers.record("local", ev.stats.promptTokens + ev.stats.cachedTokens, ev.stats.generatedTokens, false)
                    }
                }
            } finally {
                inference.busy = false
                inference.touch()
            }
        } else {
            val p = providers.get(target.ref.removePrefix("provider:")) ?: throw GatewayException("Provider removed.")
            providers.limitReason(p)?.let { throw GatewayException("${p.name}: $it") }
            var done: RemoteEvent.Done? = null
            val sb = StringBuilder()
            providers.client.streamChat(p.baseUrl, providers.key(p.id), p.model, messages,
                RemoteSampling(temperature = temp, topP = s[Settings.topP] / 100f, maxTokens = maxT, seed = s[Settings.seed].takeIf { it >= 0 }, stop = emptyList()), media).collect { ev ->
                when (ev) {
                    is RemoteEvent.Text -> { sb.append(ev.text); emit(ev.text) }
                    is RemoteEvent.Done -> done = ev
                }
            }
            val d = done
            val est = d?.promptTokens == null || d.completionTokens == null
            providers.record(p.id, d?.promptTokens ?: messages.sumOf { ProviderRules.estimateTokens(it.content) },
                d?.completionTokens ?: ProviderRules.estimateTokens(sb.toString()), est)
        }
    }

    /** Collects a whole reply. */
    suspend fun ask(ref: String?, messages: List<PromptMessage>, maxTokens: Int? = null, temperature: Float? = null,
                    media: List<OpenAiCompatibleClient.Attachment> = emptyList()): String {
        val sb = StringBuilder()
        complete(ref, messages, maxTokens, temperature, media).collect { sb.append(it) }
        return sb.toString()
    }

    /** Throws unless the processing mode allows sending to [location]. */
    fun requireAllowed(location: ProcessingLocation, label: String) {
        val mode = ProcessingMode.of(settings.value[Settings.processingMode])
        if (!mode.allows(location))
            throw GatewayException("Blocked: $label is ${location.label}, but Settings › Network allows ${mode.label}. Nothing was sent.")
    }

    /** Blocks unless the processing mode allows sending to a provider; returns it and its key. */
    suspend fun remote(ref: String): Pair<app.kiln.data.ProviderEntity, String?> {
        val target = resolve(ref)
        if (target.location == ProcessingLocation.Local) throw GatewayException("${target.label} is a local model.")
        val mode = ProcessingMode.of(settings.value[Settings.processingMode])
        if (!mode.allows(target.location))
            throw GatewayException("Blocked: ${target.label} is ${target.location.label}, but Settings › Network allows ${mode.label}. Nothing was sent.")
        val p = providers.get(ref.removePrefix("provider:")) ?: throw GatewayException("Provider removed.")
        providers.limitReason(p)?.let { throw GatewayException("${p.name}: $it") }
        return p to providers.key(p.id)
    }

    private fun availableRam(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        return mi.availMem + (inference.engine.loaded?.sizeBytes ?: 0)
    }
}
