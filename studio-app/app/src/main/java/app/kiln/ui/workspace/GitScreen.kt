package app.kiln.ui.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.nav.Destination
import app.kiln.core.settings.Settings
import app.kiln.git.GitCommitInfo
import app.kiln.git.GitSummary
import app.kiln.ui.screens.EmptyNote
import app.kiln.ui.screens.Panel
import app.kiln.ui.theme.MonoStyle
import app.kiln.workspace.Project
import kotlinx.coroutines.launch

@Composable
fun GitScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader("Git", app)
        WithProject(app, { onNavigate(Destination.Projects) }) { p -> key(p.name) { GitPanel(app, p) } }
    }
}

@Composable
private fun GitPanel(app: KilnApp, p: Project) {
    val scope = rememberCoroutineScope()
    var isGit by remember { mutableStateOf(p.isGit) }
    var summary by remember { mutableStateOf<GitSummary?>(null) }
    var log by remember { mutableStateOf<List<GitCommitInfo>>(emptyList()) }
    var branches by remember { mutableStateOf<List<String>>(emptyList()) }
    var diff by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var showRemote by remember { mutableStateOf(false) }
    var newBranch by remember { mutableStateOf("") }
    val settings by app.settings.collectAsState()

    fun act(label: String, block: suspend () -> String?) {
        busy = true
        scope.launch {
            status = runCatching { block() }.fold({ (it ?: "$label done.") to false }, { (it.message ?: it.javaClass.simpleName) to true })
            busy = false; reload++
        }
    }

    LaunchedEffect(reload, isGit) {
        if (!isGit) return@LaunchedEffect
        runCatching {
            summary = app.git.summary(p); log = app.git.log(p); branches = app.git.branches(p)
        }.onFailure { status = (it.message ?: "Git error") to true }
    }

    if (!isGit) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EmptyNote("${p.name} is not a Git repository.")
            Button({ act("Init") { app.git.init(p); isGit = true; "Initialised an empty repository (branch main)." } }) { Text("Initialise repository") }
            status?.let { StatusLine(it.first, it.second) }
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        status?.let { StatusLine(it.first, it.second) }
        val s = summary
        Panel("Repository", trailing = {
            Row {
                TextButton(enabled = !busy, onClick = { act("Pull") { app.git.pull(p) { status = it to false } } }) { Text("Pull") }
                TextButton(enabled = !busy, onClick = { act("Push") { app.git.push(p) { status = it to false } } }) { Text("Push") }
                TextButton({ showRemote = true }) { Text("Remote") }
            }
        }) {
            if (s != null) {
                Text("Branch ${s.branch}" + (if (s.ahead + s.behind > 0) " · ${s.ahead} ahead, ${s.behind} behind" else ""), style = MaterialTheme.typography.bodyLarge)
                s.remotes.forEach { Text(it, style = MonoStyle) }
                if (s.remotes.isEmpty()) EmptyNote("No remote. Add one to push.")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                var open by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton({ open = true }) { Text("Switch branch") }
                    DropdownMenu(open, { open = false }) {
                        branches.forEach { b -> DropdownMenuItem(text = { Text(b) }, onClick = { open = false; act("Checkout") { app.git.checkout(p, b, false); "Switched to $b." } }) }
                    }
                }
                OutlinedTextField(newBranch, { newBranch = it.trim() }, placeholder = { Text("new branch") }, singleLine = true, modifier = Modifier.width(180.dp))
                TextButton(enabled = newBranch.isNotEmpty(), onClick = { val b = newBranch; newBranch = ""; act("Branch") { app.git.checkout(p, b, true); "Created and switched to $b." } }) { Text("Create") }
            }
        }
        Panel("Changes (${s?.changes?.size ?: 0})", trailing = { TextButton({ scope.launch { diff = runCatching { app.git.diff(p) }.getOrElse { it.message } } }) { Text("Show diff") } }) {
            if (s?.changes.isNullOrEmpty()) EmptyNote("Working tree clean.")
            s?.changes?.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { scope.launch { diff = runCatching { app.git.diff(p, c.path) }.getOrElse { it.message } } },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(c.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(80.dp))
                    Text(c.path, style = MonoStyle, modifier = Modifier.weight(1f))
                    if (c.kind == "modified" || c.kind == "deleted") TextButton({ act("Discard") { app.git.discard(p, c.path); "Restored ${c.path}." } }) { Text("Discard") }
                }
            }
            OutlinedTextField(message, { message = it }, label = { Text("Commit message") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Text("Author: ${settings[Settings.gitName]} <${settings[Settings.gitEmail]}> (Settings › Agent)", style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy && message.isNotBlank() && !s?.changes.isNullOrEmpty(), onClick = {
                val m = message
                act("Commit") { val id = app.git.commitAll(p, m, settings[Settings.gitName], settings[Settings.gitEmail]); message = ""; "Committed $id." }
            }) { Text("Commit all changes") }
        }
        diff?.let { d ->
            Panel("Diff", trailing = { TextButton({ diff = null }) { Text("Close") } }) { UnifiedDiffText(d) }
        }
        Panel("History") {
            if (log.isEmpty()) EmptyNote("No commits yet.")
            log.forEach { c ->
                Row {
                    Text(c.id, style = MonoStyle, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(80.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.message.lineSequence().first(), style = MaterialTheme.typography.bodyMedium)
                        Text("${c.author} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(c.time))}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showRemote) {
        val existing = summary?.remotes?.firstOrNull()?.substringAfter(' ')
        var url by remember { mutableStateOf(existing ?: "https://") }
        var token by remember { mutableStateOf("") }
        val host = runCatching { java.net.URI(url).host }.getOrNull()
        AlertDialog(onDismissRequest = { showRemote = false }, title = { Text("Remote and access token") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it.trim() }, label = { Text("origin (HTTPS)") }, singleLine = true, enabled = existing == null)
                OutlinedTextField(token, { token = it }, label = { Text(if (host != null && app.git.hasToken(host)) "Token for $host (saved; enter to replace)" else "Token for ${host ?: "host"}") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                Text("Tokens are encrypted with the Android Keystore and sent only to their host.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            TextButton({
                showRemote = false
                act("Remote") {
                    if (existing == null) app.git.addRemote(p, url)
                    if (token.isNotBlank() && host != null) app.git.setToken(host, token)
                    "Remote saved."
                }
            }) { Text("Save") }
        }, dismissButton = {
            Row {
                if (host != null && app.git.hasToken(host)) TextButton({ app.git.setToken(host, null); showRemote = false; status = "Removed the token for $host." to false }) { Text("Forget token") }
                TextButton({ showRemote = false }) { Text("Cancel") }
            }
        })
    }
}
