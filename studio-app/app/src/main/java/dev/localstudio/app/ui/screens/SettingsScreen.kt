package dev.localstudio.app.ui.screens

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
import dev.localstudio.app.data.SettingsRepository
import dev.localstudio.app.ui.theme.LocalSpacing
import dev.localstudio.app.ui.theme.MonoStyle
import dev.localstudio.core.feature.FeatureMatrix
import dev.localstudio.core.settings.ChoiceSetting
import dev.localstudio.core.settings.IntRangeSetting
import dev.localstudio.core.settings.SettingDefinition
import dev.localstudio.core.settings.Settings
import dev.localstudio.core.settings.SettingsSection
import dev.localstudio.core.settings.SettingsSnapshot
import dev.localstudio.core.settings.ToggleSetting
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What an empty section says until its phase ships. */
private fun emptySectionNote(section: SettingsSection): String = when (section) {
    SettingsSection.General -> ""
    SettingsSection.Models -> "Model paths and generation defaults arrive with local inference in phase 3."
    SettingsSection.Hardware -> "Hardware options are generated from what this device can actually use. " +
        "Detection arrives in phase 2; until then no backend options are shown."
    SettingsSection.Agent -> "Permission modes and iteration limits arrive with the coding agent in phase 5."
    SettingsSection.Network -> "This build makes no network requests. LAN and cloud providers arrive in phase 11, off by default."
    SettingsSection.Usage -> "Quotas and budgets arrive with cloud providers in phase 11."
    SettingsSection.PrivacySecurity -> "This build requests no Android permissions, stores only these settings, " +
        "and excludes app data from Android cloud backup and device transfer. Credential storage arrives with providers."
    SettingsSection.Developer -> ""
    SettingsSection.Multimodal -> "Document, image, audio and video options arrive in phases 7–10."
}

@Composable
fun SettingsScreen(settings: SettingsSnapshot, repository: SettingsRepository) {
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
                SectionBody(section, settings, repository, Modifier.weight(1f))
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
                SectionBody(section, settings, repository, Modifier.weight(1f))
                Box(Modifier.padding(12.dp)) {
                    OutlinedButton(onClick = { confirmResetAll = true }) { Text("Reset all settings") }
                }
            }
        }
    }
}

@Composable
private fun SectionBody(
    section: SettingsSection,
    settings: SettingsSnapshot,
    repository: SettingsRepository,
    modifier: Modifier,
) {
    val s = LocalSpacing.current
    // Phase 1 has no capability probes, so the usable set is empty and every
    // hardware-gated setting stays hidden (see CapabilityVisibility).
    val defs = Settings.visible(section, usable = emptySet())
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(s.lg).widthIn(max = 760.dp),
        verticalArrangement = Arrangement.spacedBy(s.sm),
    ) {
        Text(section.label, style = MaterialTheme.typography.titleLarge)
        Text(section.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = s.sm), color = MaterialTheme.colorScheme.outlineVariant)

        defs.forEach { def ->
            SettingRow(def, settings, repository)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        if (section == SettingsSection.Developer) {
            Text("Feature matrix", style = MaterialTheme.typography.titleMedium)
            FeatureMatrix.features.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text("${f.area} · ${f.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(f.status.name, style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else if (defs.isEmpty()) {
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
