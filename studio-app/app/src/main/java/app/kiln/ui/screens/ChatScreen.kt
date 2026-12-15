package app.kiln.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.Color
import app.kiln.core.AppBrand
import app.kiln.core.model.ModelCatalog
import app.kiln.core.text.ImageIntent
import app.kiln.core.docs.DocText
import app.kiln.chat.MessageExport
import app.kiln.media.Attached
import app.kiln.media.MediaService
import app.kiln.ui.components.ShimmerPicture
import app.kiln.ui.components.SvgRender
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.chat.ChatExport
import app.kiln.core.text.CodeFile
import app.kiln.core.text.CodeFiles
import app.kiln.media.MediaCodecs
import app.kiln.core.chat.MessageTree
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.settings.Settings
import app.kiln.data.ConversationEntity
import app.kiln.data.MessageEntity
import app.kiln.ui.components.MarkdownText
import app.kiln.ui.theme.LocalSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** One conversation, full width. The chat list lives in the shell's sidebar. */
@Composable
fun ChatScreen(app: KilnApp, chatId: String, onOpenModels: () -> Unit, showTitle: Boolean) = Conversation(app, chatId, onOpenModels, showTitle)

@Composable
fun ConversationList(app: KilnApp, selected: String?, modifier: Modifier, onSelect: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val list by remember(query) { if (query.isBlank()) app.db.chat().conversations() else app.db.chat().search(query.trim()) }.collectAsState(emptyList())
    val installed by app.models.installed.collectAsState()
    var importError by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { s -> s.readBytes().also { require(it.size < 50_000_000) { "File too large." } } }
                } ?: error("Could not open file.")
                val (c, m) = ChatExport.fromJson(String(text))
                app.db.chat().importConversation(c, m)
                onSelect(c.id)
            }.onFailure { importError = it.message }
        }
    }
    importError?.let { AlertDialog(onDismissRequest = { importError = null }, confirmButton = { TextButton({ importError = null }) { Text("OK") } }, title = { Text("Import failed") }, text = { Text(it) }) }

    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your chats", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            IconButton(onClick = { importer.launch(arrayOf("application/json")) }) { Icon(Icons.Outlined.FileUpload, "Import chat") }
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text("Search chats") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        if (list.isEmpty()) EmptyNote(if (query.isBlank()) "No chats yet." else "No chats match.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val grouped = list.groupBy { it.folder }
            grouped.toSortedMap().forEach { (folder, items) ->
                if (folder.isNotEmpty()) {
                    item(key = "f:$folder") { SectionLabel(folder) }
                    items(items, key = { it.id }) { c -> ConversationRow(app, c, c.id == selected, onSelect) }
                } else {
                    // Newest first, in the groups people expect: pinned, today, yesterday, last week, earlier.
                    val now = System.currentTimeMillis()
                    items.groupBy { if (it.pinned) "Pinned" else dayBucket(it.updatedAt, now) }.forEach { (label, rows) ->
                        item(key = "d:$label") { SectionLabel(label) }
                        items(rows, key = { it.id }) { c -> ConversationRow(app, c, c.id == selected, onSelect) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 12.dp, start = 8.dp, bottom = 2.dp))

/** "Today", "Yesterday", "Previous 7 days" or "Earlier", by calendar day. */
private fun dayBucket(at: Long, now: Long): String {
    fun day(t: Long) = java.util.Calendar.getInstance().apply { timeInMillis = t; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
    val days = ((day(now) - day(at)) / 86_400_000L).toInt()
    return when { days <= 0 -> "Today"; days == 1 -> "Yesterday"; days < 8 -> "Previous 7 days"; else -> "Earlier" }
}

@Composable
private fun ConversationRow(app: KilnApp, c: ConversationEntity, selected: Boolean, onSelect: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<String?>(null) }
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    Surface(color = bg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().clickable { onSelect(c.id) }) {
        Row(Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (c.pinned) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                c.tags.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Chat options") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (c.pinned) "Unpin" else "Pin") }, { menu = false; scope.launch { app.db.chat().upsert(c.copy(pinned = !c.pinned)) } })
                    DropdownMenuItem({ Text("Rename") }, { menu = false; edit = "title" })
                    DropdownMenuItem({ Text("Move to folder") }, { menu = false; edit = "folder" })
                    DropdownMenuItem({ Text("Edit tags") }, { menu = false; edit = "tags" })
                    DropdownMenuItem({ Text("Delete") }, { menu = false; edit = "delete" })
                }
            }
        }
    }
    when (edit) {
        "delete" -> AlertDialog(onDismissRequest = { edit = null }, title = { Text("Delete chat?") }, text = { Text("\"${c.title}\" and all its branches will be deleted.") },
            confirmButton = { TextButton({ edit = null; scope.launch { app.db.chat().deleteConversation(c.id) } }) { Text("Delete") } },
            dismissButton = { TextButton({ edit = null }) { Text("Cancel") } })
        null -> Unit
        else -> {
            val field = edit!!
            var value by remember(field) { mutableStateOf(when (field) { "title" -> c.title; "folder" -> c.folder; else -> c.tags }) }
            AlertDialog(onDismissRequest = { edit = null },
                title = { Text(when (field) { "title" -> "Rename chat"; "folder" -> "Folder (blank for none)"; else -> "Tags, comma-separated" }) },
                text = { OutlinedTextField(value, { value = it.take(200) }, singleLine = true) },
                confirmButton = { TextButton({
                    edit = null
                    scope.launch {
                        app.db.chat().upsert(when (field) {
                            "title" -> c.copy(title = value.ifBlank { c.title })
                            "folder" -> c.copy(folder = value.trim())
                            else -> c.copy(tags = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", "))
                        })
                    }
                }) { Text("Save") } },
                dismissButton = { TextButton({ edit = null }) { Text("Cancel") } })
        }
    }
}

