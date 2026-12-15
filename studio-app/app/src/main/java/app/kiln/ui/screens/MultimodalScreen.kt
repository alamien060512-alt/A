package app.kiln.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.kiln.KilnApp
import app.kiln.core.chat.ProcessingLocation
import app.kiln.inference.ModelTarget
import app.kiln.media.MediaCodecs
import app.kiln.media.MediaService
import app.kiln.media.StoredDoc
import app.kiln.core.model.MediaInput
import app.kiln.ui.components.MarkdownText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class MediaTab(val label: String) { Documents("Documents"), Image("Image"), Audio("Audio"), Video("Video") }

/** The answer area shared by every tab: streams text, shows errors, can stop and read aloud. */
private class Answer(private val app: KilnApp, private val scope: CoroutineScope) {
    var text by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var running by mutableStateOf(false)
    private var job: Job? = null

    fun run(block: suspend () -> Unit) {
        job?.cancel()
        text = ""; error = null; running = true
        job = scope.launch {
            try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { error = e.message ?: e.toString() }
            finally { running = false }
        }.also { j -> app.mediaJobs.add(j); j.invokeOnCompletion { app.mediaJobs.remove(j) } }
    }

    fun stream(flow: Flow<String>) = run { flow.collect { text += it } }

    fun stop() { job?.cancel(); app.engine.stop() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultimodalScreen(app: KilnApp) {
    var tab by rememberSaveable { mutableStateOf(MediaTab.Documents) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Multimodal", style = MaterialTheme.typography.titleMedium)
        }
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            MediaTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) }) }
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Box(Modifier.widthIn(max = 1000.dp).fillMaxWidth().align(Alignment.TopCenter)) {
                when (tab) {
                    MediaTab.Documents -> DocumentsTab(app)
                    MediaTab.Image -> ImageTab(app)
                    MediaTab.Audio -> AudioTab(app)
                    MediaTab.Video -> VideoTab(app)
                }
            }
        }
    }
}

@Composable
private fun rememberTargets(app: KilnApp): List<ModelTarget> {
    val all by app.models.all.collectAsState()
    var targets by remember { mutableStateOf<List<ModelTarget>>(emptyList()) }
    LaunchedEffect(all) { targets = runCatching { app.gateway.targets() }.getOrDefault(emptyList()) }
    return targets
}

/** What a local model can take, from its paired projector; providers are described by the user. */
private fun capability(app: KilnApp, t: ModelTarget): String {
    if (t.location != ProcessingLocation.Local) return t.location.label
    val m = app.models.find(t.ref) ?: return "Local"
    val p = app.models.projectorFor(m) ?: return "Local · text only"
    val c = p.catalog?.media?.joinToString(" + ") { it.name.lowercase() } ?: "image/audio via ${p.name}"
    return "Local · $c"
}

@Composable
private fun TargetPicker(app: KilnApp, label: String, targets: List<ModelTarget>, selected: ModelTarget?, onSelect: (ModelTarget) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton({ open = true }, enabled = targets.isNotEmpty()) {
                Text(selected?.label ?: "No model available", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                targets.forEach { t -> DropdownMenuItem(text = { Text("${t.label}  ·  ${capability(app, t)}") }, onClick = { open = false; onSelect(t) }) }
            }
        }
        selected?.let { LocationBadge(it.location, capability(app, it)) }
    }
}

/** Default: the first local model with a projector that has the needed input, else the first target. */
private fun preferred(app: KilnApp, targets: List<ModelTarget>, input: MediaInput?): ModelTarget? {
    if (input == null) return targets.firstOrNull { it.location == ProcessingLocation.Local } ?: targets.firstOrNull()
    return targets.firstOrNull { t ->
        t.location == ProcessingLocation.Local && app.models.find(t.ref)?.let { m -> app.models.projectorFor(m)?.catalog?.media?.contains(input) } == true
    } ?: targets.firstOrNull { it.location == ProcessingLocation.Local && app.models.find(it.ref)?.let(app.models::projectorFor) != null }
        ?: targets.firstOrNull { it.location != ProcessingLocation.Local } ?: targets.firstOrNull()
}

@Composable
private fun AnswerPanel(app: KilnApp, a: Answer) {
    val speaking by app.speech.speaking.collectAsState()
    val ready by app.speech.ready.collectAsState()
    if (a.text.isEmpty() && a.error == null && !a.running) return
    Panel("Answer", trailing = {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (a.running) TextButton({ a.stop() }) { Text("Stop") }
            if (!a.running && a.text.isNotBlank() && ready == true)
                TextButton({ if (speaking) app.speech.stop() else app.speech.speak(a.text) }) { Text(if (speaking) "Stop reading" else "Read aloud") }
        }
    }) {
        if (a.running && a.text.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(app.media.busy.collectAsState().value ?: "Working…", style = MaterialTheme.typography.bodySmall)
        }
        if (a.text.isNotEmpty()) MarkdownText(a.text, streaming = a.running)
        a.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun Question(value: String, onChange: (String) -> Unit, placeholder: String, enabled: Boolean, action: String, onGo: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value, onChange, Modifier.weight(1f), placeholder = { Text(placeholder) }, maxLines = 5)
        Button(onGo, enabled = enabled) { Text(action) }
    }
}

