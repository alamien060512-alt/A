package app.kiln.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.PromptMessage
import app.kiln.core.chat.Role
import app.kiln.core.docs.DocKind
import app.kiln.core.docs.DocText
import app.kiln.core.docs.DocumentException
import app.kiln.core.docs.DocumentText
import app.kiln.core.docs.Retrieval
import app.kiln.inference.GatewayException
import app.kiln.inference.ModelGateway
import app.kiln.providers.OpenAiCompatibleClient
import app.kiln.providers.OpenAiCompatibleClient.Attachment
import app.kiln.providers.ProviderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A document imported into Kiln's private storage, with its extracted text. */
data class StoredDoc(
    val id: String,
    val title: String,
    val kind: String,
    val sections: List<DocText.Section>,
    /** For a PDF with (almost) no text layer: page images go to a vision model instead. */
    val scanned: Boolean,
    val pages: Int,
    val importedAt: Long,
) {
    val chars get() = sections.sumOf { it.text.length }
    val text get() = DocText(title, sections)
}

/** What a file attached in chat turns into. */
sealed interface Attached {
    /** Text the model reads (with retrieval when it is long). */
    data class Doc(val doc: DocText) : Attached
    /** Pictures (a photo file, or the pages of a PDF with no text layer) sent to a vision model. */
    data class Pages(val title: String, val jpegs: List<ByteArray>) : Attached
}

/**
 * Documents, images, audio and video. Every model call goes through [ModelGateway], so the
 * processing mode decides where anything is sent, exactly as in chat. Imported files are
 * copied into app storage; nothing is uploaded unless a LAN/cloud model is chosen.
 */
