package app.kiln.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import app.kiln.KilnApp
import app.kiln.core.chat.ProcessingMode
import app.kiln.core.settings.Settings
import app.kiln.llama.EngineState
import app.kiln.core.capability.CapabilityKind
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.kiln.ui.theme.LocalSpacing
import app.kiln.core.AppBrand
import app.kiln.core.nav.Destination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/** Values read directly from Android APIs. Nothing here is estimated. */
private data class DeviceFacts(
    val abi: String,
    val cores: Int,
    val android: String,
    val ramTotal: Long,
    val ramAvailable: Long,
    val lowMemory: Boolean,
    val storageFree: Long,
    val storageTotal: Long,
)

private fun readFacts(context: Context): DeviceFacts {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
    val stat = StatFs(context.filesDir.absolutePath)
    return DeviceFacts(
        abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
        cores = Runtime.getRuntime().availableProcessors(),
        android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        ramTotal = mem.totalMem,
        ramAvailable = mem.availMem,
        lowMemory = mem.lowMemory,
        storageFree = stat.availableBytes,
        storageTotal = stat.totalBytes,
    )
}

private fun gib(bytes: Long) = String.format(Locale.US, "%.1f GiB", bytes / 1_073_741_824.0)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(app: KilnApp, onNavigate: (Destination) -> Unit, onOpenChat: (String) -> Unit = { onNavigate(Destination.Chat) }) {
    val engine by app.engine.state.collectAsState()
    val installed by app.models.installed.collectAsState()
    val hw by app.hardware.collectAsState()
    val recent by androidx.compose.runtime.remember { app.db.chat().conversations() }.collectAsState(emptyList())
    val live by app.chat.live.collectAsState()
    val settings by app.settings.collectAsState()
    val s = LocalSpacing.current
    val context = LocalContext.current
    val facts by produceState<DeviceFacts?>(null) {
        while (true) {
            value = withContext(Dispatchers.IO) { readFacts(context) }
            delay(5_000)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(s.lg),
        verticalArrangement = Arrangement.spacedBy(s.md),
    ) {
        Text(AppBrand.NAME, style = MaterialTheme.typography.headlineSmall)
        Text(
            "Local-first assistant on your device. Processing mode: " +
                ProcessingMode.of(settings[Settings.processingMode]).label + ".",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(s.md), verticalArrangement = Arrangement.spacedBy(s.md)) {
            val cardMod = Modifier.widthIn(min = 280.dp, max = 420.dp)

            Panel("Model", cardMod, trailing = {
                TextButton(onClick = { onNavigate(Destination.ModelLibrary) }) { Text("Library") }
            }) {
                when (val e = engine) {
                    is EngineState.Ready -> {
                        FactRow("Loaded", e.model.description)
                        FactRow("Active backend", "${e.model.backend} · ${e.model.params.threads} threads")
                        FactRow("Context", e.model.context.toString())
                    }
                    is EngineState.Loading -> FactRow("State", "Loading…")
                    is EngineState.Failed -> Text(e.message, color = MaterialTheme.colorScheme.error)
                    EngineState.Idle -> FactRow("Loaded", "none (loads on first message)")
                }
                FactRow("Installed models", installed.size.toString())
                if (installed.isEmpty()) EmptyNote("Download a model to chat offline.")
            }

            Panel("Device", cardMod) {
                val f = facts
                if (f == null) {
                    EmptyNote("Reading…")
                } else {
                    FactRow("ABI", f.abi)
                    FactRow("CPU cores", f.cores.toString())
                    FactRow("OS", f.android)
                    FactRow("RAM available", "${gib(f.ramAvailable)} / ${gib(f.ramTotal)}")
                    if (f.lowMemory) FactRow("Memory state", "LOW")
                    FactRow("App storage free", "${gib(f.storageFree)} / ${gib(f.storageTotal)}")
                    val h = hw
                    if (h != null) FactRow("Usable compute", h.usable.filter { it.isAccelerator || it == CapabilityKind.Cpu }.joinToString { it.label })
                    TextButton(onClick = { onNavigate(Destination.Usage) }) { Text("Hardware diagnostics") }
                }
            }

            Panel("Recent chats", cardMod, trailing = { TextButton(onClick = { onNavigate(Destination.Chat) }) { Text("Open") } }) {
                if (recent.isEmpty()) EmptyNote("No chats yet.")
                recent.take(5).forEach { c ->
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().clickable { onOpenChat(c.id) }) {
                        FactRow(c.title.take(40), java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(c.updatedAt)))
                    }
                }
            }

            Panel("Active tasks", cardMod) {
                val l = live
                if (l == null) EmptyNote("Nothing running.") else FactRow("Generating", "${l.location.label}: ${l.phase}")
                EmptyNote("Projects, coding agent and builds are not built yet (phases 5–12).")
            }
        }
    }
}
