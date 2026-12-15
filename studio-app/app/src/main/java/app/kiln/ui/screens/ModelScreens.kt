package app.kiln.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.LlamaRuntime
import app.kiln.core.model.CatalogModel
import app.kiln.core.model.ModelCatalog
import app.kiln.core.model.ModelCompatibility
import app.kiln.data.BenchmarkEntity
import app.kiln.llama.EngineState
import app.kiln.models.InstalledModel
import app.kiln.models.ModelRepository
import app.kiln.models.TransferState
import app.kiln.ui.theme.LocalSpacing
import kotlinx.coroutines.launch
import java.util.Locale

private fun gb(b: Long) = ModelRepository.gb(b)

@Composable
fun Transfers(app: KilnApp) {
    val transfers by app.models.transfers.collectAsState()
    transfers.forEach { (key, t) ->
        Panel(t.label) {
            when (t) {
                is TransferState.Downloading -> {
                    LinearProgressIndicator(progress = { if (t.total > 0) t.done.toFloat() / t.total else 0f }, modifier = Modifier.fillMaxWidth())
                    FactRow("Downloaded", "${gb(t.done)} / ${gb(t.total)}")
                    TextButton(onClick = { app.models.cancel(key) }) { Text("Cancel") }
                }
                is TransferState.Verifying -> {
                    LinearProgressIndicator(progress = { t.done.toFloat() / t.total }, modifier = Modifier.fillMaxWidth())
                    FactRow("Verifying SHA-256", "${gb(t.done)} / ${gb(t.total)}")
                }
                is TransferState.Importing -> {
                    if (t.total > 0) LinearProgressIndicator(progress = { t.done.toFloat() / t.total }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    FactRow("Copied", gb(t.done))
                }
                is TransferState.Failed -> {
                    Text(t.message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { app.models.dismiss(key) }) { Text("Dismiss") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelLibraryScreen(app: KilnApp) {
    val s = LocalSpacing.current
    val installed by app.models.all.collectAsState()
    val transfers by app.models.transfers.collectAsState()
    var confirm by remember { mutableStateOf<CatalogModel?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) app.models.import(uri) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.lg), verticalArrangement = Arrangement.spacedBy(s.md)) {
        Text("Model Library", style = MaterialTheme.typography.headlineSmall)
        Text("GGUF models for the bundled ${LlamaRuntime.VERSION} (CPU). Sizes and checksums were taken from Hugging Face; every download is verified before use. " +
            "Storage used: ${gb(app.models.usedBytes())}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }) { Text("Import a .gguf file…") }
        }
        Transfers(app)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(s.md), verticalArrangement = Arrangement.spacedBy(s.md)) {
            ModelCatalog.models.forEach { m ->
                val have = installed.any { it.file.name == m.file }
                Panel("${m.family} · ${m.use}", Modifier.widthIn(min = 280.dp, max = 400.dp)) {
                    Text(m.displayName, style = MaterialTheme.typography.titleMedium)
                    FactRow("Size", gb(m.bytes))
                    FactRow("Quantization", m.quantization)
                    FactRow("Licence", m.license)
                    if (m.note.isNotEmpty()) EmptyNote(m.note)
                    when {
                        have -> Text("Installed", color = MaterialTheme.colorScheme.primary)
                        transfers.containsKey(m.id) -> Text("In progress…")
                        else -> Button(onClick = { confirm = m }) { Text("Download") }
                    }
                }
            }
        }
    }

    confirm?.let { m ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Download ${m.displayName}?") },
            text = { Text("${gb(m.bytes)} from huggingface.co/${m.repo}.\nLicence: ${m.license}. By downloading you accept its terms.\n\nOnly the file is fetched; nothing about you or your chats is sent.") },
            confirmButton = { TextButton({
                confirm = null
                runCatching { app.models.startDownload(m) }.onFailure { error = it.message }
            }) { Text("Download") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
    error?.let { AlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton({ error = null }) { Text("OK") } }, title = { Text("Cannot download") }, text = { Text(it) }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelManagerScreen(app: KilnApp) {
    val s = LocalSpacing.current
    val scope = rememberCoroutineScope()
    val installed by app.models.installed.collectAsState()
    val allFiles by app.models.all.collectAsState()
    val projectors = allFiles.filter { it.isProjector }
    val engine by app.engine.state.collectAsState()
    val settings by app.settings.collectAsState()
    val hw by app.hardware.collectAsState()
    val benches by remember { app.db.usage().benchmarks() }.collectAsState(emptyList())
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<InstalledModel?>(null) }
    var benchRunning by remember { mutableStateOf(false) }
    val params = remember(settings, hw) { app.inference.loadParams() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.lg), verticalArrangement = Arrangement.spacedBy(s.md)) {
        Text("Model Manager", style = MaterialTheme.typography.headlineSmall)
        Panel("Engine") {
            when (val e = engine) {
                EngineState.Idle -> FactRow("State", "No model loaded")
                is EngineState.Loading -> { FactRow("State", "Loading…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is EngineState.Failed -> Text("Load failed: ${e.message}", color = MaterialTheme.colorScheme.error)
                is EngineState.Ready -> {
                    FactRow("Loaded", e.model.description)
                    FactRow("Backend (actual)", "${e.model.backend}, ${e.model.params.threads} threads")
                    FactRow("Context", "${e.model.context} of ${e.model.trainedContext} trained")
                    FactRow("Load time", "${e.model.loadMillis} ms")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { app.inference.unload() } }) { Text("Unload") }
                        OutlinedButton(enabled = !benchRunning, onClick = {
                            benchRunning = true
                            scope.launch {
                                runCatching { app.engine.bench(256, 64) }.onSuccess { b ->
                                    app.db.usage().insert(BenchmarkEntity(modelFile = e.model.path.substringAfterLast('/'), at = System.currentTimeMillis(),
                                        threads = e.model.params.threads, ppTokens = b.promptTokens, tgTokens = b.genTokens, ppTps = b.ppTokensPerSecond, tgTps = b.tgTokensPerSecond))
                                }.onFailure { error = it.message }
                                benchRunning = false
                            }
                        }) { Text(if (benchRunning) "Benchmarking…" else "Benchmark (pp256 / tg64)") }
                    }
                }
            }
            FactRow("Next load uses", "ctx ${params.contextLength}, ${params.threads} threads, batch ${params.batchSize}, mmap ${if (params.useMmap) "on" else "off"}")
        }
        Transfers(app)
        if (installed.isEmpty()) EmptyNote("No models installed. Use Model Library to download or import one.")
        if (projectors.isNotEmpty()) Panel("Projectors (image/audio input)") {
            projectors.forEach { pj ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(pj.name, style = MaterialTheme.typography.bodyLarge); Text("${pj.file.name} · ${gb(pj.bytes)}", style = MaterialTheme.typography.bodySmall) }
                    TextButton({ deleting = pj }) { Text("Delete") }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(s.md), verticalArrangement = Arrangement.spacedBy(s.md)) {
            installed.forEach { m ->
                val info = m.info
                val loaded = (engine as? EngineState.Ready)?.model?.path == m.file.absolutePath
                Panel(if (loaded) "Loaded" else "Installed", Modifier.widthIn(min = 300.dp, max = 460.dp)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium)
                    FactRow("File", m.file.name)
                    FactRow("Size", gb(m.bytes))
                    if (info == null) Text("Unreadable: ${m.error}", color = MaterialTheme.colorScheme.error)
                    else {
                        FactRow("Architecture", info.architecture ?: "unknown")
                        FactRow("Quantization", info.quantization)
                        info.sizeLabel?.let { FactRow("Parameters", it) }
                        info.contextLength?.let { FactRow("Trained context", it.toString()) }
                        FactRow("Chat template", if (info.hasChatTemplate) "yes" else "no")
                        val est = ModelCompatibility.estimate(info, m.bytes, params.contextLength)
                        FactRow("Memory (estimate)", "${gb(est.totalBytes)} at ctx ${params.contextLength}")
                        val ram = hw?.ramTotal
                        ModelCompatibility.check(info, m.bytes, params.contextLength, ram?.let { (it * 0.75).toLong() }).forEach {
                            Text(it.message, style = MaterialTheme.typography.bodySmall, color = if (it.blocking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // Image/audio input: a projector (mmproj) file paired with this model.
                    val proj = remember(m, allFiles) { app.models.projectorFor(m) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Image/audio input", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        var open by remember { mutableStateOf(false) }
                        Box {
                            TextButton({ open = true }, enabled = projectors.isNotEmpty()) { Text(proj?.name ?: if (projectors.isEmpty()) "no projector installed" else "none") }
                            DropdownMenu(open, { open = false }) {
                                DropdownMenuItem(text = { Text("None (text only)") }, onClick = { open = false; app.models.pairProjector(m, null) })
                                projectors.forEach { pj -> DropdownMenuItem(text = { Text(pj.name) }, onClick = { open = false; app.models.pairProjector(m, pj) }) }
                            }
                        }
                    }
                    benches.firstOrNull { it.modelFile == m.file.name }?.let {
                        FactRow("Last benchmark", String.format(Locale.US, "pp %.1f · tg %.1f tok/s (%d thr)", it.ppTps, it.tgTps, it.threads))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!loaded) Button(enabled = info != null && engine !is EngineState.Loading, onClick = {
                            scope.launch { runCatching { app.inference.ensureLoaded(m, null) }.onFailure { error = it.message } }
                        }) { Text("Load") }
                        TextButton(enabled = !loaded, onClick = { deleting = m }) { Text("Delete") }
                    }
                }
            }
        }
    }
    deleting?.let { m ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete ${m.name}?") }, text = { Text("Frees ${gb(m.bytes)}. You can download it again later.") },
            confirmButton = { TextButton({ deleting = null; scope.launch { app.models.delete(m) } }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
    error?.let { AlertDialog(onDismissRequest = { error = null }, confirmButton = { TextButton({ error = null }) { Text("OK") } }, title = { Text("Model error") }, text = { Text(it) }) }
}
