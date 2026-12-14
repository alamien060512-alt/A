package dev.localstudio.core.settings

import dev.localstudio.core.capability.CapabilityKind
import dev.localstudio.core.nav.Destination

/**
 * The settings that exist today. A setting is added here only when the app
 * honours it; there are no controls for features that have not shipped.
 */
object Settings {
    val theme = ChoiceSetting(
        "general.theme", "Theme",
        "Light, dark, or follow the system setting.",
        SettingsSection.General,
        listOf(ChoiceOption("system", "System"), ChoiceOption("dark", "Dark"), ChoiceOption("light", "Light")),
        default = "system",
    )

    val accent = ChoiceSetting(
        "general.accent", "Accent colour",
        "Colour used for selection, focus and primary actions.",
        SettingsSection.General,
        listOf(
            ChoiceOption("ember", "Ember"),
            ChoiceOption("teal", "Teal"),
            ChoiceOption("violet", "Violet"),
            ChoiceOption("slate", "Slate"),
        ),
        default = "ember",
    )

    val density = ChoiceSetting(
        "general.density", "Layout density",
        "Compact fits more on screen; comfortable gives larger touch targets.",
        SettingsSection.General,
        listOf(ChoiceOption("comfortable", "Comfortable"), ChoiceOption("compact", "Compact")),
        default = "comfortable",
    )

    val textScale = IntRangeSetting(
        "general.textScale", "Text size",
        "Scales app text on top of the Android font size setting.",
        SettingsSection.General,
        range = 80..150, step = 10, default = 100, unit = "%",
    )

    val reduceMotion = ToggleSetting(
        "general.reduceMotion", "Reduce motion",
        "Turns off non-essential animations such as panel slides.",
        SettingsSection.General, default = false,
    )

    val sidebarCollapsed = ToggleSetting(
        "general.sidebarCollapsed", "Start with sidebar collapsed",
        "On wide screens, open the app with the sidebar showing icons only.",
        SettingsSection.General, default = false,
    )

    val startDestination = ChoiceSetting(
        "general.startDestination", "Open on launch",
        "The screen shown when the app starts.",
        SettingsSection.General,
        Destination.entries.map { ChoiceOption(it.route, it.label) },
        default = Destination.Home.route,
    )

    val all: List<SettingDefinition<*>> = listOf(
        theme, accent, density, textScale, reduceMotion, sidebarCollapsed, startDestination,
    )

    init {
        val dupes = all.groupBy { it.key }.filterValues { it.size > 1 }.keys
        require(dupes.isEmpty()) { "Duplicate setting keys: $dupes" }
    }

    /** Settings for [section] that should be visible given the usable capabilities. */
    fun visible(section: SettingsSection, usable: Set<CapabilityKind>): List<SettingDefinition<*>> =
        all.filter { it.section == section && (it.requires == null || it.requires in usable) }
}

/** An immutable snapshot of stored settings, read with typed accessors. */
class SettingsSnapshot(private val raw: Map<String, String>) {
    operator fun <T : Any> get(def: SettingDefinition<T>): T = def.decodeValid(raw[def.key]) ?: def.default
    fun <T : Any> isDefault(def: SettingDefinition<T>): Boolean = get(def) == def.default

    companion object {
        val Defaults = SettingsSnapshot(emptyMap())
    }
}
