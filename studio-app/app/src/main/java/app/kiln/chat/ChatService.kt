package app.kiln.chat

import android.app.ActivityManager
import android.content.Context
import app.kiln.core.chat.ContextWindow
import app.kiln.core.chat.MessageTree
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.ProviderRules
import app.kiln.core.chat.Role
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.data.ConversationEntity
import app.kiln.data.KilnDb
import app.kiln.data.MessageEntity
import app.kiln.inference.InferenceController
import app.kiln.llama.FinishReason
import app.kiln.llama.GenerationEvent
import app.kiln.llama.SamplingParams
import app.kiln.models.ModelRepository
import app.kiln.providers.ProviderRepository
import app.kiln.providers.RemoteEvent
import app.kiln.providers.OpenAiCompatibleClient
import app.kiln.providers.RemoteSampling
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** The reply currently being generated, shown live before it is saved. */
data class LiveReply(
    val conversationId: String,
    val messageId: String,
    val text: String,
    val location: ProcessingLocation,
    val phase: String,
)

class ChatException(message: String) : Exception(message)

/**
 * Sends messages and produces replies. Routing is explicit: a chat targets
 * either a local model or one named provider, and the processing-mode
 * setting must allow that location. Nothing ever falls back to another
 * location silently; a blocked request is saved as an error reply that says why.
 */
