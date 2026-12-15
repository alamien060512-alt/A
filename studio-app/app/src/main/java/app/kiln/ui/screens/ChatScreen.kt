package app.kiln.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun ChatScreen(app: KilnApp, onOpenModels: () -> Unit, initial: String? = null) {
    var selected by rememberSaveable { mutableStateOf(initial) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(Modifier.fillMaxSize()) {
                ConversationList(app, selected, Modifier.width(300.dp).fillMaxHeight()) { selected = it }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val id = selected
                    if (id == null) EmptyChat(app, onOpenModels) { selected = it } else Conversation(app, id, onOpenModels, onBack = null)
                }
            }
        } else {
            val id = selected
            if (id == null) ConversationList(app, null, Modifier.fillMaxSize()) { selected = it }
            else Conversation(app, id, onOpenModels, onBack = { selected = null })
        }
    }
}

@Composable
private fun EmptyChat(app: KilnApp, onOpenModels: () -> Unit, onCreated: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val installed by app.models.installed.collectAsState()
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Text("Start a conversation", style = MaterialTheme.typography.titleLarge)
        if (installed.isEmpty()) {
            EmptyNote("No local model is installed yet. Download one to chat fully offline.")
            OutlinedButton(onClick = onOpenModels) { Text("Open Model Library") }
        }
        OutlinedButton(onClick = { scope.launch { onCreated(app.chat.newConversation(installed.firstOrNull()?.ref)) } }) { Text("New chat") }
    }
}

@Composable
private fun ConversationList(app: KilnApp, selected: String?, modifier: Modifier, onSelect: (String) -> Unit) {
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
            Text("Chats", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { importer.launch(arrayOf("application/json")) }) { Icon(Icons.Outlined.FileUpload, "Import chat") }
            FilledIconButton(onClick = { scope.launch { onSelect(app.chat.newConversation(installed.firstOrNull()?.ref)) } }) { Icon(Icons.Outlined.Add, "New chat") }
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text("Search chats") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        if (list.isEmpty()) EmptyNote(if (query.isBlank()) "No chats yet." else "No chats match.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val grouped = list.groupBy { it.folder }
            grouped.toSortedMap().forEach { (folder, items) ->
                if (folder.isNotEmpty()) item(key = "f:$folder") {
                    Text(folder.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, start = 8.dp))
                }
                items(items, key = { it.id }) { c -> ConversationRow(app, c, c.id == selected, onSelect) }
            }
        }
    }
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
                val sub = listOfNotNull(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(c.updatedAt)), c.tags.takeIf { it.isNotBlank() }).joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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
