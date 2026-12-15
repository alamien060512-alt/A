package app.kiln.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.automation.AutomationTask
import app.kiln.core.chat.ProcessingLocation
import app.kiln.inference.ModelTarget
import app.kiln.mcp.McpServer
import app.kiln.mcp.McpStatus
import app.kiln.mcp.McpTool
import app.kiln.ui.components.MarkdownText
import app.kiln.ui.theme.MonoStyle
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
private fun ScreenColumn(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Column(Modifier.widthIn(max = 1000.dp).fillMaxWidth().align(Alignment.TopCenter), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

// ---------------------------------------------------------------- MCP

@Composable
fun McpScreen(app: KilnApp) {
    val scope = rememberCoroutineScope()
    val servers by app.mcp.servers.collectAsState()
    val status by app.mcp.status.collectAsState()
    var editing by remember { mutableStateOf<McpServer?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(servers.size) { servers.filter { it.enabled && status[it.id] == null }.forEach { scope.launch { app.mcp.refresh(it) } } }

    ScreenColumn("MCP Servers") {
        Text("Connect Model Context Protocol servers (Streamable HTTP). Their tools are offered to the Coding Agent; every MCP call is shown " +
            "and waits for your approval. A server counts as LAN or cloud, so Settings › Network decides if it may be contacted.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ adding = true }) { Text("Add server") }
        if (servers.isEmpty()) EmptyNote("No MCP servers yet.")
        servers.forEach { s ->
            val st = status[s.id] ?: McpStatus.Idle
            Panel(s.name, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(s.enabled, { app.mcp.setEnabled(s, it) })
                    TextButton({ scope.launch { app.mcp.refresh(s) } }, enabled = s.enabled && st !is McpStatus.Connecting) { Text("Reconnect") }
                    TextButton({ editing = s }) { Text("Edit") }
                }
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LocationBadge(s.location, s.location.label)
                    Text(s.url, style = MonoStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (app.mcp.hasToken(s)) Text("· token saved", style = MaterialTheme.typography.bodySmall)
                }
                when (st) {
                    McpStatus.Idle -> Text("Not connected.", style = MaterialTheme.typography.bodySmall)
                    McpStatus.Connecting -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is McpStatus.Failed -> Text(st.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    is McpStatus.Ready -> {
                        Text("Connected to ${st.serverName} · ${st.tools.size} tools", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        st.tools.forEach { t -> ToolRow(app, s, t) }
                    }
                }
            }
        }
    }
    if (adding || editing != null) ServerDialog(app, editing) { adding = false; editing = null }
}

@Composable
private fun ToolRow(app: KilnApp, s: McpServer, t: McpTool) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var args by remember { mutableStateOf("{}") }
    var result by remember { mutableStateOf<String?>(null) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.name, style = MonoStyle)
                if (t.description.isNotBlank()) Text(t.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TextButton({ open = !open }) { Text(if (open) "Hide" else "Try") }
        }
        if (open) {
            Text("Arguments (JSON object). Schema: ${t.schema.optJSONObject("properties")?.keys()?.asSequence()?.joinToString().orEmpty()}", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(args, { args = it }, Modifier.fillMaxWidth(), textStyle = MonoStyle, minLines = 2)
            Button({
                result = "Calling…"
                scope.launch {
                    result = runCatching {
                        val o = org.json.JSONObject(args)
                        app.mcp.callTool(s, t, o.keys().asSequence().associateWith { o.get(it).toString() })
                    }.getOrElse { "Error: ${it.message}" }
                }
            }) { Text("Call") }
            result?.let { SelectionContainer { Text(it.take(8000), style = MonoStyle) } }
        }
    }
}

@Composable
private fun ServerDialog(app: KilnApp, existing: McpServer?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember { mutableStateOf(existing?.url.orEmpty()) }
    var lan by remember { mutableStateOf(existing?.location == ProcessingLocation.Lan) }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (existing == null) "Add MCP server" else "Edit ${existing.name}") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
            OutlinedTextField(url, { url = it }, label = { Text("URL, e.g. https://host/mcp") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(lan, { lan = true }, label = { Text("LAN (my network)") }); Spacer(Modifier.width(8.dp))
                FilterChip(!lan, { lan = false }, label = { Text("Cloud") })
            }
            OutlinedTextField(token, { token = it }, label = { Text(if (existing != null && app.mcp.hasToken(existing)) "Token (saved; leave blank to keep)" else "Bearer token (optional)") },
                singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Text("Tokens are encrypted with the Android Keystore.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({
            runCatching { app.mcp.save(existing, name, url, if (lan) ProcessingLocation.Lan else ProcessingLocation.Cloud, token.ifBlank { null }) }
                .fold({ s -> scope.launch { app.mcp.refresh(s) }; onDismiss() }, { error = it.message })
        }, enabled = url.isNotBlank()) { Text("Save") }
    }, dismissButton = {
        Row {
            if (existing != null) TextButton({ app.mcp.delete(existing); onDismiss() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            TextButton(onDismiss) { Text("Cancel") }
        }
    })
}

// ---------------------------------------------------------------- Automation

@Composable
fun AutomationScreen(app: KilnApp) {
    val tasks by app.automation.tasks.collectAsState()
    val running by app.automation.running.collectAsState()
    val version by app.automation.resultsVersion.collectAsState()
    var editing by remember { mutableStateOf<AutomationTask?>(null) }
    var targets by remember { mutableStateOf<List<ModelTarget>>(emptyList()) }
    val installed by app.models.installed.collectAsState()
    LaunchedEffect(installed) { targets = runCatching { app.gateway.targets() }.getOrDefault(emptyList()) }

    ScreenColumn("Automation") {
        Text("Saved prompts that run on a schedule or on demand, e.g. a morning summary or a daily idea list. They use the same models and " +
            "Network rules as chat. Android decides the exact run time (battery saving); the minimum interval is 15 minutes. " +
            "Use {date} and {time} in a prompt.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ editing = AutomationTask(app.automation.newId(), "", "", "", 24 * 60, requireCharging = true, enabled = true) }) { Text("New automation") }
        if (tasks.isEmpty()) EmptyNote("No automations yet.")
        tasks.forEach { t ->
            val results = remember(t.id, version) { app.automation.results(t.id) }
            val model = targets.firstOrNull { it.ref == t.modelRef }?.label ?: if (t.modelRef.isBlank()) "first local model" else "missing model"
            Panel(t.name, trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (t.id in running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    TextButton({ app.automation.runNow(t) }, enabled = t.id !in running) { Text("Run now") }
                    TextButton({ editing = t }) { Text("Edit") }
                }
            }) {
                Text("${schedule(t)} · $model", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.prompt, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                results.firstOrNull()?.let { r ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Last run ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.at))} · ${r.ms / 1000}s",
                        style = MaterialTheme.typography.labelMedium)
                    if (r.error != null) Text(r.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else MarkdownText(r.output.take(6000))
                }
                if (results.size > 1) Text("${results.size} results kept on this device.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    editing?.let { t -> AutomationDialog(app, t, targets, isNew = tasks.none { it.id == t.id }) { editing = null } }
}

private fun schedule(t: AutomationTask) = when {
    !t.enabled -> "Paused"
    t.intervalMinutes <= 0 -> "On demand"
    t.intervalMinutes % 1440 == 0 -> "Every ${t.intervalMinutes / 1440} day(s)"
    t.intervalMinutes % 60 == 0 -> "Every ${t.intervalMinutes / 60} hour(s)"
    else -> "Every ${t.intervalMinutes} minutes"
} + if (t.requireCharging && t.enabled && t.intervalMinutes > 0) " while charging" else ""

@Composable
private fun AutomationDialog(app: KilnApp, initial: AutomationTask, targets: List<ModelTarget>, isNew: Boolean, onDismiss: () -> Unit) {
    var t by remember { mutableStateOf(initial) }
    var modelOpen by remember { mutableStateOf(false) }
    val intervals = listOf(0 to "On demand", 60 to "Hourly", 360 to "Every 6 h", 1440 to "Daily", 10080 to "Weekly")
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (isNew) "New automation" else "Edit automation") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
            OutlinedTextField(t.name, { t = t.copy(name = it) }, label = { Text("Name") }, singleLine = true)
            OutlinedTextField(t.prompt, { t = t.copy(prompt = it) }, label = { Text("Prompt") }, minLines = 3, maxLines = 8)
            Box {
                OutlinedButton({ modelOpen = true }) {
                    Text(targets.firstOrNull { it.ref == t.modelRef }?.let { "${it.label} (${it.location.label})" } ?: "First local model", maxLines = 1)
                    Icon(Icons.Outlined.ArrowDropDown, null)
                }
                DropdownMenu(modelOpen, { modelOpen = false }) {
                    DropdownMenuItem({ Text("First local model") }, { t = t.copy(modelRef = ""); modelOpen = false })
                    targets.forEach { m -> DropdownMenuItem({ Text("${m.label} (${m.location.label})") }, { t = t.copy(modelRef = m.ref); modelOpen = false }) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                intervals.forEach { (m, l) -> FilterChip(t.intervalMinutes == m, { t = t.copy(intervalMinutes = m) }, label = { Text(l) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(t.requireCharging, { t = t.copy(requireCharging = it) }); Text("Only while charging") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(t.notify, { t = t.copy(notify = it) }); Text("Notify when done") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(t.enabled, { t = t.copy(enabled = it) }); Text("Enabled") }
        }
    }, confirmButton = {
        TextButton({ app.automation.save(t.copy(name = t.name.trim().ifBlank { "Automation" })); onDismiss() }, enabled = t.prompt.isNotBlank()) { Text("Save") }
    }, dismissButton = {
        Row {
            if (!isNew) TextButton({ app.automation.delete(initial); onDismiss() }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            TextButton(onDismiss) { Text("Cancel") }
        }
    })
}
