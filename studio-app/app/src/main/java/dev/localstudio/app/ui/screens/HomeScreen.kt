package dev.localstudio.app.ui.screens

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
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.localstudio.app.ui.theme.LocalSpacing
import dev.localstudio.core.AppBrand
import dev.localstudio.core.nav.Destination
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
fun HomeScreen(onNavigate: (Destination) -> Unit) {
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
            "Local-first assistant and coding workspace. This build is the phase 1 foundation: navigation and settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(s.md), verticalArrangement = Arrangement.spacedBy(s.md)) {
            val cardMod = Modifier.widthIn(min = 280.dp, max = 420.dp)

            Panel("Model", cardMod, trailing = {
                TextButton(onClick = { onNavigate(Destination.ModelLibrary) }) { Text("Library") }
            }) {
                FactRow("Selected", "none")
                FactRow("Active backend", "none loaded")
                EmptyNote("No inference runtime is bundled yet. GGUF models via llama.cpp arrive in phase 3.")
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
                    EmptyNote("GPU, Vulkan, OpenCL, NNAPI and NPU probing arrives in phase 2. Nothing is assumed from the device name.")
                }
            }

            Panel("Recent projects", cardMod) {
                EmptyNote("No workspaces yet. Project access arrives in phase 5–6.")
            }

            Panel("Tasks and builds", cardMod) {
                EmptyNote("No agent tasks or builds have run.")
            }
        }
    }
}