private data class Target(val ref: String, val label: String, val location: ProcessingLocation, val allowed: Boolean)

@Composable
private fun Conversation(app: KilnApp, id: String, onOpenModels: () -> Unit, showTitle: Boolean) {
    val s = LocalSpacing.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val conv by remember(id) { app.db.chat().conversation(id) }.collectAsState(null)
    val messages by remember(id) { app.db.chat().messages(id) }.collectAsState(emptyList())
    val live by app.chat.live.collectAsState()
    val settings by app.settings.collectAsState()
    val installed by app.models.installed.collectAsState()
    val providers by remember { app.providers.providers }.collectAsState(emptyList())
    val c = conv ?: return

    val tree = remember(messages) { MessageTree(messages, { it.id }, { it.parentId }, { it.createdAt }) }
    val thread = remember(tree, c.activeLeafId) { tree.thread(c.activeLeafId) }
    val busy = live != null
    val mode = ProcessingMode.of(settings[Settings.processingMode])

    val targets = installed.map { Target(it.ref, it.name, ProcessingLocation.Local, true) } +
        providers.filter { it.enabled }.map {
            val loc = app.providers.location(it)
            Target("provider:${it.id}", "${it.name} · ${it.model}", loc, mode.allows(loc))
        }
    val current = targets.firstOrNull { it.ref == c.modelRef } ?: if (c.modelRef == null) targets.firstOrNull { it.allowed } else null

    var input by rememberSaveable(id) { mutableStateOf("") }
    var editing by remember { mutableStateOf<MessageEntity?>(null) }
    var saveFiles by remember(id) { mutableStateOf<List<CodeFile>?>(null) }
    var preview by remember(id) { mutableStateOf<String?>(null) }
    var attachNoteGlobal by remember(id) { mutableStateOf<String?>(null) }
    var showSystem by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Follow new text only while the user is already at the bottom; never fight their scrolling.
    val atBottom by remember { androidx.compose.runtime.derivedStateOf {
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()
        last == null || (last.index >= info.totalItemsCount - 1 && last.offset + last.size <= info.viewportEndOffset + 400)
    } }
    LaunchedEffect(thread.size) { if (thread.isNotEmpty()) listState.scrollToItem(listState.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1) }
    // A new reply just started (the user pressed send): always go to it, even after a long message.
    LaunchedEffect(live?.messageId) {
        if (live != null) { androidx.compose.runtime.withFrameNanos { }; val n = listState.layoutInfo.totalItemsCount; if (n > 0) listState.scrollToItem(n - 1, Int.MAX_VALUE / 2) }
    }
    LaunchedEffect(live?.text?.length) {
        if (live != null && atBottom) { val n = listState.layoutInfo.totalItemsCount; if (n > 0) listState.scrollToItem(n - 1, Int.MAX_VALUE / 2) }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val all = app.db.chat().getMessages(id)
            val text = if (uri.toString().endsWith(".json") || context.contentResolver.getType(uri)?.contains("json") == true) ChatExport.toJson(c, all) else ChatExport.toMarkdown(c, all)
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
        }
    }

    var exporting by remember(id) { mutableStateOf<MessageEntity?>(null) }
    var pending by remember(id) { mutableStateOf<List<ByteArray>>(emptyList()) }
    var pendingDocs by remember(id) { mutableStateOf<List<DocText>>(emptyList()) }
    var pendingVideo by remember(id) { mutableStateOf<Pair<String, List<ByteArray>>?>(null) }
    var createMode by remember(id) { mutableStateOf(false) }
    var keepDrawing by remember(id) { mutableStateOf(false) }
    var attachNote by remember(id) { mutableStateOf<String?>(null) }
    var attaching by remember(id) { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val imageMaker by app.media.imageProvider.collectAsState()
    val deviceImage = app.models.images.collectAsState().value.isNotEmpty()
    val allPending = pending.size + (pendingVideo?.second?.size ?: 0)

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            attaching = true
            val r = withContext(Dispatchers.IO) { uris.map { u -> runCatching { MediaCodecs.imageToJpeg(ctx, u) } } }
            pending = (pending + r.mapNotNull { it.getOrNull() }).take(8)
            attachNote = if (r.any { it.isFailure }) "Some photos could not be read." else visionNote(app, current)
            attaching = false
        }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) { pending = (pending + MediaCodecs.jpeg(bmp)).take(8); attachNote = visionNote(app, current) }
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            attaching = true; attachNote = null
            val notes = ArrayList<String>()
            uris.forEach { u ->
                runCatching { app.media.attach(u) }.fold({ a ->
                    when (a) {
                        is Attached.Doc -> pendingDocs = pendingDocs + a.doc
                        is Attached.Pages -> { pending = (pending + a.jpegs).take(8); notes += visionNote(app, current) ?: "${a.title} has no text layer, so its pages are sent as pictures." }
                    }
                }, { notes += "${app.media.displayName(u)}: ${it.message}" })
            }
            attachNote = notes.joinToString("\n").ifBlank { null }
            attaching = false
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            attaching = true; attachNote = null
            runCatching { withContext(Dispatchers.IO) { MediaCodecs.videoFrames(ctx, uri, 6, 640) } }.fold({ (dur, frames) ->
                if (frames.isEmpty()) attachNote = "No frames could be read from that video."
                else {
                    pendingVideo = "%d:%02d".format(dur / 60000, dur / 1000 % 60).let { len ->
                        "[The user attached the video \"${app.media.displayName(uri)}\" ($len). The ${frames.size} images are frames taken evenly across it, in order.]" to frames.map { it.jpeg }
                    }
                    attachNote = visionNote(app, current) ?: "Kiln looks at ${frames.size} frames from the video (it does not hear the sound)."
                }
            }, { attachNote = "Could not read that video: ${it.message}" })
            attaching = false
        }
    }
    val dictate = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input = (input + " " + it).trim() }
    }
    var offerMaker by remember(id) { mutableStateOf(false) }
    /** [forceKind] is "image" or "draw" when the user already chose in the dialog. */
    fun send(forceKind: String? = null) {
        val text = input.ifBlank { when { pendingDocs.isNotEmpty() -> "Summarize this."; allPending > 0 -> "Describe this."; else -> "" } }
        if (text.isBlank() && allPending == 0) return
        // A picture request is recognised even without the Create picture button, like ChatGPT does.
        val picture = forceKind != null || createMode || (allPending == 0 && pendingDocs.isEmpty() && ImageIntent.detect(text))
        var kind = forceKind
        if (picture && kind == null) {
            val explicit = imageMaker
            when {
                explicit == MediaService.Device && deviceImage -> kind = "image"
                explicit != null && explicit != MediaService.Device -> kind = "image"
                deviceImage -> { app.media.imageProviderRef = MediaService.Device; kind = "image" }
                mode.allows(ProcessingLocation.Cloud) -> { app.media.imageProviderRef = MediaService.Pollinations; kind = "image" }
                keepDrawing -> kind = "draw"
                else -> { offerMaker = true; return }   // keep the text; ask first
            }
        }
        val imgs = pending + (pendingVideo?.second ?: emptyList())
        val docs = pendingDocs; val video = pendingVideo?.first
        input = ""; pending = emptyList(); pendingDocs = emptyList(); pendingVideo = null; attachNote = null; createMode = false
        scope.launch {
            if (c.modelRef == null && targets.isNotEmpty()) app.db.chat().upsert(c.copy(modelRef = targets.first().ref))
            app.chat.send(id, text, imgs, docs, video, kind)
        }
    }

    if (offerMaker) AlertDialog(onDismissRequest = { offerMaker = false }, title = { Text("Make real pictures") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("The chat model can only draw simple shapes. For real pictures, pick a picture maker:")
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("On this tablet (recommended)", style = MaterialTheme.typography.titleSmall)
                    Text("Downloads SD-Turbo once (2 GB). Private, works offline, about a minute per picture.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.material3.Button({
                        offerMaker = false
                        runCatching { app.models.startDownload(ModelCatalog.byId("sd-turbo")!!) }
                            .onSuccess { app.media.imageProviderRef = MediaService.Device; attachNote = "Downloading the picture model (2 GB). Keep using Kiln; when it finishes, press send again. Progress: Get models." }
                            .onFailure { attachNote = it.message }
                    }) { Text("Download the picture model") }
                }
            }
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Free online maker", style = MaterialTheme.typography.titleSmall)
                    Text("Fast. Only your picture description is sent, to image.pollinations.ai. Turns on Cloud in Settings › Network.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    androidx.compose.material3.OutlinedButton({
                        offerMaker = false
                        scope.launch {
                            app.settingsRepo.set(Settings.processingMode, "hybrid")
                            app.media.imageProviderRef = MediaService.Pollinations
                            withContext(Dispatchers.Default) { app.settings.first { it[Settings.processingMode] == "hybrid" } }
                            send("image")
                        }
                    }) { Text("Allow and use it") }
                }
            }
        }
    }, confirmButton = {}, dismissButton = { TextButton({ offerMaker = false; keepDrawing = true; send("draw") }) { Text("Just draw a simple picture") } })

    Column(Modifier.fillMaxSize().imePadding()) {
        // Header: title (wide screens), model picker with its processing location, actions.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showTitle) Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            else Spacer(Modifier.weight(1f))
            var pick by remember { mutableStateOf(false) }
            Box {
                FilledTonalButton(onClick = { pick = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                    Text(current?.let { it.label.substringBefore(" · ") } ?: "Choose a model", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
                DropdownMenu(pick, { pick = false }) {
                    if (targets.isEmpty()) DropdownMenuItem({ Text("No models yet: get one") }, { pick = false; onOpenModels() })
                    targets.forEach { t ->
                        DropdownMenuItem(
                            text = { Text("${t.label}  ·  ${t.location.label}" + if (!t.allowed) "  (blocked by Settings › Network)" else "") },
                            enabled = t.allowed,
                            onClick = { pick = false; scope.launch { app.db.chat().upsert(c.copy(modelRef = t.ref)) } },
                        )
                    }
                }
            }
            var more by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem({ Text("Save all code as files / .zip") }, {
                        more = false
                        saveFiles = CodeFiles.merge(thread.filter { it.role == "assistant" }.map { it.content }).ifEmpty { null }
                        if (saveFiles == null) attachNoteGlobal = "No code in this chat yet."
                    })
                    DropdownMenuItem({ Text("Export chat as Markdown") }, { more = false; exportLauncher.launch("${c.title.take(40)}.md") })
                    DropdownMenuItem({ Text("Export chat as JSON (all branches)") }, { more = false; exportLauncher.launch("${c.title.take(40)}.json") })
                    DropdownMenuItem({ Text("Instructions for this chat…") }, { more = false; showSystem = true })
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                if (thread.isEmpty() && live == null) Welcome(current != null) { sug ->
                    when (sug) {
                        Suggestion.Picture -> createMode = true
                        Suggestion.Document -> pickFiles.launch(arrayOf("*/*"))
                        Suggestion.Photo -> pickImages.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        Suggestion.Video -> pickVideo.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        Suggestion.Spreadsheet -> input = "Create a monthly household budget as a spreadsheet, with columns for category, planned and actual."
                        Suggestion.Website -> input = "Make a simple website for a small bakery with a menu and a contact section."
                    }
                } else LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = s.md, vertical = s.lg),
                    verticalArrangement = Arrangement.spacedBy(s.lg)) {
                    items(thread, key = { it.id }) { m ->
                        val liveText = live?.takeIf { it.messageId == m.id }
                        MessageItem(app, c, m, tree, liveText?.text, busy, onEdit = { editing = it }, onSaveFiles = { saveFiles = it }, onPreview = { preview = it }, onExport = { exporting = it })
                    }
                    live?.let { l ->
                        if (l.conversationId == id && thread.none { it.id == l.messageId }) item(key = l.messageId) { LiveItem(l.text, l.phase, l.location) }
                        else if (l.conversationId == id) item(key = "phase") { Text(l.phase, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(!atBottom && thread.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                    androidx.compose.material3.SmallFloatingActionButton({ scope.launch { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
                        Icon(Icons.Outlined.ArrowDropDown, "Scroll to the latest message")
                    }
                }
            }
        }

        // Composer: one rounded box with attachments above the text and the buttons below it.
        val codeFiles = remember(thread) { CodeFiles.merge(thread.filter { it.role == "assistant" && it.error == null }.map { it.content }) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (codeFiles.isNotEmpty() && !busy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip({ saveFiles = codeFiles }, label = { Text("Save ${codeFiles.size} code file${if (codeFiles.size == 1) "" else "s"} as .zip / project") },
                        leadingIcon = { Icon(Icons.Outlined.FolderZip, null, Modifier.size(18.dp)) })
                    CodeFiles.previewHtml(codeFiles)?.let { page -> AssistChip({ preview = page }, label = { Text("Preview") }, leadingIcon = { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)) }) }
                }
                attachNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (createMode && imageMaker != null && (imageMaker != MediaService.Device || deviceImage)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Picture maker: " + when (imageMaker) { MediaService.Pollinations -> "free online maker"; MediaService.Device -> "on this device"; else -> "your provider" }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton({ app.media.imageProviderRef = null; keepDrawing = true }) { Text("Use drawing instead") }
                }
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                        if (pending.isNotEmpty() || pendingDocs.isNotEmpty() || pendingVideo != null || attaching || createMode) androidx.compose.foundation.lazy.LazyRow(
                            Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (createMode) item { InputChip(true, { createMode = false }, label = { Text(when (imageMaker) { null -> if (deviceImage) "Making a picture" else "Drawing"; MediaService.Pollinations -> "Making a picture (online)"; MediaService.Device -> "Making a picture (on this device)"; else -> "Making a picture" }) },
                                leadingIcon = { Icon(Icons.Outlined.Brush, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Icons.Outlined.Close, "Turn off", Modifier.size(16.dp)) }) }
                            itemsIndexed(pending) { i, b -> Thumb(b, Modifier.size(56.dp)) { pending = pending.filterIndexed { j, _ -> j != i } } }
                            pendingVideo?.let { v -> item { InputChip(true, { pendingVideo = null }, label = { Text("Video · ${v.second.size} frames") },
                                leadingIcon = { Icon(Icons.Outlined.Movie, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Icons.Outlined.Close, "Remove video", Modifier.size(16.dp)) }) } }
                            itemsIndexed(pendingDocs) { i, d -> InputChip(true, { pendingDocs = pendingDocs.filterIndexed { j, _ -> j != i } }, label = { Text(d.title, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp)) },
                                leadingIcon = { Icon(Icons.Outlined.Description, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Icons.Outlined.Close, "Remove ${d.title}", Modifier.size(16.dp)) }) }
                            if (attaching) item { androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                        }
                        TextField(input, { input = it },
                            placeholder = { Text(when {
                                createMode -> "Describe the picture you want…"
                                current == null -> "Choose a model first"
                                else -> "Ask ${AppBrand.NAME} anything"
                            }) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp, max = 200.dp).onPreviewKeyEvent { e ->
                                // A hardware keyboard: Enter sends, Shift+Enter adds a line.
                                if (e.key == Key.Enter && e.type == KeyEventType.KeyDown && !e.isShiftPressed && (input.isNotBlank() || allPending > 0) && !busy) { send(); true } else false
                            }, maxLines = 8,
                            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                IconButton({ attachMenu = true }, enabled = !busy) { Icon(Icons.Outlined.AddCircleOutline, "Add photos, files or video") }
                                DropdownMenu(attachMenu, { attachMenu = false }) {
                                    DropdownMenuItem({ Text("Photo library") }, { attachMenu = false; pickImages.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                        leadingIcon = { Icon(Icons.Outlined.Image, null) })
                                    DropdownMenuItem({ Text("Take a photo") }, { attachMenu = false; runCatching { takePhoto.launch(null) }.onFailure { attachNote = "No camera app is available." } },
                                        leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) })
                                    DropdownMenuItem({ Text("File: PDF, Word, Excel, PowerPoint…") }, { attachMenu = false; pickFiles.launch(arrayOf("*/*")) },
                                        leadingIcon = { Icon(Icons.Outlined.Description, null) })
                                    DropdownMenuItem({ Text("Video") }, { attachMenu = false; pickVideo.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                                        leadingIcon = { Icon(Icons.Outlined.Movie, null) })
                                }
                            }
                            FilterChip(createMode, { createMode = !createMode }, label = { Text("Create picture") }, leadingIcon = { Icon(Icons.Outlined.Brush, null, Modifier.size(18.dp)) })
                            Spacer(Modifier.weight(1f))
                            IconButton({
                                runCatching { dictate.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    .putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true)) }.onFailure { attachNote = "No speech recogniser is installed." }
                            }, enabled = !busy) { Icon(Icons.Outlined.Mic, "Speak") }
                            if (busy) FilledIconButton(onClick = { app.chat.stop() }) { Icon(Icons.Outlined.Stop, "Stop") }
                            else FilledIconButton(enabled = input.isNotBlank() || allPending > 0 || pendingDocs.isNotEmpty(), onClick = { send() }) { Icon(Icons.AutoMirrored.Outlined.Send, "Send") }
                        }
                    }
                }
                Text("${AppBrand.NAME}, developed by ${AppBrand.DEVELOPER}. It can make mistakes; check important answers.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }

    exporting?.let { m -> ExportDialog(app, c.title, m.content) { exporting = null } }
    preview?.let { html -> PreviewDialog(html) { preview = null } }
    saveFiles?.let { files -> SaveFilesDialog(app, c.title, files) { saveFiles = null } }
    attachNoteGlobal?.let { n -> AlertDialog(onDismissRequest = { attachNoteGlobal = null }, confirmButton = { TextButton({ attachNoteGlobal = null }) { Text("OK") } }, text = { Text(n) }) }

    editing?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.content) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Edit message") },
            text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) },
            confirmButton = { TextButton({ editing = null; app.chat.editAndResend(id, m.id, text) }) { Text("Send as new branch") } },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } })
    }
    if (showSystem) {
        var text by remember { mutableStateOf(c.systemPrompt ?: settings[Settings.systemPrompt]) }
        AlertDialog(onDismissRequest = { showSystem = false }, title = { Text("System prompt for this chat") },
            text = { OutlinedTextField(text, { text = it.take(4000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)) },
            confirmButton = { TextButton({ showSystem = false; scope.launch { app.db.chat().upsert(c.copy(systemPrompt = text)) } }) { Text("Save") } },
            dismissButton = { TextButton({ showSystem = false; scope.launch { app.db.chat().upsert(c.copy(systemPrompt = null)) } }) { Text("Use default") } })
    }
}

