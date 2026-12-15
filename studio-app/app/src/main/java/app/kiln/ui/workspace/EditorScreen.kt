package app.kiln.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.nav.Destination
import app.kiln.core.workspace.FileEntry
import app.kiln.ui.components.highlight
import app.kiln.ui.screens.EmptyNote
import app.kiln.ui.theme.MonoStyle
import app.kiln.workspace.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class OpenFile(val path: String, val saved: String, val value: TextFieldValue, val readOnly: Boolean = false) {
    val dirty get() = value.text != saved
}

private const val MaxEditable = 400_000
private const val MaxHighlighted = 40_000

@Composable
fun EditorScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader("Code Editor", app)
        WithProject(app, { onNavigate(Destination.Projects) }) { p -> key(p.name) { Editor(app, p) } }
    }
}

@Composable
private fun Editor(app: KilnApp, p: Project) {
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(listOf<OpenFile>()) }
    var active by remember { mutableIntStateOf(-1) }
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var treeVersion by remember { mutableIntStateOf(0) }
    var showTree by remember { mutableStateOf(true) }
    var confirmClose by remember { mutableStateOf<Int?>(null) }

    fun open(path: String) {
        val i = files.indexOfFirst { it.path == path }
        if (i >= 0) { active = i; return }
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { p.fs.read(path, 5_000_000) } }.fold({ text ->
                files = files + OpenFile(path, text, TextFieldValue(text), readOnly = text.length > MaxEditable)
                active = files.lastIndex
                if (text.length > MaxEditable) status = "$path is large; opened read-only." to false
            }, { status = (it.message ?: "Cannot open $path") to true })
        }
    }

    fun save(i: Int) {
        val f = files.getOrNull(i) ?: return
        runCatching { p.fs.write(f.path, f.value.text) }.fold({
            files = files.toMutableList().also { it[i] = f.copy(saved = f.value.text) }
            status = "Saved ${f.path}." to false
        }, { status = (it.message ?: "Save failed") to true })
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val fullWidth = maxWidth
        Row(Modifier.fillMaxSize()) {
            if (showTree) {
                FileTree(p, treeVersion, Modifier.width(if (wide) 280.dp else fullWidth).fillMaxHeight(), onOpen = { open(it); if (!wide) showTree = false },
                    onChanged = { treeVersion++ }, onStatus = { status = it })
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            if (wide || !showTree) Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ showTree = !showTree }) { Icon(Icons.Outlined.FolderOpen, if (showTree) "Hide files" else "Show files") }
                    files.forEachIndexed { i, f ->
                        FilterChip(selected = i == active, onClick = { active = i },
                            label = { Text((if (f.dirty) "● " else "") + f.path.substringAfterLast('/'), maxLines = 1) },
                            trailingIcon = { Icon(Icons.Outlined.Close, "Close", Modifier.size(16.dp).combinedClickableCompat {
                                if (f.dirty) confirmClose = i else { files = files.filterIndexed { j, _ -> j != i }; active = (active.coerceAtMost(files.lastIndex)) }
                            }) }, modifier = Modifier.padding(horizontal = 2.dp))
                    }
                }
                status?.let { StatusLine(it.first, it.second) }
                val f = files.getOrNull(active)
                if (f == null) Box(Modifier.fillMaxSize().padding(24.dp)) { EmptyNote("Open a file from the list.") }
                else {
                    EditorToolbar(f, onSave = { save(active) }, onFind = { q ->
                        val from = f.value.selection.end
                        val idx = f.value.text.indexOf(q, from, ignoreCase = true).takeIf { it >= 0 } ?: f.value.text.indexOf(q, ignoreCase = true)
                        if (idx >= 0) files = files.toMutableList().also { it[active] = f.copy(value = f.value.copy(selection = TextRange(idx, idx + q.length))) }
                        else status = "\"$q\" not found." to false
                    }, onReplaceAll = { q, r ->
                        if (q.isNotEmpty()) {
                            val n = Regex(Regex.escape(q)).findAll(f.value.text).count()
                            files = files.toMutableList().also { it[active] = f.copy(value = TextFieldValue(f.value.text.replace(q, r))) }
                            status = "Replaced $n occurrence(s)." to false
                        }
                    })
                    CodeArea(f.value, f.readOnly, language = f.path.substringAfterLast('.', "")) { v ->
                        files = files.toMutableList().also { it[active] = f.copy(value = v) }
                    }
                }
            }
        }
    }

    confirmClose?.let { i ->
        AlertDialog(onDismissRequest = { confirmClose = null }, title = { Text("Unsaved changes") },
            text = { Text("Save ${files.getOrNull(i)?.path} before closing?") },
            confirmButton = { TextButton({ save(i); files = files.filterIndexed { j, _ -> j != i }; active = active.coerceAtMost(files.lastIndex); confirmClose = null }) { Text("Save") } },
            dismissButton = { TextButton({ files = files.filterIndexed { j, _ -> j != i }; active = active.coerceAtMost(files.lastIndex); confirmClose = null }) { Text("Discard") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

@Composable
private fun EditorToolbar(f: OpenFile, onSave: () -> Unit, onFind: (String) -> Unit, onReplaceAll: (String, String) -> Unit) {
    var find by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var showReplace by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(f.path, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        OutlinedTextField(find, { find = it }, placeholder = { Text("Find") }, singleLine = true, modifier = Modifier.width(160.dp), textStyle = MonoStyle)
        IconButton({ if (find.isNotEmpty()) onFind(find) }) { Icon(Icons.Outlined.Search, "Find next") }
        IconButton({ showReplace = !showReplace }) { Icon(Icons.Outlined.FindReplace, "Replace") }
        if (f.readOnly) Text("read-only", style = MaterialTheme.typography.labelSmall)
        else Button(onClick = onSave, enabled = f.dirty) { Text("Save") }
    }
    if (showReplace) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.weight(1f))
        OutlinedTextField(replace, { replace = it }, placeholder = { Text("Replace with") }, singleLine = true, modifier = Modifier.width(160.dp), textStyle = MonoStyle)
        OutlinedButton({ onReplaceAll(find, replace) }, enabled = find.isNotEmpty() && !f.readOnly) { Text("Replace all") }
    }
}

@Composable
private fun CodeArea(value: TextFieldValue, readOnly: Boolean, language: String, onChange: (TextFieldValue) -> Unit) {
    val c = MaterialTheme.colorScheme
    val transform = remember(c.primary, language, value.text.length > MaxHighlighted) {
        if (value.text.length > MaxHighlighted || language in setOf("md", "txt", "")) VisualTransformation.None
        else VisualTransformation { t -> TransformedText(highlight(t.text, c.primary, Color(0xFF8FBF7F), c.onSurfaceVariant, Color(0xFFD7A65F)), OffsetMapping.Identity) }
    }
    val lines = remember(value.text) { value.text.count { it == '\n' } + 1 }
    val vScroll = rememberScrollState()
    Surface(Modifier.fillMaxSize().padding(8.dp), shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, c.outlineVariant), color = c.surfaceContainer) {
        Row(Modifier.fillMaxSize().verticalScroll(vScroll)) {
            Text((1..lines).joinToString("\n"), style = MonoStyle.copy(color = c.onSurfaceVariant), modifier = Modifier.background(c.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 8.dp))
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                BasicTextField(value, onChange, readOnly = readOnly, textStyle = MonoStyle.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                    visualTransformation = transform, modifier = Modifier.padding(8.dp).widthIn(min = 600.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileTree(p: Project, version: Int, modifier: Modifier, onOpen: (String) -> Unit, onChanged: () -> Unit, onStatus: (Pair<String, Boolean>) -> Unit) {
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<app.kiln.core.workspace.SearchHit>?>(null) }
    var dialog by remember { mutableStateOf<Pair<String, String>?>(null) } // kind to path
    var menuFor by remember { mutableStateOf<String?>(null) }
    val entries = remember(p.name, version, expanded) {
        fun walk(dir: String, depth: Int): List<Pair<FileEntry, Int>> = runCatching { p.fs.list(dir) }.getOrDefault(emptyList())
            .filter { it.path.substringAfterLast('/') != ".git" }
            .flatMap { e -> listOf(e to depth) + if (e.isDirectory && e.path in expanded) walk(e.path, depth + 1) else emptyList() }
        walk("", 0)
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            OutlinedTextField(query, { query = it; if (it.isBlank()) hits = null }, placeholder = { Text("Search project") }, singleLine = true,
                modifier = Modifier.weight(1f), textStyle = MonoStyle)
            IconButton({ hits = p.fs.search(query) }) { Icon(Icons.Outlined.Search, "Search") }
        }
        Row {
            TextButton({ dialog = "file" to "" }) { Text("New file") }
            TextButton({ dialog = "folder" to "" }) { Text("New folder") }
            IconButton(onChanged) { Icon(Icons.Outlined.Refresh, "Refresh") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            val h = hits
            if (h != null) {
                item { Text("${h.size} match(es)", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(8.dp)) }
                items(h) { hit ->
                    Column(Modifier.fillMaxWidth().combinedClickable { onOpen(hit.path) }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("${hit.path}:${hit.line}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(hit.text, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else items(entries, key = { it.first.path }) { (e, depth) ->
                Box {
                    Row(Modifier.fillMaxWidth().combinedClickable(
                        onClick = { if (e.isDirectory) expanded = if (e.path in expanded) expanded - e.path else expanded + e.path else onOpen(e.path) },
                        onLongClick = { menuFor = e.path }).padding(start = (8 + depth * 14).dp, top = 6.dp, bottom = 6.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (e.isDirectory) (if (e.path in expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder) else Icons.Outlined.Description, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(e.path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(menuFor == e.path, { menuFor = null }) {
                        if (e.isDirectory) {
                            DropdownMenuItem(text = { Text("New file here") }, onClick = { menuFor = null; dialog = "file" to e.path + "/" })
                            DropdownMenuItem(text = { Text("New folder here") }, onClick = { menuFor = null; dialog = "folder" to e.path + "/" })
                        }
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; dialog = "rename" to e.path })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menuFor = null; dialog = "delete" to e.path })
                    }
                }
            }
        }
    }
    dialog?.let { (kind, path) ->
        var text by remember(kind, path) { mutableStateOf(path) }
        AlertDialog(onDismissRequest = { dialog = null }, title = { Text(when (kind) { "file" -> "New file"; "folder" -> "New folder"; "rename" -> "Rename"; else -> "Delete $path?" }) },
            text = { if (kind != "delete") OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Path in project") }) else Text("This cannot be undone.") },
            confirmButton = { TextButton({
                runCatching {
                    when (kind) {
                        "file" -> { require(!p.fs.exists(text)) { "$text already exists." }; p.fs.write(text, "") }
                        "folder" -> p.fs.mkdirs(text)
                        "rename" -> p.fs.rename(path, text)
                        else -> p.fs.delete(path)
                    }
                }.fold({ dialog = null; onChanged(); if (kind == "file") onOpen(text) }, { onStatus((it.message ?: "Failed") to true); dialog = null })
            }) { Text(if (kind == "delete") "Delete" else "OK") } },
            dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } })
    }
}