class ChatService(
    private val context: Context,
    private val db: KilnDb,
    private val settings: StateFlow<SettingsSnapshot>,
    private val inference: InferenceController,
    private val models: ModelRepository,
    private val providers: ProviderRepository,
    private val scope: CoroutineScope,
) {
    private val dao = db.chat()
    private val _live = MutableStateFlow<LiveReply?>(null)
    val live: StateFlow<LiveReply?> = _live.asStateFlow()
    private var job: Job? = null

    suspend fun newConversation(modelRef: String?): String {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        dao.upsert(ConversationEntity(id = id, title = "New chat", createdAt = now, updatedAt = now, modelRef = modelRef))
        return id
    }

    /** Images (JPEG) attached to user messages, stored beside the database as files/attachments/<message id>/n.jpg. */
    val attachmentsDir = java.io.File(context.filesDir, "attachments")
    fun images(messageId: String): List<java.io.File> =
        java.io.File(attachmentsDir, messageId).listFiles { f -> f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.name }

    fun send(conversationId: String, text: String, images: List<ByteArray> = emptyList()) = launchTurn(conversationId) { conv, tree ->
        val parent = tree.thread(conv.activeLeafId).lastOrNull()
        val user = MessageEntity(UUID.randomUUID().toString(), conversationId, parent?.id, Role.User.wire, text.trim(), System.currentTimeMillis())
        if (images.isNotEmpty()) withContext(Dispatchers.IO) {
            val d = java.io.File(attachmentsDir, user.id).apply { mkdirs() }
            images.forEachIndexed { i, b -> java.io.File(d, "$i.jpg").writeBytes(b) }
        }
        dao.upsert(user)
        val title = if (conv.title == "New chat") text.trim().lineSequence().first().take(48) else conv.title
        dao.upsert(conv.copy(title = title, activeLeafId = user.id, updatedAt = user.createdAt))
        user.id
    }

    /** Edit = a new user message beside the old one (a new branch), then a fresh reply. */
    fun editAndResend(conversationId: String, messageId: String, newText: String) = launchTurn(conversationId) { conv, tree ->
        val old = tree.get(messageId) ?: throw ChatException("Message not found.")
        val user = MessageEntity(UUID.randomUUID().toString(), conversationId, old.parentId, Role.User.wire, newText.trim(), System.currentTimeMillis())
        withContext(Dispatchers.IO) { images(old.id).forEach { it.copyTo(java.io.File(java.io.File(attachmentsDir, user.id), it.name), true) } }
        dao.upsert(user)
        dao.upsert(conv.copy(activeLeafId = user.id, updatedAt = user.createdAt))
        user.id
    }

    /** Regenerate = another reply to the same user message, kept as a sibling. */
    fun regenerate(conversationId: String, assistantId: String) = launchTurn(conversationId) { _, tree ->
        tree.get(assistantId)?.parentId ?: throw ChatException("Nothing to regenerate.")
    }

    fun stop() {
        inference.engine.stop()
        job?.cancel()
    }

    suspend fun switchBranch(conversationId: String, toMessageId: String) {
        val conv = dao.getConversation(conversationId) ?: return
        val tree = tree(conversationId)
        dao.upsert(conv.copy(activeLeafId = tree.latestLeafUnder(toMessageId)))
    }

    suspend fun tree(conversationId: String) = MessageTree(dao.getMessages(conversationId), { it.id }, { it.parentId }, { it.createdAt })

    private fun launchTurn(conversationId: String, prepare: suspend (ConversationEntity, MessageTree<MessageEntity>) -> String) {
        if (job?.isActive == true) return
        job = scope.launch {
            val conv = dao.getConversation(conversationId) ?: return@launch
            val parentId = try { prepare(conv, tree(conversationId)) } catch (e: Exception) { return@launch }
            reply(conversationId, parentId)
        }
    }

    private suspend fun reply(conversationId: String, parentUserId: String) {
        val s = settings.value
        val conv = dao.getConversation(conversationId) ?: return
        val history = tree(conversationId).thread(parentUserId)
        val system = conv.systemPrompt ?: s[Settings.systemPrompt]
        val prompt = buildList {
            if (system.isNotBlank()) add(PromptMessage(Role.System, system))
            history.filter { it.error == null && it.role != Role.System.wire }.forEach {
                add(PromptMessage(if (it.role == Role.User.wire) Role.User else Role.Assistant, it.content))
            }
        }
        val media = withContext(Dispatchers.IO) { images(parentUserId).map { it.readBytes() } }
        val replyId = UUID.randomUUID().toString()
        val started = System.currentTimeMillis()
        val ref = conv.modelRef
        val provider = ref?.takeIf { it.startsWith("provider:") }?.let { providers.get(it.removePrefix("provider:")) }
        val location = provider?.let(providers::location) ?: ProcessingLocation.Local
        var base = MessageEntity(replyId, conversationId, parentUserId, Role.Assistant.wire, "", started, location = location.name)

        // NonCancellable: after Stop the coroutine is cancelled, and the partial reply must still be saved.
        suspend fun saveFinal(m: MessageEntity) = withContext(kotlinx.coroutines.NonCancellable) {
            dao.upsert(m)
            dao.getConversation(conversationId)?.let { dao.upsert(it.copy(activeLeafId = m.id, updatedAt = System.currentTimeMillis())) }
        }

        val mode = ProcessingMode.of(s[Settings.processingMode])
        if (!mode.allows(location)) {
            saveFinal(base.copy(error = "Blocked: this chat uses ${provider?.name ?: "a remote provider"} (${location.label}), but Settings › Network allows ${mode.label}. Nothing was sent."))
            return
        }

        val text = StringBuilder()
        var lastSave = 0L
        var lastEmit = 0L
        var lastPhase = ""
        suspend fun progress(phase: String) {
            val now = System.currentTimeMillis()
            // At most ~12 UI updates a second: re-rendering on every token made long replies freeze the screen.
            if (now - lastEmit >= 80 || phase != lastPhase) {
                lastEmit = now; lastPhase = phase
                _live.value = LiveReply(conversationId, replyId, text.toString(), location, phase)
            }
            if (now - lastSave > 1500) { lastSave = now; dao.upsert(base.copy(content = text.toString(), finishReason = "interrupted")) }
        }

        try {
            if (provider == null) {
                val model = models.find(ref) ?: models.find(inference.engine.loaded?.path?.let { "local:" + it.substringAfterLast('/') })
                    ?: models.installed.value.firstOrNull()
                    ?: throw ChatException("No local model is installed. Download one in Model Library.")
                if (inference.tooHot) throw ChatException("The device reports severe thermal status. Generation is paused until it cools down (Settings › Hardware).")
                _live.value = LiveReply(conversationId, replyId, "", location, "Loading ${model.name}…")
                inference.busy = true
                val loaded = inference.ensureLoaded(model, availableRam())
                base = base.copy(modelLabel = "${model.name} · ${loaded.backend.substringBefore(" — ").substringBefore(" (")}" +
                    (inference.cpuReason(loaded)?.let { " ($it)" } ?: ""))
                val maxTokens = s[Settings.maxTokens].toInt()
                val budget = loaded.context - maxTokens.coerceAtMost(loaded.context / 2)
                if (media.isNotEmpty()) {
                    _live.value = LiveReply(conversationId, replyId, "", location, "Loading image encoder…")
                    inference.ensureProjector(model, models.projectorFor(model), image = true, audio = false)
                }
                val fit = ContextWindow.fit(prompt, budget) { inferenceCount(it) }
                if (!fit.fits) throw ChatException("This message is too long for the model's ${loaded.context}-token context. Raise the context length in Settings › Models or shorten it.")
                val sampling = SamplingParams(
                    temperature = s[Settings.temperature] / 100f, topP = s[Settings.topP] / 100f, topK = s[Settings.topK],
                    minP = s[Settings.minP] / 100f, repeatPenalty = s[Settings.repeatPenalty] / 100f,
                    seed = s[Settings.seed], maxTokens = maxTokens,
                    stopSequences = s[Settings.stopSequences].split(',').map { it.trim() }.filter { it.isNotEmpty() },
                )
                progress(if (fit.droppedTurns > 0) "Reading prompt (${fit.droppedTurns} oldest messages left out to fit)…" else "Reading prompt…")
                if (media.isNotEmpty() && fit.messages.lastOrNull()?.role != Role.User) throw ChatException("The message with the images did not fit in the context.")
                (if (media.isEmpty()) inference.engine.generate(fit.messages, sampling)
                 else inference.engine.generateWithMedia(fit.messages, media, sampling)).collect { ev ->
                    when (ev) {
                        is GenerationEvent.Text -> { text.append(ev.text); progress("Generating on device (${loaded.backend.substringBefore(" — ")})") }
                        is GenerationEvent.Finished -> {
                            val reason = when (ev.reason) {
                                FinishReason.Stopped -> if (inference.tooHot) "thermal" else "stopped"
                                else -> ev.reason.name.lowercase()
                            }
                            base = base.copy(
                                promptTokens = ev.stats.promptTokens + ev.stats.cachedTokens,
                                generatedTokens = ev.stats.generatedTokens,
                                tokensPerSecond = ev.stats.tokensPerSecond,
                                finishReason = reason + if (ev.usedFallbackTemplate) ",fallback-template" else "",
                            )
                            providers.record("local", ev.stats.promptTokens + ev.stats.cachedTokens, ev.stats.generatedTokens, false)
                        }
                    }
                }
            } else {
                if (!provider.enabled) throw ChatException("${provider.name} is disabled in Settings › Network.")
                providers.limitReason(provider)?.let { throw ChatException("${provider.name}: $it Requests are paused until tomorrow or until you raise the limit.") }
                base = base.copy(modelLabel = "${provider.name} · ${provider.model}")
                progress("Waiting for ${provider.name} (${location.label})…")
                val t0 = System.currentTimeMillis()
                var done: RemoteEvent.Done? = null
                providers.client.streamChat(provider.baseUrl, providers.key(provider.id), provider.model, prompt, RemoteSampling(
                    temperature = s[Settings.temperature] / 100f, topP = s[Settings.topP] / 100f, maxTokens = s[Settings.maxTokens].toInt(),
                    seed = s[Settings.seed].takeIf { it >= 0 },
                    stop = s[Settings.stopSequences].split(',').map { it.trim() }.filter { it.isNotEmpty() },
                ), media.map { OpenAiCompatibleClient.Attachment("image/jpeg", it) }).collect { ev ->
                    when (ev) {
                        is RemoteEvent.Text -> { text.append(ev.text); progress("Streaming from ${provider.name} (${location.label})") }
                        is RemoteEvent.Done -> done = ev
                    }
                }
                val d = done
                val estimated = d?.promptTokens == null || d.completionTokens == null
                val pt = d?.promptTokens ?: prompt.sumOf { ProviderRules.estimateTokens(it.content) }
                val ct = d?.completionTokens ?: ProviderRules.estimateTokens(text.toString())
                providers.record(provider.id, pt, ct, estimated)
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                base = base.copy(promptTokens = pt, generatedTokens = ct, tokensPerSecond = if (secs > 0) ct / secs else null,
                    finishReason = (d?.finishReason ?: "stop") + if (estimated) ",estimated-tokens" else "")
            }
            saveFinal(base.copy(content = text.toString()))
        } catch (e: CancellationException) {
            saveFinal(base.copy(content = text.toString(), finishReason = "stopped"))
        } catch (e: Exception) {
            saveFinal(base.copy(content = text.toString(), error = e.message ?: e.javaClass.simpleName))
        } finally {
            inference.busy = false
            inference.touch()
            _live.value = null
        }
    }

    private suspend fun inferenceCount(m: List<PromptMessage>) = inference.engine.countPromptTokens(m)

    private fun availableRam(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        // A model already loaded is part of "used" memory; count it as available for a reload.
        return mi.availMem + (inference.engine.loaded?.sizeBytes ?: 0)
    }
}