@Composable
private fun LiveItem(text: String, phase: String, location: ProcessingLocation) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Assistant", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (text.isNotEmpty()) MarkdownText(text, streaming = true)
        if (phase.startsWith("Creating image")) ShimmerPicture(phase.replaceFirst("Creating image", "Creating your picture").replace(" — ", "\n"))
        else if (text.isEmpty()) ThinkingDots()
        LocationBadge(location, phase)
    }
}

@Composable
fun LocationBadge(location: ProcessingLocation, detail: String) {
    val color = when (location) {
        ProcessingLocation.Local -> MaterialTheme.colorScheme.primary
        ProcessingLocation.Lan -> MaterialTheme.colorScheme.tertiary
        ProcessingLocation.Cloud -> MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, color), color = MaterialTheme.colorScheme.surface) {
            Text(location.label, style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MessageItem(app: KilnApp, c: ConversationEntity, m: MessageEntity, tree: MessageTree<MessageEntity>, liveText: String?, busy: Boolean,
                        onEdit: (MessageEntity) -> Unit, onSaveFiles: (List<CodeFile>) -> Unit, onPreview: (String) -> Unit, onExport: (MessageEntity) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val isUser = m.role == "user"
    val siblings = tree.siblings(m.id)
    val idx = siblings.indexOfFirst { it.id == m.id }
    val content = liveText ?: m.content
    val speaking by app.speech.speaking.collectAsState()
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        if (isUser) {
            val imgs = remember(m.id) { app.chat.images(m.id) }
            val docs = remember(m.id) { app.chat.docs(m.id).map { it.title } }
            val video = remember(m.id) { app.chat.videoNote(m.id) }
            val create = remember(m.id) { app.chat.createKind(m.id) }
            if (imgs.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(imgs) { f -> Thumb(remember(f) { f.readBytes() }, Modifier.size(width = 150.dp, height = 112.dp), null) }
            }
            docs.forEach { d -> AssistChip({}, label = { Text(d, maxLines = 1, modifier = Modifier.widthIn(max = 240.dp)) }, leadingIcon = { Icon(Icons.Outlined.Description, null, Modifier.size(18.dp)) }) }
            if (video != null) AssistChip({}, label = { Text("Video") }, leadingIcon = { Icon(Icons.Outlined.Movie, null, Modifier.size(18.dp)) })
            if (create != null) AssistChip({}, label = { Text(if (create == "image") "Create picture" else "Drawing") }, leadingIcon = { Icon(Icons.Outlined.Brush, null, Modifier.size(18.dp)) })
            if (content.isNotBlank()) Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.widthIn(max = 640.dp)) {
                Text(content, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        } else {
            if (content.isNotEmpty()) MarkdownText(content, streaming = liveText != null)
            val site = remember(m.id, m.content) { app.chat.site(m.id) }
            if (site != null && liveText == null) SiteCard(app, site, onPreview)
            val made = remember(m.id, m.content) { app.chat.files(m.id) }
            made.forEach { f -> FileCard(f, onPreview) }
            val pics = remember(m.id, m.content) { app.chat.images(m.id) }
            pics.forEach { f ->
                val bmp = remember(f) { android.graphics.BitmapFactory.decodeFile(f.path) }
                if (bmp != null) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    androidx.compose.foundation.Image(bmp.asImageBitmap(), "Picture made by ${AppBrand.NAME}", Modifier.widthIn(max = 520.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
                    TextButton({ SvgRender.shareFile(ctx, f, "image/png") }) { Icon(Icons.Outlined.Share, null, Modifier.size(16.dp)); Text("  Share picture") }
                }
            }
        }
        m.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        if (!isUser && m.location != null && liveText == null) {
            val loc = runCatching { ProcessingLocation.valueOf(m.location) }.getOrDefault(ProcessingLocation.Local)
            val parts = listOfNotNull(
                m.modelLabel,
                m.tokensPerSecond?.let { String.format(java.util.Locale.US, "%.1f tok/s", it) },
                m.generatedTokens?.let { "$it tokens" + if (m.finishReason?.contains("estimated") == true) " (estimated)" else "" },
                m.finishReason?.substringBefore(',')?.takeIf { it in setOf("stopped", "interrupted", "maxtokens", "contextfull", "thermal", "length") }?.let {
                    when (it) { "maxtokens", "length" -> "hit length limit"; "contextfull" -> "context full"; "thermal" -> "paused: device hot"; else -> it }
                },
                "generic prompt format".takeIf { m.finishReason?.contains("fallback-template") == true },
            )
            LocationBadge(loc, parts.joinToString(" · "))
        }
        if (liveText == null) Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { clipboard.setText(AnnotatedString(m.content)) }) { Icon(Icons.Outlined.ContentCopy, "Copy", Modifier.size(18.dp)) }
            if (isUser && !busy) IconButton(onClick = { onEdit(m) }) { Icon(Icons.Outlined.Edit, "Edit and resend", Modifier.size(18.dp)) }
            if (!isUser && m.content.isNotBlank()) {
                IconButton(onClick = { if (speaking) app.speech.stop() else app.speech.speak(m.content) }) { Icon(if (speaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp, "Read aloud", Modifier.size(18.dp)) }
                IconButton(onClick = { onExport(m) }) { Icon(Icons.Outlined.IosShare, "Save or share as PDF, Word, Excel…", Modifier.size(18.dp)) }
            }
            if (!isUser && !busy) IconButton(onClick = { app.chat.regenerate(c.id, m.id) }) { Icon(Icons.Outlined.Refresh, "Try again", Modifier.size(18.dp)) }
            if (!isUser) {
                val files = remember(m.content) { CodeFiles.unique(CodeFiles.extract(m.content)) }
                val page = remember(m.content) { CodeFiles.previewHtml(files) }
                if (page != null) TextButton(onClick = { onPreview(page) }) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Preview") }
                if (files.isNotEmpty() && files.none { it.path.endsWith(".svg") && files.size == 1 }) TextButton(onClick = { onSaveFiles(files) }) {
                    Icon(Icons.Outlined.FolderZip, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (files.size == 1) "Save file" else "Save ${files.size} files")
                }
            }
            if (siblings.size > 1) {
                IconButton(enabled = idx > 0 && !busy, onClick = { scope.launch { app.chat.switchBranch(c.id, siblings[idx - 1].id) } }) { Icon(Icons.Outlined.ChevronLeft, "Previous version") }
                Text("${idx + 1}/${siblings.size}", style = MaterialTheme.typography.labelMedium)
                IconButton(enabled = idx < siblings.size - 1 && !busy, onClick = { scope.launch { app.chat.switchBranch(c.id, siblings[idx + 1].id) } }) { Icon(Icons.Outlined.ChevronRight, "Next version") }
            }
        }
    }
}

private enum class Suggestion(val title: String, val hint: String) {
    Picture("Make a picture", "Draw a logo, a scene, anything"),
    Document("Read a document", "PDF, Word, Excel, PowerPoint"),
    Spreadsheet("Make a spreadsheet", "Then save it as Excel"),
    Photo("Look at a photo", "Ask about what's in it"),
    Video("Explain a video", "Pick a short clip"),
    Website("Build a website", "Preview it, save it as a .zip"),
}

private val suggestionIcons = mapOf(
    Suggestion.Picture to Icons.Outlined.Brush, Suggestion.Document to Icons.Outlined.Description, Suggestion.Spreadsheet to Icons.Outlined.TableChart,
    Suggestion.Photo to Icons.Outlined.Image, Suggestion.Video to Icons.Outlined.Movie, Suggestion.Website to Icons.Outlined.Language,
)

/** The empty chat: who Kiln is, and a few things to try. */
@Composable
private fun Welcome(hasModel: Boolean, onPick: (Suggestion) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(AppBrand.NAME.take(1), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.height(16.dp))
        Text("Hi, I'm ${AppBrand.NAME}", style = MaterialTheme.typography.headlineMedium)
        Text("Developed by ${AppBrand.DEVELOPER}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        if (!hasModel) Text("Choose a model at the top to begin. Open “Get models” in the menu to download one.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 16.dp))
        Suggestion.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                row.forEach { sug ->
                    Surface(onClick = { onPick(sug) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.width(200.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(suggestionIcons.getValue(sug), null, tint = MaterialTheme.colorScheme.primary)
                            Text(sug.title, style = MaterialTheme.typography.titleSmall)
                            Text(sug.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Pick a format for one reply, then save it to the device or send it with the share sheet. */
@Composable
private fun ExportDialog(app: KilnApp, title: String, markdown: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val formats = remember(markdown) { MessageExport.available(markdown) }
    var format by remember { mutableStateOf(formats.first()) }
    var status by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { MessageExport.write(format, markdown, it) } } }
                .fold({ "Saved." }, { "Could not save: ${it.message}" })
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Save or share this answer") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            formats.forEach { f ->
                Row(Modifier.fillMaxWidth().clickable { format = f }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(format == f, { format = f }); Text(f.label)
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
        }
    }, confirmButton = {
        Row {
            TextButton({ save.launch(MessageExport.fileName(title, format)) }) { Text("Save to device") }
            TextButton({
                scope.launch {
                    status = runCatching {
                        val f = withContext(Dispatchers.IO) {
                            java.io.File(java.io.File(ctx.filesDir, "media").apply { mkdirs() }, MessageExport.fileName(title, format)).also { out -> out.outputStream().use { MessageExport.write(format, markdown, it) } }
                        }
                        SvgRender.shareFile(ctx, f, format.mime); null
                    }.getOrElse { "Could not share: ${it.message}" }
                }
            }) { Text("Share") }
        }
    }, dismissButton = { TextButton(onDismiss) { Text("Close") } })
}

/** Says up front when the chosen model cannot take images, instead of failing after Send. */
private fun visionNote(app: KilnApp, t: Target?): String? = when {
    t == null -> null
    t.location != ProcessingLocation.Local -> "Images are sent to ${t.label} with the message. The provider's model must accept images."
    else -> app.models.find(t.ref)?.let { m ->
        if (app.models.projectorFor(m) == null) "${m.name} can't look at pictures. Download a vision model in Get models (for example Qwen2.5-VL 3B) and pick it at the top." else null
    }
}

@Composable
private fun Thumb(bytes: ByteArray, modifier: Modifier, onRemove: (() -> Unit)?) {
    val bmp = remember(bytes) { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    Box(modifier) {
        bmp?.let { androidx.compose.foundation.Image(it, "Attached image", Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        onRemove?.let { IconButton(it, Modifier.align(Alignment.TopEnd).size(22.dp)) {
            Surface(shape = RoundedCornerShape(11.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) { Icon(Icons.Outlined.Close, "Remove image", Modifier.size(16.dp)) }
        } }
    }
}


/** Saves code blocks from replies as a .zip or as a new project (Project Explorer, Editor, Agent). */
@Composable
private fun SaveFilesDialog(app: KilnApp, title: String, initial: List<CodeFile>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var files by remember { mutableStateOf(initial.map { it to true }) }
    var status by remember { mutableStateOf<String?>(null) }
    val chosen = files.filter { it.second }.map { it.first }
    val valid = chosen.isNotEmpty() && chosen.all { CodeFiles.safe(it.path) } && chosen.map { it.path }.toSet().size == chosen.size
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { CodeFiles.zip(chosen, it) } } }
                .fold({ "Saved ${chosen.size} files as a .zip." }, { "Could not save: ${it.message}" })
        }
    }
    var project by remember { mutableStateOf(title.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().take(40).ifBlank { "chat-code" }) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Save code as files") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("File names come from the reply; edit them if they're wrong. Folders are allowed (css/site.css).", style = MaterialTheme.typography.bodySmall)
            files.forEachIndexed { i, (f, on) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { v -> files = files.mapIndexed { j, p -> if (j == i) p.first to v else p } })
                    OutlinedTextField(f.path, { v -> files = files.mapIndexed { j, p -> if (j == i) p.first.copy(path = v.trim()) to p.second else p } },
                        Modifier.weight(1f), singleLine = true, isError = !CodeFiles.safe(f.path),
                        supportingText = { Text("${f.content.lines().size - 1} lines") })
                }
            }
            HorizontalDivider()
            OutlinedTextField(project, { project = it }, label = { Text("Project name") }, singleLine = true)
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        }
    }, confirmButton = {
        Row {
            TextButton({ zipLauncher.launch("${project.ifBlank { "code" }}.zip") }, enabled = valid) { Text("Save .zip") }
            TextButton({
                status = runCatching {
                    val p = app.projects.create(project, "empty")
                    chosen.forEach { p.fs.write(it.path, it.content) }
                    app.projects.current.value = p.name
                    "Created project \"${p.name}\" with ${chosen.size} files. Open it in Project Explorer, Code Editor or Coding Agent."
                }.getOrElse { "Could not create the project: ${it.message}" }
            }, enabled = valid && project.isNotBlank()) { Text("New project") }
        }
    }, dismissButton = { TextButton(onDismiss) { Text("Close") } })
}


