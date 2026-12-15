package app.kiln.chat

import android.app.ActivityManager
import android.content.Context
import app.kiln.core.AppBrand
import app.kiln.core.text.FileIntent
import app.kiln.core.docs.DocText
import app.kiln.core.docs.Retrieval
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

/** The instructions that make a small model draw a decent SVG, with one example of the quality wanted. */
object DrawPrompt {
    private const val Example = """<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">
  <defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#1e3a8a"/><stop offset="1" stop-color="#7c3aed"/></linearGradient></defs>
  <rect width="512" height="512" rx="96" fill="url(#bg)"/>
  <circle cx="256" cy="230" r="120" fill="#ffffff" opacity="0.15"/>
  <path d="M170 300 L256 140 L342 300 Z" fill="#fbbf24"/>
  <rect x="206" y="300" width="100" height="70" rx="12" fill="#f97316"/>
  <text x="256" y="432" font-family="sans-serif" font-size="52" font-weight="700" text-anchor="middle" fill="#ffffff">Bright</text>
</svg>"""

    fun wrap(request: String) = """Draw this as a polished, modern flat-design SVG picture.
Rules: reply with one short sentence, then exactly one ```svg code block and nothing after it.
- Use width="512" height="512" viewBox="0 0 512 512", and start with a full-size background shape or gradient.
- Build the subject from 6 to 15 simple shapes (circle, ellipse, rect with rx, path, polygon), centred, filling most of the canvas.
- Use a harmonious palette of 3 to 5 colours; use gradients and a little transparency for depth.
- Only add text if the request needs words, with font-family="sans-serif" and text-anchor="middle".
- No scripts, no external links, no images, no comments.
Example of the quality wanted (a logo badge):
```svg
$Example
```
Now draw: $request"""
}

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
        dao.emptyConversation()?.let { e ->
            val now = System.currentTimeMillis()
            dao.upsert(e.copy(updatedAt = now, modelRef = e.modelRef ?: modelRef))
            return e.id
        }
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        dao.upsert(ConversationEntity(id = id, title = "New chat", createdAt = now, updatedAt = now, modelRef = modelRef))
        return id
    }

    /** Set by KilnApp once the media service exists: makes an image with a provider and returns the PNG. */
    var imageGenerator: (suspend (providerRef: String, prompt: String, size: String) -> java.io.File)? = null
    /** Makes a picture on this device; [onProgress] receives short status text. Set by KilnApp. */
    var deviceImageGenerator: (suspend (request: String, onProgress: (String) -> Unit) -> java.io.File)? = null
    var deviceImageAvailable: () -> Boolean = { false }
    /** Asks the on-device picture maker to stop. */
    var imageStop: () -> Unit = {}
    /** The provider chosen for image generation, or null. */
    var imageProviderRef: () -> String? = { null }

    /**
     * Everything attached to a message lives in files/attachments/<message id>/:
     * images (*.jpg, *.png), documents (doc-N.txt: "# title" then "@@ label" sections), a video
     * note (video.txt) and the kind of creation requested (create.txt: "image" or "draw").
     */
    val attachmentsDir = java.io.File(context.filesDir, "attachments")
    private fun dirOf(messageId: String) = java.io.File(attachmentsDir, messageId)

    fun images(messageId: String): List<java.io.File> =
        dirOf(messageId).listFiles { f -> f.name.endsWith(".jpg") || f.name.endsWith(".png") }.orEmpty().sortedBy { it.name }

    fun docs(messageId: String): List<DocText> =
        dirOf(messageId).listFiles { f -> f.name.startsWith("doc-") && f.name.endsWith(".txt") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
            runCatching {
                val lines = f.readText().lines()
                val title = lines.first().removePrefix("# ")
                val sections = ArrayList<DocText.Section>()
                var label = "text"; val sb = StringBuilder()
                fun flush() { if (sb.isNotBlank()) sections += DocText.Section(label, sb.toString().trim()); sb.clear() }
                lines.drop(1).forEach { l -> if (l.startsWith("@@ ")) { flush(); label = l.removePrefix("@@ ") } else sb.append(l).append('\n') }
                flush()
                DocText(title, sections)
            }.getOrNull()
        }

    /** Files Kiln built from a reply (zip, PDF, Word, Excel...), shown as file cards. */
    fun files(messageId: String): List<java.io.File> =
        java.io.File(dirOf(messageId), "files").listFiles().orEmpty().sortedBy { it.name }

    /** The website Kiln built for a reply (index.html, style.css, script.js), if any. */
    fun site(messageId: String): List<app.kiln.core.text.CodeFile>? =
        java.io.File(dirOf(messageId), "site").listFiles().orEmpty().sortedBy { it.name }.map { app.kiln.core.text.CodeFile(it.name, it.readText()) }.takeIf { it.isNotEmpty() }

    private fun siteJson(messageId: String): String? = java.io.File(dirOf(messageId), "site.json").takeIf { it.exists() }?.readText()

    fun videoNote(messageId: String): String? = java.io.File(dirOf(messageId), "video.txt").takeIf { it.exists() }?.readText()
    fun createKind(messageId: String): String? = java.io.File(dirOf(messageId), "create.txt").takeIf { it.exists() }?.readText()?.trim()

    private fun saveAttachments(id: String, images: List<ByteArray>, docs: List<DocText>, video: String?, create: String?) {
        if (images.isEmpty() && docs.isEmpty() && video == null && create == null) return
        val d = dirOf(id).apply { mkdirs() }
        images.forEachIndexed { i, b -> java.io.File(d, "$i.jpg").writeBytes(b) }
        docs.forEachIndexed { i, doc ->
            java.io.File(d, "doc-$i.txt").writeText("# ${doc.title}\n" + doc.sections.joinToString("") { "@@ ${it.label}\n${it.text}\n" })
        }
        video?.let { java.io.File(d, "video.txt").writeText(it) }
        create?.let { java.io.File(d, "create.txt").writeText(it) }
    }

    /**
     * [create] is "image" (make a picture with the image provider) or "draw" (the model draws it as SVG).
     * [video] describes an attached video whose frames are in [images].
     */
    fun send(conversationId: String, text: String, images: List<ByteArray> = emptyList(), docs: List<DocText> = emptyList(),
             video: String? = null, create: String? = null) = launchTurn(conversationId) { conv, tree ->
        val parent = tree.thread(conv.activeLeafId).lastOrNull()
        val user = MessageEntity(UUID.randomUUID().toString(), conversationId, parent?.id, Role.User.wire, text.trim(), System.currentTimeMillis())
        withContext(Dispatchers.IO) { saveAttachments(user.id, images, docs, video, create) }
        dao.upsert(user)
        val title = if (conv.title == "New chat") text.trim().lineSequence().first().take(48) else conv.title
        dao.upsert(conv.copy(title = title, activeLeafId = user.id, updatedAt = user.createdAt))
        user.id
    }

    /** Edit = a new user message beside the old one (a new branch), then a fresh reply. */
    fun editAndResend(conversationId: String, messageId: String, newText: String) = launchTurn(conversationId) { conv, tree ->
        val old = tree.get(messageId) ?: throw ChatException("Message not found.")
        val user = MessageEntity(UUID.randomUUID().toString(), conversationId, old.parentId, Role.User.wire, newText.trim(), System.currentTimeMillis())
        withContext(Dispatchers.IO) {
            dirOf(old.id).listFiles().orEmpty().forEach { it.copyTo(java.io.File(dirOf(user.id).apply { mkdirs() }, it.name), true) }
        }
        dao.upsert(user)
        dao.upsert(conv.copy(activeLeafId = user.id, updatedAt = user.createdAt))
        user.id
    }

    /** Regenerate = another reply to the same user message, kept as a sibling. */
    fun regenerate(conversationId: String, assistantId: String) = launchTurn(conversationId) { _, tree ->
        tree.get(assistantId)?.parentId ?: throw ChatException("Nothing to regenerate.")
    }

    fun stop() {
        imageStop()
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
        // The identity is fixed: a chat's own system prompt can add to it but not replace it.
        val system = AppBrand.IDENTITY + "\n" + (conv.systemPrompt ?: s[Settings.systemPrompt])
        val prompt = buildList {
            if (system.isNotBlank()) add(PromptMessage(Role.System, system))
            history.filter { it.error == null && it.role != Role.System.wire }.forEach {
                add(PromptMessage(if (it.role == Role.User.wire) Role.User else Role.Assistant, it.content))
            }
        }
        val media = withContext(Dispatchers.IO) { images(parentUserId).map { it.readBytes() } }
        val kind = createKind(parentUserId)
        val userDocs = withContext(Dispatchers.IO) { history.filter { it.role == Role.User.wire }.flatMap { docs(it.id) } }
        val videoNote = videoNote(parentUserId)
        val lastRequest = history.lastOrNull { it.role == Role.User.wire }?.content.orEmpty()
        // A website: the model writes only the content (JSON); Kiln designs and builds the page.
        val currentSite = history.lastOrNull { it.role == Role.Assistant.wire && siteJson(it.id) != null }?.let { siteJson(it.id) }
        val siteEdit = kind == null && media.isEmpty() && app.kiln.core.web.SiteIntent.wantsSiteEdit(lastRequest, currentSite != null)
        val siteMode = kind == null && media.isEmpty() && (siteEdit || app.kiln.core.web.SiteIntent.wantsNewSite(lastRequest))
        /** The last user message as the model should see it: video note, drawing request and document passages added. */
        fun decorate(msgs: List<PromptMessage>, docBudget: Int): List<PromptMessage> {
            val i = msgs.indexOfLast { it.role == Role.User }
            if (i < 0) return msgs
            val q = msgs[i].content
            if (siteMode) return msgs.toMutableList().also { it[i] = PromptMessage(Role.User,
                if (siteEdit) app.kiln.core.web.SiteInstruction.edit(q, currentSite.orEmpty()) else app.kiln.core.web.SiteInstruction.create(q)) }
            val parts = ArrayList<String>()
            videoNote?.let { parts += it }
            Retrieval.chatContext(userDocs, q, docBudget)?.let { parts += it }
            (FileIntent.instruction(FileIntent.detect(q)).ifEmpty {
                if (FileIntent.asksForFiles(q)) "The user wants file(s). Kiln saves your code blocks as real files, so write each file in full in its own code block with its name in bold on the line before it (for example **index.html**), and never say you cannot create files." else ""
            }).takeIf { it.isNotEmpty() }?.let { parts += it }
            parts += if (kind == "draw") DrawPrompt.wrap(q) else q
            return msgs.toMutableList().also { it[i] = PromptMessage(Role.User, parts.joinToString("\n\n")) }
        }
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

        if (kind == "image") {
            replyWithImage(conversationId, replyId, parentUserId, history.lastOrNull { it.role == Role.User.wire }?.content.orEmpty(), base, ::saveFinal)
            return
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
                _live.value = LiveReply(conversationId, replyId, if (siteMode) "" else text.toString(), location, if (siteMode && !phase.startsWith("Loading")) "Designing your website…" else phase)
            }
            if (now - lastSave > 1500) { lastSave = now; dao.upsert(base.copy(content = if (siteMode) "" else text.toString(), finishReason = "interrupted")) }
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
                // A whole site's content needs more room than a chat answer.
                val maxTokens = s[Settings.maxTokens].toInt().let { if (siteMode) maxOf(it, 2400) else it }
                val budget = loaded.context - maxTokens.coerceAtMost(loaded.context / 2)
                if (media.isNotEmpty()) {
                    _live.value = LiveReply(conversationId, replyId, "", location, "Loading image encoder…")
                    inference.ensureProjector(model, models.projectorFor(model), image = true, audio = false)
                }
                val docBudget = ((loaded.context - maxTokens.coerceAtMost(loaded.context / 2)) / 2 * 3).coerceIn(1500, 14_000)
                val fit = ContextWindow.fit(decorate(prompt, docBudget), budget) { inferenceCount(it) }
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
                val sent = decorate(prompt, 24_000)
                progress("Waiting for ${provider.name} (${location.label})…")
                val t0 = System.currentTimeMillis()
                var done: RemoteEvent.Done? = null
                providers.client.streamChat(provider.baseUrl, providers.key(provider.id), provider.model, sent, RemoteSampling(
                    temperature = s[Settings.temperature] / 100f, topP = s[Settings.topP] / 100f, maxTokens = s[Settings.maxTokens].toInt().let { if (siteMode) maxOf(it, 2400) else it },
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
                val pt = d?.promptTokens ?: sent.sumOf { ProviderRules.estimateTokens(it.content) }
                val ct = d?.completionTokens ?: ProviderRules.estimateTokens(text.toString())
                providers.record(provider.id, pt, ct, estimated)
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                base = base.copy(promptTokens = pt, generatedTokens = ct, tokensPerSecond = if (secs > 0) ct / secs else null,
                    finishReason = (d?.finishReason ?: "stop") + if (estimated) ",estimated-tokens" else "")
            }
            val request = lastRequest
            if (siteMode) {
                val summary = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { buildSite(replyId, request, text.toString(), siteEdit) }
                saveFinal(base.copy(content = summary))
            } else {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { ReplyFiles.build(request, text.toString(), java.io.File(dirOf(replyId), "files")) }
                saveFinal(base.copy(content = text.toString()))
            }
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

    /** Reads the model's JSON, builds the site files and a .zip beside them, and returns the message to show. */
    private fun buildSite(replyId: String, request: String, reply: String, edited: Boolean): String {
        val readable = app.kiln.core.web.SiteSpec.readObject(reply)?.optJSONArray("sections") != null
        val spec = app.kiln.core.web.SiteSpec.parse(reply, request)
        val files = app.kiln.core.web.SiteBuilder.build(spec)
        val d = dirOf(replyId)
        java.io.File(d, "site").apply { deleteRecursively(); mkdirs() }.let { dir -> files.forEach { java.io.File(dir, it.path).writeText(it.content) } }
        java.io.File(d, "site.json").writeText(spec.toJson())
        java.io.File(d, "files").apply { mkdirs() }.let { dir ->
            java.io.File(dir, ReplyFiles.title("# ${spec.title}", spec.title) + ".zip").outputStream().use { app.kiln.core.text.CodeFiles.zip(files, it) }
        }
        val sections = spec.sections.count { it.type != "hero" }
        return buildString {
            append(if (edited) "I updated **${spec.title}**. " else "I built **${spec.title}**: a ${spec.theme}-themed website with ${sections + 1} sections. ")
            append("Tap **Preview** to see it, or save the .zip. ")
            append("To change it just tell me, for example “make it dark blue”, “add a pricing section” or “change the title to …”.")
            if (!readable) append("\n\n_I couldn't read the design the model wrote, so I used a standard layout built from your request._")
        }
    }

    /** Makes a picture with the image provider and stores it as the reply's attachment. */
    private suspend fun replyWithImage(conversationId: String, replyId: String, parentUserId: String, prompt: String, base: MessageEntity,
                                      saveFinal: suspend (MessageEntity) -> Unit) {
        // Which maker: the one chosen, else the picture model on this device if installed.
        val chosen = imageProviderRef() ?: if (deviceImageAvailable()) app.kiln.media.MediaService.Device else null
        if (chosen == app.kiln.media.MediaService.Device) {
            val gen = deviceImageGenerator
            if (gen == null || !deviceImageAvailable()) {
                saveFinal(base.copy(error = "The picture model is not installed. Download SD-Turbo in Get models, or choose another picture maker."))
                return
            }
            _live.value = LiveReply(conversationId, replyId, "", ProcessingLocation.Local, "Creating image — preparing…")
            try {
                val file = gen(prompt) { status -> _live.value = LiveReply(conversationId, replyId, "", ProcessingLocation.Local, "Creating image — $status") }
                withContext(Dispatchers.IO) { file.copyTo(java.io.File(dirOf(replyId).apply { mkdirs() }, "0.png"), true) }
                saveFinal(base.copy(content = "Here is your image.", location = ProcessingLocation.Local.name, modelLabel = "Picture model on this device (SD-Turbo)", finishReason = "stop"))
            } catch (e: CancellationException) {
                saveFinal(base.copy(content = "", location = ProcessingLocation.Local.name, finishReason = "stopped"))
            } catch (e: Exception) {
                saveFinal(base.copy(location = ProcessingLocation.Local.name, error = e.message ?: e.javaClass.simpleName))
            } finally { _live.value = null }
            return
        }
        val ref = chosen
        val builtin = ref == app.kiln.media.MediaService.Pollinations
        val provider = if (builtin) null else ref?.let { providers.get(it.removePrefix("provider:")) }
        val gen = imageGenerator
        if (ref == null || gen == null || (!builtin && provider == null)) {
            saveFinal(base.copy(error = "No picture maker is set up. Download the picture model in Get models, or turn on the free online maker, or use Studio › Image to pick a LAN or cloud provider."))
            return
        }
        val loc = if (builtin) ProcessingLocation.Cloud else providers.location(provider!!)
        val label = if (builtin) "Free online image maker" else "${provider!!.name} · ${provider.model}"
        _live.value = LiveReply(conversationId, replyId, "", loc, "Creating image with $label (${loc.label})…")
        try {
            val file = gen(ref, prompt, "1024x1024")
            withContext(Dispatchers.IO) { file.copyTo(java.io.File(dirOf(replyId).apply { mkdirs() }, "0.${file.extension.ifBlank { "png" }}"), true) }
            saveFinal(base.copy(content = "Here is your image.", location = loc.name, modelLabel = label, finishReason = "stop"))
        } catch (e: CancellationException) {
            saveFinal(base.copy(content = "", location = loc.name, finishReason = "stopped"))
        } catch (e: Exception) {
            saveFinal(base.copy(location = loc.name, error = e.message ?: e.javaClass.simpleName))
        } finally { _live.value = null }
    }

    private suspend fun inferenceCount(m: List<PromptMessage>) = inference.engine.countPromptTokens(m)

    private fun availableRam(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        // A model already loaded is part of "used" memory; count it as available for a reload.
        return mi.availMem + (inference.engine.loaded?.sizeBytes ?: 0)
    }
}
