package app.kiln.ui.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.nav.Destination
import app.kiln.ui.theme.MonoStyle

@Composable
fun TerminalScreen(app: KilnApp, onNavigate: (Destination) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        WorkspaceHeader("Terminal", app)
        WithProject(app, { onNavigate(Destination.Projects) }) { p ->
            val shell = remember(p.name) { app.shell(p).also { it.start() } }
            val out by shell.output.collectAsState()
            val running by shell.running.collectAsState()
            var line by remember { mutableStateOf("") }
            val history = remember(p.name) { mutableStateListOf<String>() }
            var hIndex by remember { mutableIntStateOf(-1) }
            val scroll = rememberScrollState()
            LaunchedEffect(out.length) { scroll.scrollTo(scroll.maxValue) }
            fun submit() {
                if (line.isBlank()) return
                history.add(line); hIndex = -1
                shell.send(line); line = ""
            }
            Column(Modifier.fillMaxSize()) {
                Text("Runs Android's shell (toybox) as Kiln's app user inside ${p.name}. No root; installed tools are limited to what Android ships.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                Surface(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.small) {
                    SelectionContainer {
                        Box(Modifier.fillMaxSize().verticalScroll(scroll).horizontalScroll(rememberScrollState()).padding(8.dp)) {
                            Text(out, style = MonoStyle)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(line, { line = it }, modifier = Modifier.weight(1f), singleLine = true, textStyle = MonoStyle,
                        placeholder = { Text("command") }, prefix = { Text("$ ", style = MonoStyle) },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }))
                    OutlinedButton({ if (history.isNotEmpty()) { hIndex = if (hIndex < 0) history.lastIndex else (hIndex - 1).coerceAtLeast(0); line = history[hIndex] } }) { Text("↑") }
                    OutlinedButton({ shell.interrupt() }) { Text("Ctrl-C") }
                    OutlinedButton({ shell.clear() }) { Text("Clear") }
                    if (!running) Button({ shell.start() }) { Text("Restart") } else Button({ submit() }) { Text("Run") }
                }
            }
        }
    }
}