/**
 * Renders model-written HTML/SVG. The page is untrusted: JavaScript runs (so games and
 * demos work) but the WebView has no file/content access, no network (blocked below),
 * and no way to reach Kiln's data.
 */
@Composable
private fun PreviewDialog(html: String, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(12.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Preview", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("Runs in a sandbox: no network, no access to Kiln's data.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onDismiss) { Icon(Icons.Outlined.Close, "Close preview") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                    android.webkit.WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.domStorageEnabled = false
                        settings.blockNetworkLoads = true
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        webViewClient = object : android.webkit.WebViewClient() {
                            // Only jumps within the page (#section) are allowed; every other link stays inside the sandbox.
                            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest) = !r.url.toString().startsWith("https://kiln.preview/#")
                            override fun shouldInterceptRequest(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                                if (r.url.scheme == "data" || r.url.toString() == "about:blank" || r.url.toString().startsWith("https://kiln.preview/")) null
                                else android.webkit.WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                        setBackgroundColor(android.graphics.Color.WHITE)
                        loadDataWithBaseURL("https://kiln.preview/", html, "text/html", "utf-8", null)
                    }
                })
            }
        }
    }
}


/** A file Kiln made for a reply: name, size and what you can do with it. */
@Composable
private fun FileCard(f: java.io.File, onPreview: (String) -> Unit) {
    val ctx = LocalContext.current
    val ext = f.extension.lowercase()
    val (label, mime) = when (ext) {
        "zip" -> "ZIP archive" to "application/zip"
        "pdf" -> "PDF document" to "application/pdf"
        "docx" -> "Word document" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "Excel spreadsheet" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "csv" -> "CSV file" to "text/csv"
        "html", "htm" -> "Web page" to "text/html"
        else -> ext.uppercase().ifBlank { "File" } to "text/plain"
    }
    val names = remember(f) { if (ext == "zip") runCatching { java.util.zip.ZipFile(f).use { z -> z.entries().asSequence().map { it.name }.toList() } }.getOrDefault(emptyList()) else emptyList() }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        if (uri != null) ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(44.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(if (ext == "zip") Icons.Outlined.FolderZip else Icons.Outlined.Description, null) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(f.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$label · ${android.text.format.Formatter.formatShortFileSize(ctx, f.length())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (names.isNotEmpty()) Text(names.take(8).joinToString("  ·  ") + if (names.size > 8) "  · +${names.size - 8}" else "", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilledTonalButton({ save.launch(f.name) }) { Text("Save") }
                OutlinedButton({ SvgRender.shareFile(ctx, f, mime) }) { Icon(Icons.Outlined.Share, null, Modifier.size(16.dp)); Text("  Share") }
                if (ext == "html" || ext == "htm") OutlinedButton({ onPreview(runCatching { f.readText() }.getOrDefault("")) }) { Text("Preview") }
                if (ext in setOf("pdf", "docx", "xlsx", "csv")) OutlinedButton({
                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(
                        androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f), mime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }) { Text("Open") }
            }
        }
    }
}


/** Three pulsing dots while the model has not written anything yet. */
@Composable
private fun ThinkingDots() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        repeat(3) { i ->
            val a by t.animateFloat(0.25f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600, delayMillis = i * 150), androidx.compose.animation.core.RepeatMode.Reverse), label = "d$i")
            Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = a)))
        }
    }
}


