package app.kiln.ui.screens

import app.kiln.KilnApp
import app.kiln.core.AppBrand
import app.kiln.core.capability.CapabilityKind
import app.kiln.core.capability.CapabilityState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kiln.data.SettingsRepository
import app.kiln.ui.theme.LocalSpacing
import app.kiln.ui.theme.MonoStyle
import app.kiln.core.feature.FeatureMatrix
import app.kiln.core.settings.ChoiceOption
import app.kiln.core.settings.ChoiceSetting
import app.kiln.core.settings.IntRangeSetting
import app.kiln.core.settings.SettingDefinition
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSection
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.core.settings.ToggleSetting
import app.kiln.core.settings.TextSetting
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.OutlinedTextField
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What an empty section says until its phase ships. */
private fun emptySectionNote(section: SettingsSection): String = when (section) {
    SettingsSection.General -> ""
    SettingsSection.Models -> ""
    SettingsSection.Hardware -> "Hardware options are generated from what this device can actually use. " +
        "Detection arrives in phase 2; until then no backend options are shown."
    SettingsSection.Agent -> "Permission modes and iteration limits arrive with the coding agent (phase 5)."
    SettingsSection.Network -> ""
    SettingsSection.Usage -> "Per-provider daily request and token limits are set on each provider in Settings › Network. Usage is shown in Usage / Performance."
    SettingsSection.PrivacySecurity -> ""
    SettingsSection.Developer -> ""
    SettingsSection.Multimodal -> "Document, image, audio and video options arrive in phases 7–10."
}

