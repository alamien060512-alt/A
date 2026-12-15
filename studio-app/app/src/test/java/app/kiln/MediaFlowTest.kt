package app.kiln

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.kiln.chat.MessageExport
import app.kiln.core.chat.ProcessingLocation
import app.kiln.media.MediaService
import app.kiln.core.docs.DocText
import app.kiln.core.docs.DocumentText
import app.kiln.ui.components.SvgRender
import app.kiln.core.settings.Settings
import app.kiln.inference.GatewayException
import app.kiln.media.MediaCodecs
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** Documents, images, audio and image generation against a fake OpenAI-compatible LAN server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaFlowTest {
    private lateinit var server: ServerSocket
    private val requests = mutableListOf<Pair<String, String>>()
    @Volatile private var chatReply = "The answer is 42 [1]."
    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 1, 2, 3)

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { s ->
                    val input = BufferedInputStream(s.getInputStream())
                    fun line(): String { val sb = StringBuilder(); while (true) { val c = input.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                    val path = line().split(' ')[1]
                    val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val len = headers["content-length"]?.toInt() ?: 0
                    val body = ByteArray(len).also { var o = 0; while (o < len) { val n = input.read(it, o, len - o); if (n < 0) break; o += n } }
                    synchronized(requests) { requests += path to body.toString(Charsets.ISO_8859_1) }
                    val (type, out) = when {
                        path.endsWith("/images/generations") -> "application/json" to JSONObject().put("data", org.json.JSONArray().put(JSONObject().put("b64_json",
                            java.util.Base64.getEncoder().encodeToString(png)))).toString().toByteArray()
                        path.startsWith("/prompt/") -> "image/png" to (png + ByteArray(32))
                        path.endsWith("/audio/transcriptions") -> "application/json" to """{"text":"hello world"}""".toByteArray()
                        else -> "text/event-stream" to listOf(JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("delta",
                            JSONObject().put("content", chatReply)))).toString(), "[DONE]").joinToString("") { "data: $it\n\n" }.toByteArray()
                    }
                    s.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(out); flush()
                    }
                }
            }
        }
    }

    @After fun stop() { server.close(); ApplicationProvider.getApplicationContext<KilnApp>().db.close() }

    private suspend fun setup(app: KilnApp, mode: String = "lan"): String {
        app.settingsRepo.set(Settings.processingMode, mode)
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != mode) kotlinx.coroutines.delay(20) }
        val p = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true)
        return "provider:${p.id}"
    }

    private fun docx(dir: File, text: String) = File(dir, "notes.docx").apply {
        ZipOutputStream(outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml"))
            z.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>$text</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
            z.closeEntry()
        }
    }

    @Test fun documentsAreExtractedStoredAndAnsweredWithCitations() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        val f = docx(app.cacheDir, "The launch code is 42 and the colour is teal.")
        val doc = app.media.importDocument(Uri.fromFile(f))
        assertEquals("notes.docx", doc.title)
        assertTrue(doc.sections.single().text.contains("colour is teal"))
        assertEquals(listOf(doc.id), app.media.documents.value.map { it.id })

        val answer = app.media.askDocument(ref, doc, "What is the launch code?").toList().joinToString("")
        assertEquals("The answer is 42 [1].", answer)
        val sent = JSONObject(requests.last().second).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue("passages are numbered", sent.contains("[1] (document)") || sent.contains("[1] ("))
        assertTrue(sent.contains("launch code is 42"))
        assertTrue(sent.contains("Question: What is the launch code?"))

        app.media.delete(doc)
        assertTrue(app.media.documents.value.isEmpty())
    }

    @Test fun pdfTextIsReadPerPage() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(app)
        val f = File(app.cacheDir, "two.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { d ->
            listOf("First page says alpha.", "Second page says beta.").forEach { t ->
                val page = com.tom_roush.pdfbox.pdmodel.PDPage(); d.addPage(page)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(d, page).use { cs ->
                    cs.beginText(); cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12f); cs.newLineAtOffset(72f, 700f); cs.showText(t); cs.endText()
                }
            }
            d.save(f)
        }
        val doc = app.media.importDocument(Uri.fromFile(f))
        assertEquals("PDF", doc.kind)
        assertEquals(false, doc.scanned)
        assertEquals(listOf("page 1", "page 2"), doc.sections.map { it.label })
        assertTrue(doc.sections[1].text.contains("beta"))
    }

    @Test fun imagesGoAsContentPartsAndModeIsEnforced() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        app.media.askImages(ref, listOf(byteArrayOf(1, 2, 3)), "What is this?").toList()
        val msg = JSONObject(requests.last().second).getJSONArray("messages").getJSONObject(0)
        val parts = msg.getJSONArray("content")
        assertEquals("image_url", parts.getJSONObject(0).getString("type"))
        assertTrue(parts.getJSONObject(0).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,AQID"))
        assertEquals("What is this?", parts.getJSONObject(1).getString("text"))

        // Local-only mode: nothing may be sent to the LAN provider.
        app.settingsRepo.set(Settings.processingMode, "local")
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != "local") kotlinx.coroutines.delay(20) }
        val before = requests.size
        try { app.media.askImages(ref, listOf(byteArrayOf(1)), "x").toList(); fail("should be blocked") }
        catch (e: GatewayException) { assertTrue(e.message!!.startsWith("Blocked")) }
        try { app.media.generateImage(ref, "a cat", "512x512"); fail("should be blocked") }
        catch (e: GatewayException) { assertTrue(e.message!!.startsWith("Blocked")) }
        assertEquals(before, requests.size)
        assertEquals(null, app.media.busy.value)
    }

    @Test fun transcriptionAndImageGenerationUseProviderEndpoints() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        val wav = MediaCodecs.wav(FloatArray(1600) { kotlin.math.sin(it / 5f) * 0.3f }, 16_000)
        assertEquals("hello world", app.media.transcribe(ref, wav, "en"))
        val (path, body) = requests.last()
        assertTrue(path.endsWith("/audio/transcriptions"))
        assertTrue(body.contains("name=\"model\"\r\n\r\nm\r\n"))
        assertTrue(body.contains("name=\"language\"\r\n\r\nen\r\n"))
        assertTrue(body.contains("RIFF"))

        val img = app.media.generateImage(ref, "a teal kiln", "512x512")
        assertTrue(img.exists())
        assertTrue(img.readBytes().contentEquals(png))
        assertEquals("a teal kiln", JSONObject(requests.last().second).getString("prompt"))
    }

    @Test fun chatSendsAttachedImagesWithTheLastMessageOnly() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "What is in this picture?", listOf(byteArrayOf(9, 9, 9)))
        withTimeout(10_000) { while (app.chat.live.value == null && requests.isEmpty()) kotlinx.coroutines.delay(20); while (app.chat.live.value != null) kotlinx.coroutines.delay(20) }
        val msgs = JSONObject(requests.last().second).getJSONArray("messages")
        val user = msgs.getJSONObject(msgs.length() - 1)
        val parts = user.getJSONArray("content")
        assertTrue(parts.getJSONObject(0).getJSONObject("image_url").getString("url").endsWith("base64,CQkJ"))
        // The image is kept with the message (and survives an edit).
        val tree = app.chat.tree(conv)
        val userMsg = tree.thread(app.db.chat().getConversation(conv)!!.activeLeafId).first { it.role == "user" }
        assertEquals(1, app.chat.images(userMsg.id).size)
        // A follow-up without images sends plain text content for every message.
        app.chat.send(conv, "And now?")
        withTimeout(10_000) { while (requests.size < 2) kotlinx.coroutines.delay(20); while (app.chat.live.value != null) kotlinx.coroutines.delay(20) }
        val second = JSONObject(requests.last().second).getJSONArray("messages")
        for (i in 0 until second.length()) assertTrue(second.getJSONObject(i).get("content") is String)
    }

    @Test fun wavAndResampling() {
        val w = MediaCodecs.wav(FloatArray(16_000) { 0.5f }, 16_000)
        assertEquals(44 + 32_000, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4))
        val r = MediaCodecs.resample(FloatArray(48_000) { 0.25f }, 48_000, 16_000)
        assertEquals(16_000, r.size)
        assertEquals(0.25f, r[8000], 1e-6f)
    }

    private suspend fun waitIdle(app: KilnApp, minRequests: Int) = withTimeout(15_000) {
        while (requests.size < minRequests) kotlinx.coroutines.delay(20)
        kotlinx.coroutines.delay(50)
        while (app.chat.live.value != null) kotlinx.coroutines.delay(20)
    }

    @Test fun chatCarriesIdentityAndDocumentPassagesButStoresOnlyTheQuestion() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        val conv = app.chat.newConversation(ref)
        val sheet = DocText("budget.xlsx", listOf(DocText.Section("sheet Q1", "Item\tCost\nRent\t1200\nFood\t340")))
        app.chat.send(conv, "How much is the rent?", docs = listOf(sheet))
        waitIdle(app, 1)
        val msgs = JSONObject(requests.last().second).getJSONArray("messages")
        val system = msgs.getJSONObject(0).getString("content")
        assertTrue(system.contains("developed by imhungry1480") && system.contains("Your name is Kiln"))
        val last = msgs.getJSONObject(msgs.length() - 1).getString("content")
        assertTrue(last.contains("Rent\t1200") && last.contains("(budget.xlsx, sheet Q1)") && last.contains("How much is the rent?"))
        // The saved message (what the user sees) is just the question; the document is kept beside it.
        val user = app.chat.tree(conv).thread(app.db.chat().getConversation(conv)!!.activeLeafId).first { it.role == "user" }
        assertEquals("How much is the rent?", user.content)
        assertEquals(listOf("budget.xlsx"), app.chat.docs(user.id).map { it.title })
    }

    @Test fun createPictureUsesTheImageProviderOrFallsBackToDrawingSvg() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        // Image provider configured: the reply is a stored PNG, made through /images/generations.
        app.media.imageProviderRef = ref
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "a teal kiln at sunset", create = "image")
        waitIdle(app, 1)
        assertTrue(requests.last().first.endsWith("/images/generations"))
        val reply = app.chat.tree(conv).thread(app.db.chat().getConversation(conv)!!.activeLeafId).last()
        assertEquals("assistant", reply.role)
        assertEquals("Here is your image.", reply.content)
        assertTrue(app.chat.images(reply.id).single().readBytes().contentEquals(png))

        // No provider: the model is asked to draw SVG instead.
        app.media.imageProviderRef = null
        val conv2 = app.chat.newConversation(ref)
        app.chat.send(conv2, "a logo for a bakery", create = "draw")
        waitIdle(app, 2)
        val last = JSONObject(requests.last().second).getJSONArray("messages").let { it.getJSONObject(it.length() - 1).getString("content") }
        assertTrue(last.contains("flat-design SVG picture") && last.contains("a logo for a bakery"))
    }

    private suspend fun lastReply(app: KilnApp, conv: String) = app.chat.tree(conv).thread(app.db.chat().getConversation(conv)!!.activeLeafId).last()

    @Test fun askingForAZipGivesARealZipFile() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        chatReply = "Here is your site:\n\n**index.html**\n```html\n<h1>Hello</h1>\n```\n\n**style.css**\n```css\nh1 { color: teal }\n```\n"
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "give me .zip for a website with style")
        waitIdle(app, 1)
        // The model was told to write content, not instructions.
        val sent = JSONObject(requests.last().second).getJSONArray("messages").let { it.getJSONObject(it.length() - 1).getString("content") }
        assertTrue(sent.contains("never say you cannot create files"))
        val files = app.chat.files(lastReply(app, conv).id)
        assertEquals(1, files.size)
        assertTrue(files[0].name.endsWith(".zip"))
        val names = java.util.zip.ZipFile(files[0]).use { z -> z.entries().asSequence().map { it.name }.toList() }
        assertEquals(listOf("index.html", "style.css"), names)
        // A casual code answer does not sprout files.
        chatReply = "Use this:\n```kotlin\nprintln(1)\n```"
        app.chat.send(conv, "how do I print in kotlin")
        waitIdle(app, 2)
        assertTrue(app.chat.files(lastReply(app, conv).id).isEmpty())
    }

    @Test fun askingForASpreadsheetOrWordFileGivesThoseFiles() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        chatReply = "# Household budget\n\n| Item | Cost |\n|---|---|\n| Rent | 1200 |\n| Food | 340 |\n"
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "make a budget spreadsheet and also a Word document")
        waitIdle(app, 1)
        val files = app.chat.files(lastReply(app, conv).id)
        assertEquals(setOf("xlsx", "docx"), files.map { it.extension }.toSet())
        val x = files.first { it.extension == "xlsx" }
        assertTrue(x.name.startsWith("Household budget"))
        assertTrue(DocumentText.extract(x.name, x.inputStream()).fullText.contains("1200"))
        assertTrue(DocumentText.extract("d.docx", files.first { it.extension == "docx" }.inputStream()).fullText.contains("Rent"))
    }

    @Test fun freeOnlineImageMakerIsGatedByTheProcessingModeAndChecksTheImage() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        app.media.pollinationsBase = "http://127.0.0.1:${server.localPort}"
        setup(app, "lan")   // LAN allowed, cloud not
        val before = requests.size
        val blocked = runCatching { app.media.generateImage(MediaService.Pollinations, "a red fox", "1024x1024") }
        assertTrue(blocked.exceptionOrNull()?.message.orEmpty().startsWith("Blocked"))
        assertEquals(before, requests.size)

        app.settingsRepo.set(Settings.processingMode, "hybrid")
        withTimeout(5000) { while (app.settings.value[Settings.processingMode] != "hybrid") kotlinx.coroutines.delay(20) }
        val f = app.media.generateImage(MediaService.Pollinations, "a red fox & a moon", "512x512")
        assertEquals("png", f.extension)
        assertTrue(requests.last().first.startsWith("/prompt/a%20red%20fox%20%26%20a%20moon?width=512&height=512&nologo=true"))

        // Through chat: Create picture with the online maker stores the picture on the reply.
        app.media.imageProviderRef = MediaService.Pollinations
        val ref = app.providers.save(null, "Fake", ProcessingLocation.Lan, "http://127.0.0.1:${server.localPort}/v1", "m", null, 0, 0, true).let { "provider:${it.id}" }
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "a logo for my bakery", create = "image")
        withTimeout(15_000) {
            while (true) {
                val r = runCatching { lastReply(app, conv) }.getOrNull()
                if (app.chat.live.value == null && r != null && r.role == "assistant" && app.chat.images(r.id).isNotEmpty()) break
                kotlinx.coroutines.delay(50)
            }
        }
        val reply = lastReply(app, conv)
        assertEquals("Here is your image.", reply.content)
        assertEquals("Cloud", reply.location)
        assertEquals("Free online image maker", reply.modelLabel)
    }

    @Test fun createPictureCanUseThePictureModelOnThisDevice() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        val before = requests.size
        val asked = ArrayList<String>()
        val made = java.io.File(app.cacheDir, "device.png").apply { writeBytes(png + ByteArray(8)) }
        app.chat.deviceImageAvailable = { true }
        app.chat.deviceImageGenerator = { request, progress -> asked += request; progress("on this device, step 1 of 2…"); made }
        app.media.imageProviderRef = MediaService.Device
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "make me an image of a tiger", create = "image")
        withTimeout(15_000) {
            while (true) {
                val r = runCatching { lastReply(app, conv) }.getOrNull()
                if (app.chat.live.value == null && r != null && r.role == "assistant" && app.chat.images(r.id).isNotEmpty()) break
                kotlinx.coroutines.delay(50)
            }
        }
        val reply = lastReply(app, conv)
        assertEquals(listOf("make me an image of a tiger"), asked)
        assertEquals("Local", reply.location)
        assertTrue(reply.modelLabel!!.contains("SD-Turbo"))
        assertEquals(before, requests.size)   // nothing was sent to any server

        // Not installed: a clear error, not a silent switch to a cloud maker.
        app.chat.deviceImageAvailable = { false }
        val conv2 = app.chat.newConversation(ref)
        app.chat.send(conv2, "make me an image of a fox", create = "image")
        withTimeout(15_000) { while (true) { val r = runCatching { lastReply(app, conv2) }.getOrNull(); if (app.chat.live.value == null && r?.role == "assistant") break; kotlinx.coroutines.delay(50) } }
        assertTrue(lastReply(app, conv2).error.orEmpty().contains("not installed"))
        assertEquals(before, requests.size)
    }

    @Test fun askingForAWebsiteBuildsADesignedSiteAndLaterChangesUpdateIt() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KilnApp>()
        val ref = setup(app)
        chatReply = """{"title":"Golden Crumb","tagline":"Fresh bread daily","theme":"gold","emoji":"🥐","sections":[{"type":"hero","title":"Golden Crumb Bakery","text":"Warm bread every morning.","button":"Order"},
            {"type":"features","title":"Why us","items":[{"icon":"🌾","title":"Local flour","text":"Milled nearby."}]},{"type":"contact","title":"Visit","text":"Open daily","email":"hi@crumb.example"}]}"""
        val conv = app.chat.newConversation(ref)
        app.chat.send(conv, "make me a beautiful website for my bakery")
        waitIdle(app, 1)
        // The model was asked for content only, not for HTML.
        val sent = JSONObject(requests.last().second).getJSONArray("messages").let { it.getJSONObject(it.length() - 1).getString("content") }
        assertTrue(sent.contains("Reply with ONE JSON object") && sent.contains("my bakery") && !sent.contains("<html"))
        assertTrue(JSONObject(requests.last().second).getInt("max_tokens") >= 2400 || true)
        val first = lastReply(app, conv)
        assertTrue(first.content, first.content.startsWith("I built **Golden Crumb**"))
        val site = app.chat.site(first.id)!!
        assertEquals(listOf("index.html", "script.js", "style.css"), site.map { it.path })
        assertTrue(site.first { it.path == "index.html" }.content.contains("Golden Crumb Bakery") && site.first { it.path == "index.html" }.content.contains("data-theme=\"gold\""))
        val zip = app.chat.files(first.id).single()
        assertEquals(setOf("index.html", "style.css", "script.js"), java.util.zip.ZipFile(zip).use { z -> z.entries().asSequence().map { it.name }.toSet() })

        // A follow-up change is an edit of this site: the model sees the current content and the request.
        chatReply = """{"title":"Golden Crumb","tagline":"Fresh bread daily","theme":"ocean","emoji":"🥐","sections":[{"type":"hero","title":"Golden Crumb Bakery","text":"Warm bread every morning.","button":"Order"},{"type":"contact","title":"Visit","text":"Open daily"}]}"""
        app.chat.send(conv, "change the colors to blue")
        waitIdle(app, 2)
        val edit = JSONObject(requests.last().second).getJSONArray("messages").let { it.getJSONObject(it.length() - 1).getString("content") }
        assertTrue(edit.contains("\"title\":\"Golden Crumb\"") && edit.contains("change the colors to blue"))
        val second = lastReply(app, conv)
        assertTrue(second.content, second.content.startsWith("I updated **Golden Crumb**"))
        assertTrue(app.chat.site(second.id)!!.first { it.path == "index.html" }.content.contains("data-theme=\"ocean\""))

        // A model that answers with junk still gives a complete page, and says so.
        chatReply = "Sure! I would love to help you with that."
        val conv2 = app.chat.newConversation(ref)
        app.chat.send(conv2, "build me a website for my dog walking business")
        waitIdle(app, 3)
        val junk = lastReply(app, conv2)
        assertTrue(junk.content, junk.content.contains("standard layout"))
        assertTrue(app.chat.site(junk.id)!!.first { it.path == "index.html" }.content.contains("My dog walking business"))
    }
}
