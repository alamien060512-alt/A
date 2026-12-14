# Feature matrix

Statuses: **Tested** (built, and covered by passing automated tests), **Implemented** (built and compiles,
but not yet exercised on a device), **Partial**, **Unsupported**, **Planned**.
Mirrors `core/.../feature/FeatureMatrix.kt`; `CoreModelTest` fails if the two disagree.

Nothing has been run on the Xiaomi Pad 8 yet. "Tested" means automated tests on a development machine.

| Area | Feature | Status | Note |
|---|---|---|---|
| Foundation | Single-source product name (Kiln) | Tested | gradle.properties -> launcher label + AppBrand |
| Foundation | Navigation model (15 destinations) | Tested |  |
| Foundation | Adaptive shell (sidebar / rail / drawer) | Implemented | Compiles; not yet run on a device |
| Settings | Typed settings with validation, defaults, reset | Tested |  |
| Settings | DataStore persistence | Implemented | Compiles; not yet run on a device |
| Settings | Capability-gated settings rule | Tested | Hardware options shown only for usable capabilities |
| Hardware | Runtime capability detection | Implemented | CPU features/clusters, GL renderer, Vulkan, OpenCL, NNAPI, QNN, thermal; not yet run on the tablet |
| Hardware | Resource profiles (battery/balanced/performance/custom) | Tested |  |
| Inference | llama.cpp GGUF text inference (JNI) | Tested | Bridge tested end to end on a host build with real models; arm64 build compiles |
| Inference | Runtime CPU-variant selection (armv8.0 to armv9.2) | Implemented | ggml backend DL; verify on device |
| Inference | GPU / Vulkan / OpenCL / NPU backends | Unsupported | Not compiled in; reported honestly as unusable |
| Models | GGUF metadata reader | Tested | Synthetic and real files |
| Models | Compatibility registry from pinned llama.cpp | Tested | Generated from llama-arch.cpp at build time |
| Models | Catalog downloads with SHA-256 verification | Implemented | DownloadManager; not yet run on a device |
| Models | Import via file picker | Implemented | Header checked before copying |
| Models | Benchmark (pp/tg) | Tested | Native path tested on host |
| Chat | Streaming chat and persistence | Implemented | Room; compiles; not yet run on a device |
| Chat | Branching, edit, regenerate, stop | Tested | Tree logic unit-tested; UI not yet run |
| Chat | Markdown and code highlighting | Tested | Parser unit-tested |
| Chat | Search, pin, folders, tags | Implemented |  |
| Chat | Export / import (Markdown, JSON) | Tested | JVM tests |
| Chat | Context fitting and stop sequences | Tested |  |
| Routing | Processing modes and per-reply location badge | Tested | Rules unit-tested; no silent fallback |
| Providers | OpenAI-compatible LAN/cloud providers | Tested | Client tested against a fake streaming server |
| Providers | Keystore-encrypted API keys | Implemented | Needs a device to verify |
| Providers | Daily request/token limits and usage | Tested | Limit rules unit-tested |
| Agent | Coding agent, scoped filesystem, terminal | Planned | Phase 5 |
| Code | Editor, Git, projects | Planned | Phase 6 |
| Documents | PDF and office documents | Planned | Phase 7 |
| Images | Image understanding and generation | Planned | Phase 8 |
| Audio | Speech-to-text and TTS | Planned | Phase 9 |
| Video | Video understanding and generation | Planned | Phase 10 |
| Connect | MCP and automation | Planned | Phase 11 |
| Builds | Build manager and release pipeline | Planned | Phase 12 |