/** A website Kiln built from the chat: see it, or turn it into a project to keep editing. */
@Composable
private fun SiteCard(app: KilnApp, files: List<CodeFile>, onPreview: (String) -> Unit) {
    val title = remember(files) { Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(files.firstOrNull { it.path == "index.html" }?.content.orEmpty())?.groupValues?.get(1)?.replace("&amp;", "&")?.trim().orEmpty().ifBlank { "Website" } }
    var note by remember(files) { mutableStateOf<String?>(null) }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Language, null, tint = MaterialTheme.colorScheme.onPrimary) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Website · ${files.size} files · works offline", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button({ CodeFiles.previewHtml(files)?.let(onPreview) }) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("  Preview") }
                OutlinedButton({
                    note = runCatching {
                        var name = title.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().take(40).ifBlank { "website" }
                        var n = 2
                        while (java.io.File(app.projects.base, name).exists()) name = "${name.take(36)} ${n++}"
                        val p = app.projects.create(name, "empty")
                        files.forEach { p.fs.write(it.path, it.content) }
                        app.projects.current.value = p.name
                        "Saved as the project “${p.name}”. Open it in Code Editor or Coding Agent to keep editing."
                    }.getOrElse { "Could not create the project: ${it.message}" }
                }) { Text("Open as a project") }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
