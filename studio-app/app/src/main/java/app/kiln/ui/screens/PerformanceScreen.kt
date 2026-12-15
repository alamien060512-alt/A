package app.kiln.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.LlamaRuntime
import app.kiln.core.capability.CapabilityState
import app.kiln.core.capability.CapabilityVisibility
import app.kiln.hardware.HardwareProbe
import app.kiln.models.ModelRepository
import app.kiln.ui.theme.LocalSpacing
import app.kiln.ui.theme.MonoStyle
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Usage, measured performance, and the full hardware diagnostics report. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceScreen(app: KilnApp) {
    val s = LocalSpacing.current
    val hw by app.hardware.collectAsState()
    val runtimeError by app.runtimeError.collectAsState()
    val thermal by app.inference.thermalStatus.collectAsState()
    val usage by remember { app.db.usage().all() }.collectAsState(emptyList())
    val benches by remember { app.db.usage().benchmarks() }.collectAsState(emptyList())
    val providers by remember { app.providers.providers }.collectAsState(emptyList())

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.lg), verticalArrangement = Arrangement.spacedBy(s.md)) {
        Text("Usage / Performance", style = MaterialTheme.typography.headlineSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(s.md), verticalArrangement = Arrangement.spacedBy(s.md)) {
            val card = Modifier.widthIn(min = 300.dp, max = 520.dp)
            Panel("Usage by day", card) {
                if (usage.isEmpty()) EmptyNote("No requests yet.")
                usage.take(21).forEach { u ->
                    val who = if (u.providerId == "local") "On device" else providers.firstOrNull { it.id == u.providerId }?.name ?: "Deleted provider"
                    FactRow("${u.day} · $who", "${u.requests} req · ${u.promptTokens + u.completionTokens} tok" + if (u.estimated) " (est.)" else "")
                }
                EmptyNote("Local counts come from llama.cpp. Remote counts are the provider's own, or marked (est.) when it reported none. Kiln shows no costs: it has no pricing data.")
            }
            Panel("Benchmarks (measured)", card) {
                if (benches.isEmpty()) EmptyNote("Run one from Model Manager after loading a model.")
                benches.take(12).forEach {
                    FactRow("${it.modelFile.take(34)} · ${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it.at))}",
                        String.format(Locale.US, "pp %.0f · tg %.1f tok/s", it.ppTps, it.tgTps))
                }
            }
            Panel("Runtime", card) {
                FactRow("Engine", LlamaRuntime.VERSION)
                FactRow("Thermal status", HardwareProbe.thermalLabel(thermal))
                runtimeError?.let { Text("Runtime failed to start: $it", color = MaterialTheme.colorScheme.error) }
                hw?.runtime?.let { r ->
                    r.devices.forEach { FactRow("Backend device", "${it.name} (${it.type})") }
                    Text(r.systemInfo.trim(), style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.acceleratorLog.isNotBlank()) {
                        val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("GPU / NPU start-up log", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            androidx.compose.material3.TextButton({ clip.setText(androidx.compose.ui.text.AnnotatedString(r.acceleratorLog)) }) { Text("Copy") }
                        }
                        Text(r.acceleratorLog.trim().takeLast(6000), style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Panel("Hardware diagnostics", card, trailing = { OutlinedButton(onClick = { app.refreshHardware() }) { Text("Re-run") } }) {
                val h = hw
                if (h == null) EmptyNote("Probing…") else {
                    FactRow("ABI", h.abi)
                    FactRow("SoC (reported)", listOfNotNull(h.socManufacturer, h.socModel).joinToString(" ").ifEmpty { "not reported" })
                    FactRow("CPU cores", "${h.cores} (${h.fastCores} fast)")
                    h.clusters.forEach { FactRow("  Cluster ${it.cores.joinToString(",")}", "${it.maxFreqKHz / 1000} MHz max") }
                    FactRow("RAM", ModelRepository.gb(h.ramTotal))
                    FactRow("Free storage", ModelRepository.gb(h.storageFree))
                    h.glRenderer?.let { FactRow("GPU renderer", it) }
                    h.vulkanVersion?.let { FactRow("Vulkan", it) }
                    FactRow("Android API", h.sdk.toString())
                    Text("Capabilities", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    h.capabilities.forEach { cap ->
                        Text(CapabilityVisibility.diagnosticsLine(cap), style = MaterialTheme.typography.bodySmall,
                            color = if (cap.state is CapabilityState.Usable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    EmptyNote("Settings only show controls for capabilities marked usable. Nothing here is inferred from the device name.")
                }
            }
        }
    }
}
