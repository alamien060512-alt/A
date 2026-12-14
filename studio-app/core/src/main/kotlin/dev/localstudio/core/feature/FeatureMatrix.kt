package dev.localstudio.core.feature

enum class FeatureStatus { Implemented, Tested, Partial, Unsupported, Planned }

data class Feature(val area: String, val name: String, val status: FeatureStatus, val note: String = "")

/**
 * The source of truth for what works. docs/FEATURE_MATRIX.md mirrors this
 * list and a test fails if the two drift apart.
 */
object FeatureMatrix {
    val features = listOf(
        Feature("Foundation", "Single-source product name", FeatureStatus.Tested, "gradle.properties -> launcher label + AppBrand"),
        Feature("Foundation", "Navigation model (15 destinations)", FeatureStatus.Tested),
        Feature("Foundation", "Adaptive shell (sidebar / rail / drawer)", FeatureStatus.Implemented, "Not compiled yet: no Android SDK in build environment"),
        Feature("Settings", "Typed settings with validation, defaults, reset", FeatureStatus.Tested),
        Feature("Settings", "DataStore persistence", FeatureStatus.Implemented, "Not compiled yet: no Android SDK in build environment"),
        Feature("Settings", "Capability-gated settings rule", FeatureStatus.Tested, "Rule only; probes arrive in phase 2"),
        Feature("Hardware", "Runtime capability detection", FeatureStatus.Planned, "Phase 2"),
        Feature("Inference", "llama.cpp GGUF text inference", FeatureStatus.Planned, "Phase 3"),
        Feature("Chat", "Streaming chat and persistence", FeatureStatus.Planned, "Phase 4"),
        Feature("Agent", "Coding agent, scoped filesystem, terminal", FeatureStatus.Planned, "Phase 5"),
        Feature("Code", "Editor, Git, projects", FeatureStatus.Planned, "Phase 6"),
        Feature("Documents", "PDF and office documents", FeatureStatus.Planned, "Phase 7"),
        Feature("Images", "Image understanding and generation", FeatureStatus.Planned, "Phase 8"),
        Feature("Audio", "Speech-to-text and TTS", FeatureStatus.Planned, "Phase 9"),
        Feature("Video", "Video understanding and generation", FeatureStatus.Planned, "Phase 10"),
        Feature("Connect", "MCP, LAN/cloud providers, automation", FeatureStatus.Planned, "Phase 11"),
        Feature("Builds", "Build manager and release", FeatureStatus.Planned, "Phase 12"),
    )
}
