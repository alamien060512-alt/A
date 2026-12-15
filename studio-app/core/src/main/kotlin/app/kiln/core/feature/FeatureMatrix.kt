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
        Feature("Inference", "Adreno GPU (OpenCL) and Hexagon NPU (HTP) backends", FeatureStatus.Implemented, "Compiled in (Snapdragon toolchain); offered only if registered at runtime; CPU fallback with reason; verify on the Pad"),
        Feature("Inference", "Why-CPU reporting (badge reason + GPU/NPU start-up log)", FeatureStatus.Implemented, "Load failures recorded on host test; device log needs the Pad"),
        Feature("Inference", "Background-safe generation (foreground service)", FeatureStatus.Implemented, "Wake lock + notification with Stop; not yet run on a device"),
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
        Feature("Chat", "Messages kept when a conversation is updated", FeatureStatus.Tested, "Fix: REPLACE had cascaded deletes"),
        Feature("Chat", "Save code from replies as files, a .zip or a new project", FeatureStatus.Tested, "File naming and zip unit-tested; save dialog UI not yet run"),
        Feature("Chat", "Sandboxed preview of HTML/CSS/JS and SVG from replies", FeatureStatus.Implemented, "Page assembly tested; WebView needs a device"),
        Feature("Chat", "Image attachments and document text in chat", FeatureStatus.Tested, "Provider path tested; local vision path host-tested"),
        Feature("Agent", "Coding agent with approvals, diffs and undo", FeatureStatus.Tested, "Scripted model behind a fake LAN server"),
        Feature("Agent", "Repeat-call guard; Git tools only in Git repositories", FeatureStatus.Tested),
        Feature("Agent", "Project-scoped filesystem", FeatureStatus.Tested),
        Feature("Code", "Projects, templates, import/export", FeatureStatus.Implemented),
        Feature("Code", "Code editor with diff view", FeatureStatus.Implemented, "Compiles; not yet run on a device"),
        Feature("Code", "Terminal (Android shell)", FeatureStatus.Implemented, "Only tools installed for the app's shell"),
        Feature("Code", "Git (JGit: clone, commit, branch, push, pull)", FeatureStatus.Implemented, "HTTPS with Keystore tokens"),
        Feature("Documents", "Text extraction (docx, xlsx, pptx, odf, html, text)", FeatureStatus.Tested),
        Feature("Documents", "PDF text per page (PDFBox)", FeatureStatus.Tested),
        Feature("Documents", "Document Q&A with ranked passages and citations", FeatureStatus.Tested),
        Feature("Documents", "Scanned PDFs read by a vision model", FeatureStatus.Implemented, "Page rendering needs a device"),
        Feature("Images", "Image understanding (local projector or provider)", FeatureStatus.Tested, "Local mtmd vision tested on host with SmolVLM; provider path tested"),
        Feature("Images", "Image generation", FeatureStatus.Partial, "Through a LAN/cloud /images/generations endpoint only; no on-device diffusion"),
        Feature("Audio", "Recording and audio decoding to 16 kHz WAV", FeatureStatus.Implemented, "Needs a device"),
        Feature("Audio", "Transcription (provider endpoint or local audio model)", FeatureStatus.Tested, "Provider endpoint tested; local audio needs an audio model"),
        Feature("Audio", "Dictation and read-aloud (Android speech)", FeatureStatus.Implemented, "System recogniser and TTS engine"),
        Feature("Video", "Video understanding (frames + optional transcript)", FeatureStatus.Implemented, "Needs a device"),
        Feature("Video", "Video generation", FeatureStatus.Unsupported, "No runtime that fits this device; not offered"),
        Feature("Connect", "MCP client (Streamable HTTP) as agent tools", FeatureStatus.Tested, "Fake MCP server: session, SSE replies, typed args, mode gate"),
        Feature("Connect", "Automation (scheduled prompts)", FeatureStatus.Tested, "Runs and mode gate tested; WorkManager scheduling needs a device"),
        Feature("Builds", "Build manager (tasks, live log, stop, history)", FeatureStatus.Tested),
        Feature("Builds", "Release pipeline (signed APK)", FeatureStatus.Implemented, "Gradle release build with R8; sign with your own key"),
    )
}