@Composable
fun SettingsScreen(app: KilnApp) {
    val settings by app.settings.collectAsState()
    val repository = app.settingsRepo
    val hw by app.hardware.collectAsState()
    val usable = hw?.usable ?: emptySet()
    var sectionName by rememberSaveable { mutableStateOf(SettingsSection.General.name) }
    val section = SettingsSection.valueOf(sectionName)
    val scope = rememberCoroutineScope()
    var confirmResetAll by remember { mutableStateOf(false) }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            title = { Text("Reset all settings?") },
            text = { Text("Every setting returns to its default. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmResetAll = false; scope.launch { repository.resetAll() } }) { Text("Reset all") }
            },
            dismissButton = { TextButton(onClick = { confirmResetAll = false }) { Text("Cancel") } },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(220.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    SettingsSection.entries.forEach { sec ->
                        val selected = sec == section
                        Text(
                            sec.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Tab) { sectionName = sec.name }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    Box(Modifier.padding(12.dp)) {
                        OutlinedButton(onClick = { confirmResetAll = true }) { Text("Reset all") }
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SectionBody(app, section, settings, repository, usable, Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(SettingsSection.entries) { sec ->
                        FilterChip(selected = sec == section, onClick = { sectionName = sec.name }, label = { Text(sec.label) })
                    }
                }
                SectionBody(app, section, settings, repository, usable, Modifier.weight(1f))
                Box(Modifier.padding(12.dp)) {
                    OutlinedButton(onClick = { confirmResetAll = true }) { Text("Reset all settings") }
                }
            }
        }
    }
}

@Composable
private fun SectionBody(
    app: KilnApp,
    section: SettingsSection,
    settings: SettingsSnapshot,
    repository: SettingsRepository,
    usable: Set<CapabilityKind>,
    modifier: Modifier,
) {
    val s = LocalSpacing.current
    // Hardware-gated settings appear only for capabilities probed as usable.
    val defs = Settings.visible(section, usable)
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(s.lg).widthIn(max = 760.dp),
        verticalArrangement = Arrangement.spacedBy(s.sm),
    ) {
        Text(section.label, style = MaterialTheme.typography.titleLarge)
        Text(section.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = s.sm), color = MaterialTheme.colorScheme.outlineVariant)

        if (section == SettingsSection.General) {
            val version = remember { runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty() }
            androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("About", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(AppBrand.NAME + if (version.isNotBlank()) "  $version" else "", style = MaterialTheme.typography.titleLarge)
                    Text("Developed by ${AppBrand.DEVELOPER}", style = MaterialTheme.typography.bodyLarge)
                    Text("Chat, documents, pictures and code. Models run on this device unless you add a LAN or cloud provider.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        val hwReport by app.hardware.collectAsState()
        defs.forEach { def ->
            if (def === Settings.computeDevice) {
                // Built from the devices llama.cpp registered at runtime, never from a fixed list.
                val accels = remember(hwReport) { app.inference.accelerators() }
                val best = accels.firstOrNull()
                val picker = ChoiceSetting(
                    def.key, def.title,
                    if (accels.isEmpty()) "Only the CPU is usable by llama.cpp on this device." else def.description,
                    def.section,
                    listOf(ChoiceOption("auto", "Auto (${best?.kind ?: "CPU"})"), ChoiceOption("cpu", "CPU")) +
                        accels.map { ChoiceOption(it.name, it.label) },
                    default = "auto",
                )
                SettingRow(picker, settings, repository)
            } else SettingRow(def, settings, repository)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        if (section == SettingsSection.Hardware) {
            val hidden = app.hardware.collectAsState().value?.capabilities?.filter { it.kind.isAccelerator && it.state !is CapabilityState.Usable }
            if (hidden == null) EmptyNote("Detecting hardware…")
            else if (hidden.isNotEmpty()) EmptyNote("No options are shown for ${hidden.joinToString { it.kind.label }}: none is usable by Kiln's runtime on this device. Usage / Performance › Hardware diagnostics explains each one.")
        }
        if (section == SettingsSection.Network) ProvidersPanel(app)
        if (section == SettingsSection.Developer) {
            Text("Feature matrix", style = MaterialTheme.typography.titleMedium)
            FeatureMatrix.features.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text("${f.area} · ${f.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(f.status.name, style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (defs.isEmpty() && section != SettingsSection.Hardware) {
            EmptyNote(emptySectionNote(section))
        }
    }
}

@Composable
private fun SettingRow(def: SettingDefinition<*>, settings: SettingsSnapshot, repository: SettingsRepository) {
    val s = LocalSpacing.current
    val scope = rememberCoroutineScope()
    val isDefault = when (def) {
        is ToggleSetting -> settings.isDefault(def)
        is ChoiceSetting -> settings.isDefault(def)
        is IntRangeSetting -> settings.isDefault(def)
        is TextSetting -> settings.isDefault(def)
    }
    Column(Modifier.fillMaxWidth().heightIn(min = s.rowHeight).padding(vertical = s.sm), verticalArrangement = Arrangement.spacedBy(s.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(def.title, style = MaterialTheme.typography.bodyLarge)
                Text(def.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!isDefault) {
                TextButton(onClick = { scope.launch { repository.reset(def) } }) { Text("Reset") }
            }
            if (def is ToggleSetting) {
                Switch(checked = settings[def], onCheckedChange = { v -> scope.launch { repository.set(def, v) } })
            }
        }
        when (def) {
            is ToggleSetting -> Unit
            is ChoiceSetting -> ChoiceControl(def, settings[def]) { v -> scope.launch { repository.set(def, v) } }
            is IntRangeSetting -> IntRangeControl(def, settings[def]) { v -> scope.launch { repository.set(def, v) } }
            is TextSetting -> TextControl(def, settings[def]) { v -> scope.launch { repository.set(def, v) } }
        }
    }
}

@Composable
private fun ChoiceControl(def: ChoiceSetting, value: String, onChange: (String) -> Unit) {
    if (def.options.size <= 4) {
        SingleChoiceSegmentedButtonRow {
            def.options.forEachIndexed { i, opt ->
                SegmentedButton(
                    selected = opt.id == value,
                    onClick = { onChange(opt.id) },
                    shape = SegmentedButtonDefaults.itemShape(i, def.options.size),
                ) { Text(opt.label) }
            }
        }
    } else {
        var open by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { open = true }) {
                Text(def.labelOf(value))
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                def.options.forEach { opt ->
                    DropdownMenuItem(text = { Text(opt.label) }, onClick = { open = false; onChange(opt.id) })
                }
            }
        }
    }
}

@Composable
private fun IntRangeControl(def: IntRangeSetting, value: Int, onChange: (Int) -> Unit) {
    // Local slider state so dragging is smooth; the value is stored on release.
    var pos by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val steps = (def.range.last - def.range.first) / def.step - 1
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = pos,
            onValueChange = { pos = it },
            onValueChangeFinished = {
                val snapped = def.range.first + ((pos - def.range.first) / def.step).roundToInt() * def.step
                onChange(snapped.coerceIn(def.range))
            },
            valueRange = def.range.first.toFloat()..def.range.last.toFloat(),
            steps = steps.coerceAtLeast(0),
            modifier = Modifier.weight(1f),
        )
        Text("${pos.roundToInt()}${def.unit}", style = MonoStyle, modifier = Modifier.padding(start = 12.dp).width(56.dp))
    }
}


@Composable
private fun TextControl(def: TextSetting, value: String, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { if (it.length <= def.maxLength) text = it },
            singleLine = !def.multiline, minLines = if (def.multiline) 3 else 1,
            modifier = Modifier.weight(1f),
        )
        if (text != value) TextButton(onClick = { onChange(text) }) { Text("Save") }
    }
}
