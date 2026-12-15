package app.kiln.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.agent.ActionState
import app.kiln.agent.AgentStep
import app.kiln.agent.RunStatus
import app.kiln.core.agent.AgentPermission
import app.kiln.core.chat.ProcessingLocation
import app.kiln.core.agent.ToolRisk
import app.kiln.core.nav.Destination
import app.kiln.core.settings.Settings
import app.kiln.core.workspace.LineDiff
import app.kiln.inference.ModelTarget
import app.kiln.ui.components.MarkdownText
import app.kiln.ui.screens.EmptyNote
import app.kiln.ui.screens.LocationBadge
import app.kiln.ui.theme.MonoStyle
import kotlinx.coroutines.launch

@Composable
fun AgentScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsState()
    val run by app.agent.run.collectAsState()
    var targets by remember { mutableStateOf<List<ModelTarget>>(emptyList()) }
    val installed by app.models.installed.collectAsState()
    LaunchedEffect(installed) { targets = runCatching { app.gateway.targets() }.getOrDefault(emptyList()) }
    val chosenRef = settings[Settings.agentModel].ifBlank { null }
    val chosen = targets.firstOrNull { it.ref == chosenRef } ?: targets.firstOrNull { it.location == ProcessingLocation.Local } ?: targets.firstOrNull()

    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader("Coding Agent", app) {
            var open by remember { mutableStateOf(false) }
            Box {
                OutlinedButton({ open = true }, enabled = targets.isNotEmpty()) { Text(chosen?.label ?: "No model", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)); Icon(Icons.Outlined.ArrowDropDown, null) }
                DropdownMenu(open, { open = false }) {
                    targets.forEach { t -> DropdownMenuItem(text = { Text("${t.label} (${t.location.label})") }, onClick = { open = false; scope.launch { app.settingsRepo.set(Settings.agentModel, t.ref) } }) }
                }
            }
        }
        WithProject(app, { onNavigate(Destination.Projects) }) { p ->
            val r = run?.takeIf { it.project == p.name }
            val listState = rememberLazyListState()
            LaunchedEffect(r?.steps?.size, r?.streaming?.length) { r?.let { listState.scrollToItem((it.steps.size + 1).coerceAtLeast(0)) } }
            var input by remember { mutableStateOf("") }
            val busy = app.agent.isActive && r?.status != RunStatus.Finished
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Permission: ${AgentPermission.of(settings[Settings.agentPermission]).label}" +
                        (if (settings[Settings.agentTrustCommands]) " · commands trusted" else "") + " · step limit ${settings[Settings.agentMaxSteps]}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    chosen?.let { LocationBadge(it.location, "") }
                    if (r != null && r.backups.isNotEmpty() && !busy) TextButton({ app.agent.undoRun() }) { Text("Undo changes (${r.backups.size})") }
                    if (r != null && !busy) TextButton({ app.agent.clear() }) { Text("New task") }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (r == null) item {
                        EmptyNote("Describe a change, for example \"Add a function that reverses a string to src/Main.kt and call it from main\". " +
                            "The agent reads and edits files in ${p.name} through tools; you approve what the permission mode does not allow. Every run is logged to .kiln/agent-log.md.")
                    }
                    r?.steps?.let { steps -> itemsIndexed(steps) { i, s -> StepView(s, isLastAction = i == steps.indexOfLast { it is AgentStep.Action }, onDecide = { app.agent.approve(it) }) } }
                    if (r != null && r.streaming.isNotEmpty()) item {
                        Text(AgentPreview(r.streaming), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r?.status == RunStatus.Thinking) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(input, { input = it }, modifier = Modifier.weight(1f).heightIn(min = 52.dp, max = 200.dp),
                        placeholder = { Text(if (r == null) "What should the agent do in ${p.name}?" else "Follow-up instruction") }, maxLines = 6)
                    if (busy) Button({ app.agent.stop() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Stop") }
                    else Button(enabled = input.isNotBlank() && chosen != null, onClick = {
                        val t = input; input = ""
                        app.agent.start(p, chosen?.ref, t, continueRun = r != null && r.status != RunStatus.Failed)
                    }) { Text(if (r == null) "Start" else "Send") }
                }
            }
        }
    }
}

/** While streaming, hide the half-written tool JSON and show what the model is saying. */
private fun AgentPreview(text: String): String {
    val i = text.indexOf("```")
    return if (i >= 0) text.substring(0, i).trim().ifEmpty { "Preparing an action…" } + if (i > 0) "\n(preparing an action…)" else "" else text
}

@Composable
private fun StepView(s: AgentStep, isLastAction: Boolean, onDecide: (Boolean) -> Unit) {
    when (s) {
        is AgentStep.Task -> Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(s.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(12.dp))
        }
        is AgentStep.Thought -> Text(s.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        is AgentStep.Answer -> MarkdownText(s.text)
        is AgentStep.Problem -> Text(s.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        is AgentStep.Action -> {
            var expanded by remember { mutableStateOf(s.state == ActionState.Waiting) }
            LaunchedEffect(s.state) { if (s.state == ActionState.Waiting) expanded = true }
            OutlinedCard(border = BorderStroke(1.dp, if (s.state == ActionState.Waiting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.summary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(stateLabel(s.state), style = MaterialTheme.typography.labelSmall,
                            color = when (s.state) { ActionState.Failed, ActionState.Declined -> MaterialTheme.colorScheme.error; ActionState.Waiting -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurfaceVariant })
                        TextButton({ expanded = !expanded }) { Text(if (expanded) "Less" else "More") }
                    }
                    Text(s.risk.label, style = MaterialTheme.typography.labelSmall, color = if (s.risk == ToolRisk.Read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary)
                    if (expanded) {
                        s.preview?.let { DiffView(LineDiff.hunks(it), maxLines = 300) }
                        if (s.call.tool == "run_command") Text("$ ${s.call.args["command"]}", style = MonoStyle)
                        s.output?.let { Text(it.take(4000), style = MonoStyle, maxLines = 40, overflow = TextOverflow.Ellipsis) }
                    }
                    if (s.state == ActionState.Waiting && isLastAction) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ onDecide(true) }) { Text("Approve") }
                        OutlinedButton({ onDecide(false) }) { Text("Decline") }
                    }
                }
            }
        }
    }
}

private fun stateLabel(s: ActionState) = when (s) {
    ActionState.Waiting -> "Needs your approval"
    ActionState.Approved -> "Approved, running"
    ActionState.AutoApproved -> "Allowed by mode"
    ActionState.Declined -> "Declined"
    ActionState.Done -> "Done"
    ActionState.Failed -> "Failed"
}
