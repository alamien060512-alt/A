package app.kiln.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.workspace.DiffLine
import app.kiln.ui.screens.EmptyNote
import app.kiln.ui.theme.MonoStyle
import app.kiln.workspace.Project

/** Header row shared by the workspace screens: title, project picker, actions. */
@Composable
fun WorkspaceHeader(title: String, app: KilnApp, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        ProjectPicker(app)
        Spacer(Modifier.weight(1f))
        actions()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
fun ProjectPicker(app: KilnApp) {
    val projects by app.projects.projects.collectAsState()
    val current by app.projects.current.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(projects) { if (current == null || projects.none { it.name == current }) app.projects.current.value = projects.firstOrNull()?.name }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = projects.isNotEmpty()) {
            Text(current ?: "No project")
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            projects.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { open = false; app.projects.current.value = p.name }) }
        }
    }
}

/** Runs [content] with the current project, or explains how to get one. */
@Composable
fun WithProject(app: KilnApp, onOpenProjects: () -> Unit, content: @Composable (Project) -> Unit) {
    val projects by app.projects.projects.collectAsState()
    val current by app.projects.current.collectAsState()
    val p = projects.firstOrNull { it.name == current }
    if (p == null) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyNote("No project yet. Create one, import a folder, or clone a Git repository.")
            OutlinedButton(onClick = onOpenProjects) { Text("Open Project Explorer") }
        }
    } else content(p)
}

val AddedBg @Composable get() = Color(0xFF2E7D32).copy(alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.30f else 0.14f)
val RemovedBg @Composable get() = Color(0xFFC62828).copy(alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.30f else 0.12f)
private fun Color.luminance() = 0.299f * red + 0.587f * green + 0.114f * blue

/** Unified diff view; null entries are collapsed unchanged runs. */
@Composable
fun DiffView(lines: List<DiffLine?>, modifier: Modifier = Modifier, maxLines: Int = 400) {
    Column(modifier.horizontalScroll(rememberScrollState())) {
        lines.take(maxLines).forEach { l ->
            if (l == null) Text("   ⋯", style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Row(Modifier.background(when (l.op) { '+' -> AddedBg; '-' -> RemovedBg; else -> Color.Transparent })) {
                Text((l.oldLine?.toString() ?: "").padStart(4) + " " + (l.newLine?.toString() ?: "").padStart(4) + " ", style = MonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${l.op} ${l.text}", style = MonoStyle, fontWeight = if (l.op == ' ') FontWeight.Normal else FontWeight.Medium)
            }
        }
        if (lines.size > maxLines) Text("… ${lines.size - maxLines} more lines", style = MonoStyle)
    }
}

/** Colours a raw `git diff` text. */
@Composable
fun UnifiedDiffText(text: String, modifier: Modifier = Modifier) {
    Column(modifier.horizontalScroll(rememberScrollState())) {
        text.lineSequence().take(3000).forEach { line ->
            val bg = when {
                line.startsWith("+++") || line.startsWith("---") -> Color.Transparent
                line.startsWith("+") -> AddedBg
                line.startsWith("-") -> RemovedBg
                else -> Color.Transparent
            }
            Text(line.ifEmpty { " " }, style = MonoStyle, modifier = Modifier.background(bg),
                color = if (line.startsWith("@@") || line.startsWith("diff ")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** A short message line for results and errors from workspace actions. */
@Composable
fun StatusLine(text: String?, error: Boolean = false) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}
