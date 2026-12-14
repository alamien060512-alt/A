package dev.localstudio.core

import dev.localstudio.core.capability.Capability
import dev.localstudio.core.capability.CapabilityKind
import dev.localstudio.core.capability.CapabilityState
import dev.localstudio.core.capability.CapabilityVisibility
import dev.localstudio.core.feature.FeatureMatrix
import dev.localstudio.core.feature.FeatureStatus
import dev.localstudio.core.nav.Destination
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreModelTest {
    @Test fun `brand name is generated from gradle properties`() {
        val props = File("../gradle.properties").readLines()
            .first { it.startsWith("studio.appName=") }.substringAfter("=")
        assertEquals(props, AppBrand.NAME)
    }

    @Test fun `all fifteen spec destinations exist with unique routes`() {
        assertEquals(15, Destination.entries.size)
        assertEquals(Destination.entries.size, Destination.entries.map { it.route }.toSet().size)
        Destination.entries.forEach { assertEquals(it, Destination.fromRoute(it.route)) }
        assertEquals(null, Destination.fromRoute("missing"))
    }

    @Test fun `only usable capabilities reach settings`() {
        val caps = listOf(
            Capability(CapabilityKind.Cpu, CapabilityState.Usable("8 cores, arm64-v8a")),
            Capability(CapabilityKind.Vulkan, CapabilityState.DetectedUnsupported("Vulkan 1.3, runtime built without it")),
            Capability(CapabilityKind.QualcommQnn, CapabilityState.NotDetected),
            Capability(CapabilityKind.OpenCl, CapabilityState.Unavailable("libOpenCL.so not accessible")),
            Capability(CapabilityKind.Nnapi, CapabilityState.DetectionFailed("timeout")),
        )
        assertEquals(listOf(CapabilityKind.Cpu), CapabilityVisibility.settingsKinds(caps))
        caps.forEach { assertTrue(CapabilityVisibility.diagnosticsLine(it).startsWith(it.kind.label)) }
    }

    @Test fun `feature matrix doc matches the code`() {
        val doc = File("../docs/FEATURE_MATRIX.md").readText()
        for (f in FeatureMatrix.features) {
            val row = doc.lines().firstOrNull { it.contains("| ${f.name} |") }
                ?: error("FEATURE_MATRIX.md is missing '${f.name}'")
            assertTrue(row.contains("| ${f.status.name} |"), "Status for '${f.name}' should be ${f.status}")
        }
        assertTrue(FeatureMatrix.features.none { it.status == FeatureStatus.Tested && it.note.contains("Not compiled") })
    }
}
