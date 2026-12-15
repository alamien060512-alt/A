package app.kiln.ui.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.nav.Destination
import app.kiln.ui.screens.EmptyNote
import app.kiln.workspace.Project
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ProjectsScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    val scope = rememberCoroutineScope()
    val projects by app.projects.projects.collectAsState()
    val current by app.projects.current.collectAsState()
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // "new", "clone", "import"
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    var exportTarget by remember { mutableStateOf<Project?>(null) }
    var confirmDelete by remember { mutableStateOf<Project?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) { pendingImport = uri; dialog = "import" } }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val p = exportTarget
        if (uri != null && p != null) scope.launch {
            status = runCatching { app.projects.exportTo(p, uri) }.fold({ "Exported ${p.name}." to false }, { (it.message ?: "Export failed") to true })
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Projects", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { importLauncher.launch(null) }) { Text("Import folder") }
            OutlinedButton(onClick = { dialog = "clone" }) { Text("Clone") }
            Button(onClick = { dialog = "new" }) { Text("New") }
        }
        status?.let { StatusLine(it.first, it.second) }
        Text("Projects live in Kiln's private storage (${app.projects.base.path}). The agent, editor and terminal can only reach files inside the selected project.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        if (projects.isEmpty()) Box(Modifier.padding(16.dp)) { EmptyNote("No projects yet.") }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(projects, key = { it.name }) { p ->
                val selected = p.name == current
                OutlinedCard(Modifier.fillMaxWidth().clickable { app.projects.current.value = p.name },
                    colors = CardDefaults.outlinedCardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (p.isGit) AssistChip(onClick = {}, label = { Text("Git") })
                        }
                        val count = remember(p.name, projects) { p.dir.walkTopDown().onEnter { it.name != ".git" }.count { it.isFile } }
                        Text("$count files", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton({ app.projects.current.value = p.name; onNavigate(Destination.Editor) }) { Text("Edit") }
                            TextButton({ app.projects.current.value = p.name; onNavigate(Destination.Agent) }) { Text("Agent") }
                            TextButton({ app.projects.current.value = p.name; onNavigate(Destination.Terminal) }) { Text("Terminal") }
                            TextButton({ app.projects.current.value = p.name; onNavigate(Destination.Git) }) { Text("Git") }
                            Spacer(Modifier.weight(1f))
                            TextButton({ exportTarget = p; exportLauncher.launch(null) }) { Text("Export") }
                            TextButton({ confirmDelete = p }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }

    when (dialog) {
        "new" -> {
            var name by remember { mutableStateOf("") }
            var template by remember { mutableStateOf("empty") }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("New project") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it; err = null }, label = { Text("Name") }, singleLine = true, isError = err != null,
                        supportingText = err?.let { { Text(it) } })
                    listOf("empty" to "Empty", "kotlin" to "Kotlin", "python" to "Python", "web" to "Web (HTML/CSS/JS)").forEach { (id, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { template = id }) {
                            RadioButton(template == id, { template = id }); Text(label)
                        }
                    }
                }
            }, confirmButton = {
                TextButton({ runCatching { app.projects.create(name, template) }.fold({ app.projects.current.value = it.name; dialog = null }, { err = it.message }) }) { Text("Create") }
            }, dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } })
        }
        "import" -> {
            var name by remember { mutableStateOf(pendingImport?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "imported") }
            var busy by remember { mutableStateOf(false) }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(onDismissRequest = { if (!busy) dialog = null }, title = { Text("Import folder") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The folder is copied into Kiln. build, .gradle and node_modules folders are skipped.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(name, { name = it; err = null }, label = { Text("Project name") }, singleLine = true, isError = err != null, supportingText = err?.let { { Text(it) } })
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }, confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val uri = pendingImport ?: return@TextButton
                    busy = true
                    scope.launch {
                        runCatching { app.projects.importTree(uri, name) }.fold({ app.projects.current.value = it.name; dialog = null; status = "Imported ${it.name}." to false }, { err = it.message })
                        busy = false
                    }
                }) { Text("Import") }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { dialog = null }) { Text("Cancel") } })
        }
        "clone" -> {
            var url by remember { mutableStateOf("https://") }
            var name by remember { mutableStateOf("") }
            var token by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var progress by remember { mutableStateOf("") }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(onDismissRequest = { if (!busy) dialog = null }, title = { Text("Clone repository") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(url, { url = it.trim(); if (name.isEmpty() || name == guessName(url)) name = guessName(it) }, label = { Text("HTTPS URL") }, singleLine = true)
                    OutlinedTextField(name, { name = it }, label = { Text("Project name") }, singleLine = true)
                    OutlinedTextField(token, { token = it }, label = { Text("Access token (private repos, optional)") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    Text("A token is stored encrypted for this host and sent only to it.", style = MaterialTheme.typography.bodySmall)
                    if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(progress, style = MaterialTheme.typography.bodySmall) }
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true; err = null
                    scope.launch {
                        runCatching {
                            val n = app.projects.validName(name)
                            if (token.isNotBlank()) app.git.setToken(java.net.URI(url).host, token)
                            val dir = File(app.projects.base, n)
                            try { app.git.clone(url, dir) { progress = it } } catch (e: Exception) { dir.deleteRecursively(); throw e }
                            app.projects.refresh(); n
                        }.fold({ app.projects.current.value = it; dialog = null; status = "Cloned into $it." to false }, { err = it.message ?: it.javaClass.simpleName })
                        busy = false
                    }
                }) { Text("Clone") }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { dialog = null }) { Text("Cancel") } })
        }
    }

    confirmDelete?.let { p ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Delete ${p.name}?") },
            text = { Text("All files in this project, including its Git history, are removed from the device. This cannot be undone.") },
            confirmButton = { TextButton({ app.projects.delete(p); confirmDelete = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } })
    }
}

private fun guessName(url: String) = url.trimEnd('/').substringAfterLast('/').removeSuffix(".git").filter { it.isLetterOrDigit() || it in "._- " }.take(64)
