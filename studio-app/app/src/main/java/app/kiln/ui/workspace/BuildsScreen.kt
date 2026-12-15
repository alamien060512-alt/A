package app.kiln.ui.workspace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.build.BuildTask
import app.kiln.core.nav.Destination
import app.kiln.ui.screens.Panel
import app.kiln.ui.theme.MonoStyle

@Composable
fun BuildsScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader("Build Manager", app)
        WithProject(app, { onNavigate(Destination.Projects) }) { p ->
            val run by app.builds.current.collectAsState()
            var tasks by remember(p.name) { mutableStateOf(app.builds.tasks(p)) }
            var tools by remember(p.name) { mutableStateOf<Map<String, Boolean>?>(null) }
            var history by remember(p.name, run?.logFile) { mutableStateOf(app.builds.history(p)) }
            var viewing by remember(p.name) { mutableStateOf<String?>(null) }
            var newName by remember { mutableStateOf("") }
            var newCmd by remember { mutableStateOf("") }
            LaunchedEffect(p.name) { tools = runCatching { app.builds.toolchain(p) }.getOrNull() }
            fun save(t: List<BuildTask>) { tasks = t; app.builds.saveTasks(p, t) }
            val r = run?.takeIf { it.project == p.name }

            Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.widthIn(max = 380.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Panel("Tasks") {
                        if (tasks.isEmpty()) Text("No tasks yet. Add one, or start from a suggestion.", style = MaterialTheme.typography.bodySmall)
                        tasks.forEachIndexed { i, t ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.name)
                                    Text(t.command, style = MonoStyle, maxLines = 1)
                                }
                                Button({ viewing = null; app.builds.run(p, t) }, enabled = !app.builds.isRunning && r?.running != true) { Text("Run") }
                                IconButton({ save(tasks.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Outlined.Close, "Remove ${t.name}") }
                            }
                        }
                        OutlinedTextField(newName, { newName = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                        OutlinedTextField(newCmd, { newCmd = it }, Modifier.fillMaxWidth(), label = { Text("Command") }, singleLine = true, textStyle = MonoStyle)
                        OutlinedButton({ save(tasks + BuildTask(newName.trim(), newCmd.trim())); newName = ""; newCmd = "" },
                            enabled = newName.isNotBlank() && newCmd.isNotBlank()) { Text("Add task") }
                    }
                    val sugg = remember(p.name, tasks) { app.builds.suggestions(p).filter { s -> tasks.none { it.command == s.command } } }
                    if (sugg.isNotEmpty()) Panel("Suggestions from project files") {
                        sugg.forEach { s ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${s.name}: ", style = MaterialTheme.typography.bodyMedium)
                                Text(s.command, style = MonoStyle, modifier = Modifier.weight(1f))
                                TextButton({ save(tasks + s) }) { Text("Add") }
                            }
                        }
                    }
                    Panel("Tools on this device") {
                        val t = tools
                        if (t == null) Text("Checking…", style = MaterialTheme.typography.bodySmall)
                        else {
                            Text(t.entries.joinToString("  ") { (k, v) -> if (v) "✓ $k" else "✗ $k" }, style = MonoStyle)
                            Text("Commands run with Android's shell and only the tools installed for it. Android has no JDK, Python or Node by default; " +
                                "missing tools fail with \"not found\".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (history.isNotEmpty()) Panel("History") {
                        history.take(20).forEach { f ->
                            Text(f.name, style = MonoStyle, modifier = Modifier.fillMaxWidth().clickable { viewing = f.readText() }.padding(vertical = 2.dp))
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val shown = viewing
                    if (shown != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Saved log", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f)); TextButton({ viewing = null }) { Text("Close") }
                        }
                        LogView(shown)
                    } else if (r != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${r.task.name} — ${r.status}", style = MaterialTheme.typography.titleSmall,
                                color = when { r.running -> MaterialTheme.colorScheme.onSurface; r.ok -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.error })
                            r.finishedAt?.let { Text("${(it - r.startedAt) / 1000}s", style = MaterialTheme.typography.bodySmall) }
                            Spacer(Modifier.weight(1f))
                            if (r.running) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); OutlinedButton({ app.builds.stop() }) { Text("Stop") } }
                        }
                        LogView("$ ${r.task.command}\n${r.output}")
                    } else Text("Run a task to see its output here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.LogView(text: String) {
    val v = rememberScrollState()
    LaunchedEffect(text.length) { v.scrollTo(v.maxValue) }
    Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        SelectionContainer { Text(text.takeLast(120_000), style = MonoStyle, modifier = Modifier.verticalScroll(v).horizontalScroll(rememberScrollState()).padding(8.dp)) }
    }
}
