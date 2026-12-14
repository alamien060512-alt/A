package app.kiln.core.feature

enum class FeatureStatus { Implemented, Tested, Partial, Unsupported, Planned }

data class Feature(val area: String, val name: String, val status: FeatureStatus, val note: String = "")

/**
 * The source of truth for what works. docs/FEATURE_MATRIX.md mirrors this
 * list and a test fails if the two drift apart.
 */
object FeatureMatrix {
    val features = listOf(
        Feature("Foundation", "Single-source product name (Kiln)", FeatureStatus.Tested, "gradle.properties -> launcher label + AppBrand"),
        Feature("Foundation", "Navigation model (15 destinations)", FeatureStatus.Tested),
        Feature("Foundation", "Adaptive shell (sidebar / rail / drawer)", FeatureStatus.Implemented, "Compiles; not yet run on a device"),
        Feature("Settings", "Typed settings with validation, defaults, reset", FeatureStatus.Tested),
        Feature("Settings", "DataStore persistence", FeatureStatus.Implemented, "Compiles; not yet run on a device"),
        Feature("Settings", "Capability-gated settings rule", FeatureStatus.Tested, "Hardware options shown only for usable capabilities"),
        Feature("Hardware", "Runtime capability detection", FeatureStatus.Implemented, "CPU features/clusters, GL renderer, Vulkan, OpenCL, NNAPI, QNN, thermal; not yet run on the tablet"),
        Feature("Hardware", "Resource profiles (battery/balanced/performance/custom)", FeatureStatus.Tested),
        Feature("Inference", "llama.cpp GGUF text inference (JNI)", FeatureStatus.Tested, "Bridge tested end to end on a host build with real models; arm64 build compiles"),
        Feature("Inference", "Runtime CPU-variant selection (armv8.0 to armv9.2)", FeatureStatus.Implemented, "ggml backend DL; verify on device"),
        Feature("Inference", "GPU / Vulkan / OpenCL / NPU backends", FeatureStatus.Unsupported, "Not compiled in; reported honestly as unusable"),
        Feature("Models", "GGUF metadata reader", FeatureStatus.Tested, "Synthetic and real files"),
        Feature("Models", "Compatibility registry from pinned llama.cpp", FeatureStatus.Tested, "Generated from llama-arch.cpp at build time"),
        Feature("Models", "Catalog downloads with SHA-256 verification", FeatureStatus.Implemented, "DownloadManager; not yet run on a device"),
        Feature("Models", "Import via file picker", FeatureStatus.Implemented, "Header checked before copying"),
        Feature("Models", "Benchmark (pp/tg)", FeatureStatus.Tested, "Native path tested on host"),
        Feature("Chat", "Streaming chat and persistence", FeatureStatus.Implemented, "Room; compiles; not yet run on a device"),
        Feature("Chat", "Branching, edit, regenerate, stop", FeatureStatus.Tested, "Tree logic unit-tested; UI not yet run"),
        Feature("Chat", "Markdown and code highlighting", FeatureStatus.Tested, "Parser unit-tested"),
        Feature("Chat", "Search, pin, folders, tags", FeatureStatus.Implemented),
        Feature("Chat", "Export / import (Markdown, JSON)", FeatureStatus.Tested, "JVM tests"),
        Feature("Chat", "Context fitting and stop sequences", FeatureStatus.Tested),
        Feature("Routing", "Processing modes and per-reply location badge", FeatureStatus.Tested, "Rules unit-tested; no silent fallback"),
        Feature("Providers", "OpenAI-compatible LAN/cloud providers", FeatureStatus.Tested, "Client tested against a fake streaming server"),
        Feature("Providers", "Keystore-encrypted API keys", FeatureStatus.Implemented, "Needs a device to verify"),
        Feature("Providers", "Daily request/token limits and usage", FeatureStatus.Tested, "Limit rules unit-tested"),
        Feature("Agent", "Coding agent, scoped filesystem, terminal", FeatureStatus.Planned, "Phase 5"),
        Feature("Code", "Editor, Git, projects", FeatureStatus.Planned, "Phase 6"),
        Feature("Documents", "PDF and office documents", FeatureStatus.Planned, "Phase 7"),
        Feature("Images", "Image understanding and generation", FeatureStatus.Planned, "Phase 8"),
        Feature("Audio", "Speech-to-text and TTS", FeatureStatus.Planned, "Phase 9"),
        Feature("Video", "Video understanding and generation", FeatureStatus.Planned, "Phase 10"),
        Feature("Connect", "MCP and automation", FeatureStatus.Planned, "Phase 11"),
        Feature("Builds", "Build manager and release pipeline", FeatureStatus.Planned, "Phase 12"),
    )
}