class MediaService(
    private val context: Context,
    private val gateway: ModelGateway,
    private val providers: ProviderRepository,
) {
    companion object {
        /** The built-in free online image maker (a cloud service: needs Settings › Network to allow Cloud). */
        const val Pollinations = "builtin:pollinations"
        /** The picture model on this device (SD-Turbo): private, works offline. */
        const val Device = "builtin:device"
    }

    private val docDir = File(context.filesDir, "documents").apply { mkdirs() }
    val outputDir = File(context.filesDir, "media").apply { mkdirs() }

    private val _documents = MutableStateFlow<List<StoredDoc>>(emptyList())
    val documents: StateFlow<List<StoredDoc>> = _documents.asStateFlow()

    private val prefs = context.getSharedPreferences("media", Context.MODE_PRIVATE)
    private val _imageProvider = MutableStateFlow(prefs.getString("imageProvider", null))
    /** The provider used when chat is in Create mode "Image" (a "provider:<id>" ref), or null. */
    val imageProvider: StateFlow<String?> = _imageProvider.asStateFlow()
    var imageProviderRef: String?
        get() = _imageProvider.value
        set(v) { prefs.edit().putString("imageProvider", v).apply(); _imageProvider.value = v }

    private val _busy = MutableStateFlow<String?>(null)
    /** Notification text while a media task runs (for the foreground service). */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        _documents.value = docDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { runCatching { read(it) }.getOrNull() }.sortedByDescending { it.importedAt }
    }

    fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    fun mime(uri: Uri): String = context.contentResolver.getType(uri) ?: "application/octet-stream"

    /** Extracts the text of [uri] (PDF, Office, OpenDocument, HTML, text and code) and stores it. */
    suspend fun importDocument(uri: Uri): StoredDoc = withContext(Dispatchers.IO) {
        val doc = extract(uri, keepScan = true)
        write(doc)
        refresh()
        doc
    }

    /** For chat: PDF, Word, Excel, PowerPoint, OpenDocument, HTML, text and code become [Attached.Doc]; image files and scanned PDFs become pictures. */
    suspend fun attach(uri: Uri): Attached = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val mime = mime(uri)
        if (mime.startsWith("image/")) return@withContext Attached.Pages(name, listOf(MediaCodecs.imageToJpeg(context, uri)))
        val d = extract(uri, keepScan = true)
        if (d.scanned) {
            // No text layer: send the first pages as pictures, and don't keep the copy extract() made.
            File(docDir, "${d.id}.pdf").delete()
            Attached.Pages(name, MediaCodecs.pdfPages(context, uri, 0 until 4))
        } else Attached.Doc(DocText(name, d.sections))
    }

    /** Extracts without storing (e.g. to paste a document's text into a chat message). */
    suspend fun extract(uri: Uri, keepScan: Boolean = false): StoredDoc = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val kind = DocKind.of(name) ?: when (mime(uri)) {
            "application/pdf" -> DocKind.Pdf
            "text/html" -> DocKind.Html
            else -> if (mime(uri).startsWith("text/")) DocKind.Text else throw DocumentException("Unsupported file type: $name")
        }
        val doc: StoredDoc = if (kind == DocKind.Pdf) {
            val sections = Pdf.text(context, uri)
            val pages = sections.size.coerceAtLeast(runCatching { MediaCodecs.pdfPageCount(context, uri) }.getOrDefault(0))
            // Scanned: most pages have no text layer (image-only pages).
            val withText = sections.count { it.text.trim().length >= 10 }
            val scanned = pages > 0 && withText * 2 < pages
            val id = UUID.randomUUID().toString()
            if (scanned && keepScan) {
                // Keep the source so its pages can be rendered for a vision model later.
                context.contentResolver.openInputStream(uri)?.use { i -> File(docDir, "$id.pdf").outputStream().use { i.copyTo(it) } }
            }
            StoredDoc(id, name, "PDF", sections.filter { it.text.isNotBlank() }, scanned, pages, System.currentTimeMillis())
        } else {
            val t = context.contentResolver.openInputStream(uri)?.use { DocumentText.extract(if (DocKind.of(name) == null) "$name.${kind.extensions.first()}" else name, it) }
                ?: throw DocumentException("Cannot open $name.")
            StoredDoc(UUID.randomUUID().toString(), name, kind.name.uppercase(), t.sections.filter { it.text.isNotBlank() }, false, t.sections.size, System.currentTimeMillis())
        }
        if (doc.chars == 0 && (!doc.scanned || !keepScan)) throw DocumentException(
            if (doc.scanned) "$name is a scanned PDF with no text. Import it in Multimodal › Documents to read it with a vision model." else "$name has no text Kiln can read.")
        doc
    }

    suspend fun delete(doc: StoredDoc) = withContext(Dispatchers.IO) {
        File(docDir, "${doc.id}.json").delete(); File(docDir, "${doc.id}.pdf").delete(); refresh()
    }

    /**
     * Answers [question] from [doc]. Short documents go whole; long ones are split into
     * passages, ranked (BM25) and the best ones sent with numbered citations. Scanned PDFs
     * send up to [maxPages] page images to a vision model.
     */
    fun askDocument(ref: String?, doc: StoredDoc, question: String, budgetChars: Int = 6000, maxPages: Int = 4): Flow<String> = flow {
        if (doc.scanned) {
            val pdf = File(docDir, "${doc.id}.pdf")
            if (!pdf.exists()) throw GatewayException("The scanned pages of ${doc.title} are missing; import it again.")
            val images = withContext(Dispatchers.IO) { MediaCodecs.pdfPages(context, Uri.fromFile(pdf), 0 until maxPages) }
            val note = if (doc.pages > maxPages) " (only the first $maxPages of ${doc.pages} pages are shown)" else ""
            val prompt = "These are the pages of the scanned document \"${doc.title}\"$note. Answer from them only and say which page. Question: $question"
            gateway.complete(ref, listOf(PromptMessage(Role.User, prompt)), media = images.map { Attachment("image/jpeg", it) }).collect { emit(it) }
            return@flow
        }
        val whole = doc.chars <= budgetChars
        val chunks = Retrieval.chunks(doc.text)
        val passages = if (whole) chunks else {
            var used = 0
            Retrieval.rank(chunks, question, k = 12).takeWhile { used += it.text.length; used <= budgetChars }.ifEmpty { chunks.take(1) }
        }
        gateway.complete(ref, listOf(PromptMessage(Role.User, Retrieval.prompt(doc.title, question, passages, whole)))).collect { emit(it) }
    }.tracked("Reading a document…")

    /** Asks about one or more images (JPEG bytes). */
    fun askImages(ref: String?, images: List<ByteArray>, question: String): Flow<String> =
        gateway.complete(ref, listOf(PromptMessage(Role.User, question.ifBlank { "Describe this image in detail." })),
            media = images.map { Attachment("image/jpeg", it) }).tracked("Looking at an image…")

    /** Asks about audio (16 kHz WAV), e.g. to transcribe or summarise it, with an audio-capable model. */
    fun askAudio(ref: String?, wav: ByteArray, question: String): Flow<String> =
        gateway.complete(ref, listOf(PromptMessage(Role.User, question)), media = listOf(Attachment("audio/wav", wav))).tracked("Listening to audio…")

    /**
     * Transcribes speech. A provider uses its /audio/transcriptions endpoint (e.g. Whisper);
     * a local model must accept audio and is prompted to transcribe.
     */
    suspend fun transcribe(ref: String?, wav: ByteArray, language: String?): String {
        val target = gateway.resolve(ref)
        if (target.location == ProcessingLocation.Local) {
            val sb = StringBuilder()
            askAudio(ref, wav, "Transcribe this audio verbatim${language?.let { " (language: $it)" } ?: ""}. Output only the transcript.").collect { sb.append(it) }
            return sb.toString().trim()
        }
        return tracked("Transcribing audio…") {
            val (p, key) = gateway.remote(target.ref)
            val text = providers.client.transcribe(p.baseUrl, key, p.model, "audio.wav", "audio/wav", wav, language)
            providers.record(p.id, 0, app.kiln.core.chat.ProviderRules.estimateTokens(text), true)
            text
        }
    }

    /** Overridable so tests can point it at a local server. */
    @Volatile var pollinationsBase = "https://image.pollinations.ai"

    /**
     * Makes a picture and saves it. [ref] is a provider ("provider:<id>", its /images/generations
     * endpoint) or [Pollinations], a free online maker. Both are Cloud/LAN: the processing mode decides.
     */
    /** Set by KilnApp: makes a picture with the on-device model. */
    var deviceGenerator: (suspend (prompt: String) -> File)? = null

    suspend fun generateImage(ref: String, prompt: String, size: String): File = tracked("Generating an image…") {
        if (ref == Device) return@tracked (deviceGenerator ?: throw GatewayException("The on-device picture model is not available.")).invoke(prompt)
        if (ref == Pollinations) {
            gateway.requireAllowed(ProcessingLocation.Cloud, "The free online image maker (image.pollinations.ai)")
            val (w, h) = size.split('x').let { (it.getOrNull(0)?.toIntOrNull() ?: 1024) to (it.getOrNull(1)?.toIntOrNull() ?: 1024) }
            val url = "$pollinationsBase/prompt/" + java.net.URLEncoder.encode(prompt.take(800), "UTF-8").replace("+", "%20") +
                "?width=$w&height=$h&nologo=true&model=flux&seed=${(0..999_999).random()}"
            val (bytes, ext) = withContext(Dispatchers.IO) { fetchImage(url) }
            return@tracked withContext(Dispatchers.IO) { File(outputDir, "image-${System.currentTimeMillis()}.$ext").apply { writeBytes(bytes) } }
        }
        val (p, key) = gateway.remote(ref)
        val bytes = providers.client.generateImage(p.baseUrl, key, p.model, prompt, size)
        providers.record(p.id, app.kiln.core.chat.ProviderRules.estimateTokens(prompt), 0, true)
        withContext(Dispatchers.IO) { File(outputDir, "image-${System.currentTimeMillis()}.png").apply { writeBytes(bytes) } }
    }

    /** GET [url] (https, or http to a local server in tests); the body must really be an image. */
    private fun fetchImage(url: String): Pair<ByteArray, String> {
        var u = java.net.URL(url)
        repeat(4) {
            val c = u.openConnection() as java.net.HttpURLConnection
            try {
                c.instanceFollowRedirects = false; c.connectTimeout = 20_000; c.readTimeout = 150_000
                c.setRequestProperty("Accept", "image/*")
                val code = c.responseCode
                if (code in 301..303 || code == 307 || code == 308) {
                    val next = java.net.URL(u, c.getHeaderField("Location") ?: throw java.io.IOException("Redirect without a location."))
                    if (next.protocol != "https" && !(next.protocol == "http" && next.host in setOf("127.0.0.1", "localhost"))) throw java.io.IOException("Refused a redirect to ${next.protocol}.")
                    u = next; return@repeat
                }
                if (code !in 200..299) throw java.io.IOException("The image maker answered HTTP $code. Try again in a moment.")
                val bytes = c.inputStream.use { it.readNBytes(20_000_001) }
                if (bytes.size > 20_000_000) throw java.io.IOException("The image was too large.")
                val ext = when {
                    bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "png"
                    bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
                    bytes.size > 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "webp"
                    else -> throw java.io.IOException("The image maker did not return a picture.")
                }
                return bytes to ext
            } finally { c.disconnect() }
        }
        throw java.io.IOException("Too many redirects.")
    }

    /**
     * Video: [frames] evenly spaced frames go to a vision model; with [withAudio] the soundtrack
     * is transcribed first (by [audioRef], or skipped if null) and added to the prompt.
     */
    fun askVideo(ref: String?, uri: Uri, question: String, frames: Int, audioRef: String?, withAudio: Boolean): Flow<String> = flow {
        val (dur, list) = withContext(Dispatchers.IO) { MediaCodecs.videoFrames(context, uri, frames) }
        if (list.isEmpty()) throw GatewayException("No frames could be read from this video.")
        val transcript = if (withAudio && audioRef != null) {
            val wav = withContext(Dispatchers.IO) { runCatching { MediaCodecs.audioToWav(context, uri) }.getOrNull() }
            wav?.let { transcribe(audioRef, it, null) }
        } else null
        val times = list.joinToString(", ") { "%d:%02d".format(it.atMs / 60000, it.atMs / 1000 % 60) }
        val prompt = buildString {
            append("These are ${list.size} frames from a video of %d:%02d, taken at $times, in order.".format(dur / 60000, dur / 1000 % 60))
            if (transcript != null) append("\n\nTranscript of its audio:\n").append(transcript)
            append("\n\n").append(question.ifBlank { "Describe what happens in this video." })
        }
        gateway.complete(ref, listOf(PromptMessage(Role.User, prompt)), media = list.map { Attachment("image/jpeg", it.jpeg) }).collect { emit(it) }
    }.tracked("Watching a video…")

    private fun <T> Flow<T>.tracked(label: String): Flow<T> = onStart { _busy.value = label }.onCompletion { _busy.value = null }

    private suspend fun <T> tracked(label: String, block: suspend () -> T): T {
        _busy.value = label
        try { return block() } finally { _busy.value = null }
    }

    private fun write(d: StoredDoc) {
        val o = JSONObject().put("id", d.id).put("title", d.title).put("kind", d.kind).put("scanned", d.scanned).put("pages", d.pages)
            .put("importedAt", d.importedAt)
            .put("sections", JSONArray().apply { d.sections.forEach { put(JSONObject().put("label", it.label).put("text", it.text)) } })
        val f = File(docDir, "${d.id}.json")
        val tmp = File(docDir, "${d.id}.json.tmp")
        tmp.writeText(o.toString()); tmp.renameTo(f)
    }

    private fun read(f: File): StoredDoc {
        val o = JSONObject(f.readText())
        val a = o.getJSONArray("sections")
        return StoredDoc(o.getString("id"), o.getString("title"), o.getString("kind"),
            (0 until a.length()).map { a.getJSONObject(it).let { s -> DocText.Section(s.getString("label"), s.getString("text")) } },
            o.optBoolean("scanned"), o.optInt("pages"), o.optLong("importedAt"))
    }
}

/** PDF text via PDFBox, one section per page. */
internal object Pdf {
    @Volatile private var ready = false

    fun text(context: Context, uri: Uri): List<DocText.Section> {
        if (!ready) { com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext); ready = true }
        val input = context.contentResolver.openInputStream(uri) ?: throw DocumentException("Cannot open the PDF.")
        return input.use { s ->
            val doc = try { com.tom_roush.pdfbox.pdmodel.PDDocument.load(s) }
                catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { throw DocumentException("This PDF is password-protected.") }
            doc.use { d ->
                val stripper = com.tom_roush.pdfbox.text.PDFTextStripper()
                (1..d.numberOfPages).map { i ->
                    stripper.startPage = i; stripper.endPage = i
                    DocText.Section("page $i", stripper.getText(d).trim())
                }
            }
        }
    }
}