private fun Conversation(app: KilnApp, id: String, onOpenModels: () -> Unit, onBack: (() -> Unit)?) {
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
    val current = targets.firstOrNull { it.ref == c.modelRef }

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

    Column(Modifier.fillMaxSize().imePadding()) {
        // Header: title, model/provider picker with its processing location, actions.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to chats") }
            Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
            var pick by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { pick = true }) {
                    Text(current?.let { "${it.label} · ${it.location.label}" } ?: "Choose model", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                }
                DropdownMenu(pick, { pick = false }) {
                    if (targets.isEmpty()) DropdownMenuItem({ Text("No models installed: open Model Library") }, { pick = false; onOpenModels() })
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
                    DropdownMenuItem({ Text("System prompt…") }, { more = false; showSystem = true })
                    DropdownMenuItem({ Text("Export as Markdown") }, { more = false; exportLauncher.launch("${c.title.take(40)}.md") })
                    DropdownMenuItem({ Text("Export as JSON (all branches)") }, { more = false; exportLauncher.launch("${c.title.take(40)}.json") })
                    DropdownMenuItem({ Text("Save all code as files / .zip") }, {
                        more = false
                        saveFiles = CodeFiles.merge(thread.filter { it.role == "assistant" }.map { it.content }).ifEmpty { null }
                        if (saveFiles == null) attachNoteGlobal = "No code blocks in this chat yet."
                    })
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        var pending by remember(id) { mutableStateOf<List<ByteArray>>(emptyList()) }
        var attachNote by remember(id) { mutableStateOf<String?>(null) }
        var attachMenu by remember { mutableStateOf(false) }
        val ctx = LocalContext.current
        val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
            scope.launch {
                val r = withContext(Dispatchers.IO) { uris.map { u -> runCatching { MediaCodecs.imageToJpeg(ctx, u) } } }
                pending = (pending + r.mapNotNull { it.getOrNull() }).take(4)
                attachNote = if (r.any { it.isFailure }) "Some images could not be read." else visionNote(app, current)
            }
        }
        val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) { pending = (pending + MediaCodecs.jpeg(bmp)).take(4); attachNote = visionNote(app, current) }
        }
        val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) scope.launch {
                runCatching { app.media.extract(uri) }.fold({ d ->
                    val body = d.sections.joinToString("\n\n") { it.text }
                    val cut = body.take(24_000)
                    input = (input.trimEnd() + "\n\n" + "Document \"${d.title}\"" + (if (cut.length < body.length) " (first ${cut.length} of ${body.length} characters)" else "") +
                        ":\n```\n" + cut + "\n```\n").trimStart()
                    attachNote = null
                }, { attachNote = it.message })
            }
        }

        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(s.lg),
            verticalArrangement = Arrangement.spacedBy(s.md)) {
            if (thread.isEmpty() && !busy) item {
                EmptyNote(if (current == null) "Pick a model above, then type a message." else "Messages to ${current.label} are processed ${current.location.label.lowercase()}.")
            }
            items(thread, key = { it.id }) { m ->
                val liveText = live?.takeIf { it.messageId == m.id }
                MessageItem(app, c, m, tree, liveText?.text, busy, onEdit = { editing = it }, onSaveFiles = { saveFiles = it }, onPreview = { preview = it })
            }
            live?.let { l ->
                if (l.conversationId == id && thread.none { it.id == l.messageId }) item(key = l.messageId) { LiveItem(l.text, l.phase, l.location) }
                else if (l.conversationId == id) item(key = "phase") { Text(l.phase, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }

        // Composer
        val codeFiles = remember(thread) { CodeFiles.merge(thread.filter { it.role == "assistant" && it.error == null }.map { it.content }) }
        if (codeFiles.isNotEmpty() && !busy) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.AssistChip({ saveFiles = codeFiles }, label = { Text("Save ${codeFiles.size} code file${if (codeFiles.size == 1) "" else "s"} as .zip / project") },
                leadingIcon = { Icon(Icons.Outlined.FolderZip, null, Modifier.size(18.dp)) })
            CodeFiles.previewHtml(codeFiles)?.let { page -> androidx.compose.material3.AssistChip({ preview = page }, label = { Text("Preview") },
                leadingIcon = { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)) }) }
        }
        if (pending.isNotEmpty() || attachNote != null) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            pending.forEachIndexed { i, b -> Thumb(b, Modifier.size(56.dp)) { pending = pending.filterIndexed { j, _ -> j != i } } }
            attachNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton({ attachMenu = true }, enabled = !busy) { Icon(Icons.Outlined.AttachFile, "Attach") }
                DropdownMenu(attachMenu, { attachMenu = false }) {
                    DropdownMenuItem({ Text("Images") }, { attachMenu = false; pickImages.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    DropdownMenuItem({ Text("Take photo") }, { attachMenu = false; runCatching { takePhoto.launch(null) }.onFailure { attachNote = "No camera app is available." } })
                    DropdownMenuItem({ Text("Document (insert its text)") }, { attachMenu = false; pickDoc.launch(arrayOf("*/*")) })
                }
            }
            OutlinedTextField(input, { input = it }, placeholder = { Text(current?.let { "Message ${it.label} (${it.location.label})" } ?: "Choose a model first") },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp, max = 220.dp), maxLines = 8)
            Spacer(Modifier.width(8.dp))
            if (busy) FilledIconButton(onClick = { app.chat.stop() }) { Icon(Icons.Outlined.Stop, "Stop generating") }
            else FilledIconButton(enabled = input.isNotBlank() || pending.isNotEmpty(), onClick = {
                val text = input.ifBlank { "Describe this image." }
                val imgs = pending
                input = ""; pending = emptyList(); attachNote = null
                scope.launch {
                    if (c.modelRef == null && targets.isNotEmpty()) app.db.chat().upsert(c.copy(modelRef = targets.first().ref))
                    app.chat.send(id, text, imgs)
                }
            }) { Icon(Icons.AutoMirrored.Outlined.Send, "Send") }
        }
    }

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
                        onEdit: (MessageEntity) -> Unit, onSaveFiles: (List<CodeFile>) -> Unit, onPreview: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val isUser = m.role == "user"
    val siblings = tree.siblings(m.id)
    val idx = siblings.indexOfFirst { it.id == m.id }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Text(if (isUser) "You" else "Assistant", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val content = liveText ?: m.content
        if (isUser) {
            val imgs = remember(m.id) { app.chat.images(m.id) }
            if (imgs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                imgs.forEach { f -> Thumb(remember(f) { f.readBytes() }, Modifier.size(width = 160.dp, height = 120.dp), null) }
            }
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(content, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(12.dp))
            }
        } else if (content.isNotEmpty()) MarkdownText(content, streaming = liveText != null)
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { clipboard.setText(AnnotatedString(m.content)) }) { Icon(Icons.Outlined.ContentCopy, "Copy message", Modifier.size(18.dp)) }
            if (isUser && !busy) IconButton(onClick = { onEdit(m) }) { Icon(Icons.Outlined.Edit, "Edit and resend", Modifier.size(18.dp)) }
            if (!isUser && !busy) IconButton(onClick = { app.chat.regenerate(c.id, m.id) }) { Icon(Icons.Outlined.Refresh, "Regenerate", Modifier.size(18.dp)) }
            if (!isUser && liveText == null) {
                val files = remember(m.content) { CodeFiles.unique(CodeFiles.extract(m.content)) }
                val page = remember(m.content) { CodeFiles.previewHtml(files) }
                if (page != null) TextButton(onClick = { onPreview(page) }) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Preview") }
                if (files.isNotEmpty()) TextButton(onClick = { onSaveFiles(files) }) {
                    Icon(Icons.Outlined.FolderZip, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (files.size == 1) "Save file" else "Save ${files.size} files")
                }
            }
            if (siblings.size > 1) {
                IconButton(enabled = idx > 0 && !busy, onClick = { scope.launch { app.chat.switchBranch(c.id, siblings[idx - 1].id) } }) { Icon(Icons.Outlined.ChevronLeft, "Previous branch") }
                Text("${idx + 1}/${siblings.size}", style = MaterialTheme.typography.labelMedium)
                IconButton(enabled = idx < siblings.size - 1 && !busy, onClick = { scope.launch { app.chat.switchBranch(c.id, siblings[idx + 1].id) } }) { Icon(Icons.Outlined.ChevronRight, "Next branch") }
            }
        }
    }
}


/** Says up front when the chosen model cannot take images, instead of failing after Send. */
private fun visionNote(app: KilnApp, t: Target?): String? = when {
    t == null -> null
    t.location != ProcessingLocation.Local -> "Images are sent to ${t.label} with the message. The provider's model must accept images."
    else -> app.models.find(t.ref)?.let { m ->
        if (app.models.projectorFor(m) == null) "${m.name} cannot see images: pair a projector in Model Manager or pick a vision model." else null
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
                            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest) = true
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
