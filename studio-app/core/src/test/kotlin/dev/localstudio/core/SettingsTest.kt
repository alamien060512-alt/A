package dev.localstudio.core

import dev.localstudio.core.capability.CapabilityKind
import dev.localstudio.core.settings.ChoiceOption
import dev.localstudio.core.settings.ChoiceSetting
import dev.localstudio.core.settings.IntRangeSetting
import dev.localstudio.core.settings.Settings
import dev.localstudio.core.settings.SettingsSection
import dev.localstudio.core.settings.SettingsSnapshot
import dev.localstudio.core.settings.ToggleSetting
import dev.localstudio.core.settings.ValidationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SettingsTest {
    @Test fun `every setting has a title, description and valid default`() {
        for (def in Settings.all) {
            assertTrue(def.title.isNotBlank(), def.key)
            assertTrue(def.description.isNotBlank(), def.key)
            assertTrue(SettingsSnapshot.Defaults.isDefault(def), def.key)
        }
    }

    @Test fun `missing values read as defaults`() {
        assertEquals("system", SettingsSnapshot.Defaults[Settings.theme])
        assertEquals(100, SettingsSnapshot.Defaults[Settings.textScale])
        assertEquals(false, SettingsSnapshot.Defaults[Settings.reduceMotion])
    }

    @Test fun `stored values round-trip`() {
        val snap = SettingsSnapshot(mapOf(
            Settings.theme.key to Settings.theme.encode("dark"),
            Settings.textScale.key to Settings.textScale.encode(120),
            Settings.reduceMotion.key to Settings.reduceMotion.encode(true),
        ))
        assertEquals("dark", snap[Settings.theme])
        assertEquals(120, snap[Settings.textScale])
        assertEquals(true, snap[Settings.reduceMotion])
        assertTrue(!snap.isDefault(Settings.theme))
    }

    @Test fun `corrupt or out-of-range stored values fall back to default`() {
        val snap = SettingsSnapshot(mapOf(
            Settings.theme.key to "neon",
            Settings.textScale.key to "999",
            Settings.reduceMotion.key to "yes",
            Settings.startDestination.key to "nowhere",
        ))
        assertEquals("system", snap[Settings.theme])
        assertEquals(100, snap[Settings.textScale])
        assertEquals(false, snap[Settings.reduceMotion])
        assertEquals("home", snap[Settings.startDestination])
    }

    @Test fun `int range validation respects bounds and step`() {
        val s = Settings.textScale
        assertEquals(ValidationResult.Valid, s.validate(80))
        assertEquals(ValidationResult.Valid, s.validate(150))
        assertIs<ValidationResult.Invalid>(s.validate(70))
        assertIs<ValidationResult.Invalid>(s.validate(160))
        assertIs<ValidationResult.Invalid>(s.validate(85))
    }

    @Test fun `bad definitions are rejected at construction`() {
        assertFailsWith<IllegalArgumentException> {
            ChoiceSetting("k", "t", "d", SettingsSection.General, listOf(ChoiceOption("a", "A")), default = "b")
        }
        assertFailsWith<IllegalArgumentException> {
            IntRangeSetting("k", "t", "d", SettingsSection.General, range = 1..5, default = 9)
        }
    }

    @Test fun `capability-gated settings are hidden unless the capability is usable`() {
        val gpuOnly = ToggleSetting("hw.x", "GPU thing", "d", SettingsSection.Hardware, false, requires = CapabilityKind.Gpu)
        val all = Settings.all + gpuOnly
        fun visible(usable: Set<CapabilityKind>) =
            all.filter { it.section == SettingsSection.Hardware && (it.requires == null || it.requires in usable) }
        assertTrue(gpuOnly !in visible(emptySet()))
        assertTrue(gpuOnly in visible(setOf(CapabilityKind.Gpu)))
        // No shipped setting is gated on an NPU, so nothing NPU-related can appear today.
        assertTrue(Settings.visible(SettingsSection.Hardware, emptySet()).none { it.requires == CapabilityKind.QualcommQnn })
    }
}
