package app.kiln.core

import app.kiln.core.capability.CapabilityKind
import app.kiln.core.settings.ChoiceOption
import app.kiln.core.settings.ResourceProfile
import app.kiln.core.settings.ChoiceSetting
import app.kiln.core.settings.IntRangeSetting
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSection
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.core.settings.ToggleSetting
import app.kiln.core.settings.ValidationResult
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

class ResourceProfileTest {
    @Test fun `profiles resolve to sane values`() {
        val p = ResourceProfile
        assertEquals(ResourceProfile.Resolved(3, 64), p.resolve("battery", 8, 7, 4, 256))
        assertEquals(ResourceProfile.Resolved(7, 512), p.resolve("performance", 8, 7, 4, 256))
        assertEquals(ResourceProfile.Resolved(4, 256), p.resolve("balanced", 8, 7, 4, 256))
        assertEquals(ResourceProfile.Resolved(8, 128), p.resolve("custom", 8, 7, 99, 128))
        assertEquals(ResourceProfile.Resolved(1, 256), p.resolve("balanced", 0, 0, 4, 256))
    }
}