// ---------------------------------------------------------------- Documents

@Composable
private fun DocumentsTab(app: KilnApp) {
    val scope = rememberCoroutineScope()
    val docs by app.media.documents.collectAsState()
    val targets = rememberTargets(app)
    var target by remember { mutableStateOf<ModelTarget?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = docs.firstOrNull { it.id == selectedId } ?: docs.firstOrNull()
    var status by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf("") }
    val answer = remember { Answer(app, scope) }
    val effective = target ?: preferred(app, targets, if (selected?.scanned == true) MediaInput.Image else null)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        importing = true; status = null
        scope.launch {
            val msgs = uris.map { u -> runCatching { app.media.importDocument(u) }.fold({ selectedId = it.id; "Imported ${it.title}" + if (it.scanned) " (scanned: pages go to a vision model)" else "" }, { "${app.media.displayName(u)}: ${it.message}" }) }
            status = msgs.joinToString("\n"); importing = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Ask questions about PDF, Word, Excel, PowerPoint, OpenDocument, HTML, text and code files. Text is extracted on the device; " +
            "long documents are searched and only the most relevant passages are sent, with numbered citations.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button({ picker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.*", "application/vnd.oasis.opendocument.*", "text/*", "application/json", "application/xml", "*/*")) }, enabled = !importing) { Text("Import documents") }
            if (importing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (docs.isEmpty()) { EmptyNote("No documents yet."); return@Column }
        Panel("Library") {
            docs.forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { selectedId = d.id }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected?.id == d.id, { selectedId = d.id })
                    Column(Modifier.weight(1f)) {
                        Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${d.kind} · ${if (d.scanned) "scanned, ${d.pages} pages" else "${d.sections.size} parts · ${"%,d".format(d.chars)} characters"}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ scope.launch { app.media.delete(d) } }) { Icon(Icons.Outlined.Close, "Delete ${d.title}") }
                }
            }
        }
        if (selected != null) {
            TargetPicker(app, "Model", targets, effective) { target = it }
            Question(question, { question = it }, "Ask about ${selected.title}…", question.isNotBlank() && !answer.running, "Ask") {
                answer.stream(app.media.askDocument(effective?.ref, selected, question.trim()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Summarise" to "Summarise this document in a few paragraphs, then list its key points.",
                    "Key facts" to "List the key facts, figures and dates in this document.").forEach { (l, q) ->
                    AssistChip({ question = q; answer.stream(app.media.askDocument(effective?.ref, selected, q)) }, label = { Text(l) }, enabled = !answer.running)
                }
            }
            AnswerPanel(app, answer)
            if (!selected.scanned) Panel("Extracted text") {
                Text(selected.sections.joinToString("\n\n") { "— ${it.label} —\n${it.text}" }.take(4000) + if (selected.chars > 4000) "\n…" else "",
                    style = MaterialTheme.typography.bodySmall, maxLines = 40, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------- Image

@Composable
private fun ImageTab(app: KilnApp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val targets = rememberTargets(app)
    var target by remember { mutableStateOf<ModelTarget?>(null) }
    val effective = target ?: preferred(app, targets, MediaInput.Image)
    var images by remember { mutableStateOf<List<ByteArray>>(emptyList()) }
    var question by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val answer = remember { Answer(app, scope) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        scope.launch {
            error = null
            val r = withContext(Dispatchers.IO) { uris.map { u -> runCatching { MediaCodecs.imageToJpeg(ctx, u) } } }
            images = images + r.mapNotNull { it.getOrNull() }
            r.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { error = "Some images could not be read: ${it.message}" }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp -> if (bmp != null) images = images + MediaCodecs.jpeg(bmp) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("Understand an image") {
            Text("Needs a vision model: a local model with a paired projector (Model Manager), or a provider whose model accepts images.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TargetPicker(app, "Model", targets, effective) { target = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Choose images") }
                OutlinedButton({ runCatching { camera.launch(null) }.onFailure { error = "No camera app is available." } }) { Text("Take photo") }
                if (images.isNotEmpty()) TextButton({ images = emptyList() }) { Text("Clear") }
            }
            if (images.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(images) { b ->
                    val bmp = remember(b) { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
                    bmp?.let { Image(it, null, Modifier.height(120.dp).widthIn(max = 200.dp), contentScale = ContentScale.Fit) }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Question(question, { question = it }, "What do you want to know? (blank: describe it)", images.isNotEmpty() && !answer.running, "Ask") {
                answer.stream(app.media.askImages(effective?.ref, images, question.trim()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Describe" to "Describe this image in detail.", "Read text" to "Transcribe all text visible in this image exactly.",
                    "Explain code/diagram" to "Explain the code, chart or diagram in this image.").forEach { (l, q) ->
                    AssistChip({ question = q; answer.stream(app.media.askImages(effective?.ref, images, q)) }, label = { Text(l) }, enabled = images.isNotEmpty() && !answer.running)
                }
            }
        }
        AnswerPanel(app, answer)
        ImageGeneration(app, targets)
    }
}

@Composable
private fun ImageGeneration(app: KilnApp, targets: List<ModelTarget>) {
    val scope = rememberCoroutineScope()
    val providers = targets.filter { it.location != ProcessingLocation.Local }
    val saved by app.media.imageProvider.collectAsState()
    val effective = providers.firstOrNull { it.ref == saved } ?: providers.firstOrNull()
    var prompt by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf("1024x1024") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<File?>(null) }
    val ctx = LocalContext.current
    Panel("Generate an image") {
        Text("Image generation does not run on this device yet: there is no Android build of a diffusion runtime in Kiln. " +
            "It works with a LAN or cloud provider that offers an OpenAI-compatible /images/generations endpoint " +
            "(for example a LocalAI, ComfyUI bridge or stable-diffusion.cpp server on your PC). The processing mode still applies.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val device = app.models.images.collectAsState().value.isNotEmpty()
            FilterChip(saved == MediaService.Device, { app.media.imageProviderRef = MediaService.Device }, enabled = device,
                label = { Text(if (device) "On this device (SD-Turbo)" else "On this device (download in Get models)") })
            FilterChip(saved == MediaService.Pollinations, { app.media.imageProviderRef = MediaService.Pollinations }, label = { Text("Free online maker (Pollinations)") })
            if (saved != null) TextButton({ app.media.imageProviderRef = null }) { Text("Use drawing instead") }
        }
        Text("The free online maker sends your picture description to image.pollinations.ai. Settings › Network must allow Cloud.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (providers.isEmpty() && saved != MediaService.Pollinations && saved != MediaService.Device) { EmptyNote("Or add a LAN/cloud provider that offers /images/generations in Settings › Network."); return@Panel }
        if (saved == MediaService.Pollinations || saved == MediaService.Device) {
            Question(prompt, { prompt = it }, "Describe the image…", prompt.isNotBlank() && !busy, "Generate") {
                busy = true; error = null
                scope.launch { runCatching { app.media.generateImage(saved!!, prompt.trim(), size) }.fold({ result = it }, { error = it.message }); busy = false }
            }
        }
        if (providers.isEmpty()) return@Panel
        TargetPicker(app, "Image maker", providers, effective) { app.media.imageProviderRef = it.ref }
        Text(if (saved == effective?.ref && saved != null) "Chat's “Create picture” uses this provider." else "Pick it once and chat's “Create picture” will use it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("512x512", "1024x1024", "1024x1536", "1536x1024").forEach { s -> FilterChip(size == s, { size = s }, label = { Text(s) }) }
        }
        Question(prompt, { prompt = it }, "Describe the image…", prompt.isNotBlank() && !busy && effective != null, "Generate") {
            busy = true; error = null
            scope.launch {
                runCatching { app.media.generateImage(effective!!.ref, prompt.trim(), size) }.fold({ result = it }, { error = it.message })
                busy = false
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        result?.let { f ->
            val bmp = remember(f) { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }
            bmp?.let { Image(it, prompt, Modifier.heightIn(max = 480.dp).fillMaxWidth(), contentScale = ContentScale.Fit) }
            Text("Saved in Kiln's storage as ${f.name}.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton({
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share image"))
            }) { Text("Share") }
        }
    }
}

// ---------------------------------------------------------------- Audio

@Composable
private fun AudioTab(app: KilnApp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val targets = rememberTargets(app)
    var target by remember { mutableStateOf<ModelTarget?>(null) }
    val effective = target ?: preferred(app, targets, MediaInput.Audio)
    var wav by remember { mutableStateOf<ByteArray?>(null) }
    var source by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var question by rememberSaveable { mutableStateOf("") }
    var dictated by rememberSaveable { mutableStateOf("") }
    val rec by app.recorder.state.collectAsState()
    val answer = remember { Answer(app, scope) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? ->
        if (u == null) return@rememberLauncherForActivityResult
        error = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { MediaCodecs.audioToWav(ctx, u) } }
                .fold({ wav = it; source = app.media.displayName(u) }, { error = "Could not decode the audio: ${it.message}" })
        }
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) runCatching { app.recorder.start() }.onFailure { error = it.message } else error = "Microphone permission was denied."
    }
    val dictate = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { dictated = (dictated + " " + it).trim() }
    }
    val seconds = wav?.let { (it.size - 44) / (MediaCodecs.SampleRate * 2) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("Audio input") {
            Text("Transcribe, summarise or ask about speech. Local models need audio support (e.g. Qwen2.5-Omni with its projector); " +
                "a provider with an /audio/transcriptions endpoint (e.g. Whisper) can transcribe.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TargetPicker(app, "Model", targets, effective) { target = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!rec.recording) OutlinedButton({
                    error = null
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                        runCatching { app.recorder.start() }.onFailure { error = it.message }
                    else mic.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text("Record") }
                else Button({ scope.launch { app.recorder.stop()?.let { wav = it; source = "Recording" } } }) { Text("Stop (${rec.seconds}s)") }
                if (rec.recording) LinearProgressIndicator({ rec.level.coerceIn(0f, 1f) }, Modifier.width(120.dp))
                OutlinedButton({ pick.launch("audio/*") }, enabled = !rec.recording) { Text("Choose audio file") }
            }
            if (wav != null) Text("$source · ${seconds}s · 16 kHz mono", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ answer.run { answer.text = app.media.transcribe(effective?.ref, wav!!, null) } }, enabled = wav != null && !answer.running) { Text("Transcribe") }
                AssistChip({ answer.stream(app.media.askAudio(effective?.ref, wav!!, "Summarise what is said in this audio.")) }, label = { Text("Summarise") }, enabled = wav != null && !answer.running)
            }
            Question(question, { question = it }, "Ask about the audio…", wav != null && question.isNotBlank() && !answer.running, "Ask") {
                answer.stream(app.media.askAudio(effective?.ref, wav!!, question.trim()))
            }
        }
        AnswerPanel(app, answer)
        Panel("Dictation (Android speech recognition)") {
            Text("Uses the system speech recogniser, asked to prefer on-device recognition. Whether it really stays on the device depends on the " +
                "recogniser installed and your language pack, which Android does not report to apps.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    runCatching { dictate.launch(i) }.onFailure { error = "No speech recogniser is installed." }
                }) { Text("Dictate") }
                if (dictated.isNotBlank()) {
                    OutlinedButton({ app.speech.speak(dictated) }) { Text("Read aloud") }
                    TextButton({ dictated = "" }) { Text("Clear") }
                }
            }
            if (dictated.isNotBlank()) SelectionText(dictated)
            val ready by app.speech.ready.collectAsState()
            Text(when (ready) { null -> "Text-to-speech: starting…"; false -> "Text-to-speech: no engine installed."; else -> "Text-to-speech engine: ${app.speech.engineName}" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SelectionText(t: String) = androidx.compose.foundation.text.selection.SelectionContainer { Text(t) }

// ---------------------------------------------------------------- Video

@Composable
private fun VideoTab(app: KilnApp) {
    val scope = rememberCoroutineScope()
    val targets = rememberTargets(app)
    var target by remember { mutableStateOf<ModelTarget?>(null) }
    var audioTarget by remember { mutableStateOf<ModelTarget?>(null) }
    val effective = target ?: preferred(app, targets, MediaInput.Image)
    var video by remember { mutableStateOf<Uri?>(null) }
    var frames by rememberSaveable { mutableIntStateOf(6) }
    var withAudio by rememberSaveable { mutableStateOf(false) }
    var question by rememberSaveable { mutableStateOf("") }
    val answer = remember { Answer(app, scope) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) video = u }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("Understand a video") {
            Text("Kiln samples evenly spaced frames and sends them to a vision model; optionally the soundtrack is transcribed first and added. " +
                "More frames use more context and time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TargetPicker(app, "Vision model", targets, effective) { target = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) { Text("Choose video") }
                video?.let { Text(app.media.displayName(it), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
            }
            Text("Frames: $frames", style = MaterialTheme.typography.labelLarge)
            Slider(frames.toFloat(), { frames = it.toInt() }, valueRange = 1f..16f, steps = 14, modifier = Modifier.widthIn(max = 420.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(withAudio, { withAudio = it }); Text("Also transcribe the soundtrack")
            }
            if (withAudio) TargetPicker(app, "Transcribe with", targets, audioTarget ?: preferred(app, targets, MediaInput.Audio)) { audioTarget = it }
            Question(question, { question = it }, "What do you want to know? (blank: describe it)", video != null && !answer.running, "Ask") {
                val at = audioTarget ?: preferred(app, targets, MediaInput.Audio)
                answer.stream(app.media.askVideo(effective?.ref, video!!, question.trim(), frames, at?.ref, withAudio))
            }
        }
        AnswerPanel(app, answer)
    }
}
