# Feature matrix

Statuses: **Implemented** (code written), **Tested** (built and covered by passing tests),
**Partial**, **Unsupported**, **Planned**. Mirrors `core/.../feature/FeatureMatrix.kt`;
`CoreModelTest` fails if the two disagree.

| Area | Feature | Status | Note |
|---|---|---|---|
| Foundation | Single-source product name | Tested | gradle.properties -> launcher label + AppBrand |
| Foundation | Navigation model (15 destinations) | Tested | |
| Foundation | Adaptive shell (sidebar / rail / drawer) | Implemented | Not compiled yet: no Android SDK in build environment |
| Settings | Typed settings with validation, defaults, reset | Tested | |
| Settings | DataStore persistence | Implemented | Not compiled yet: no Android SDK in build environment |
| Settings | Capability-gated settings rule | Tested | Rule only; probes arrive in phase 2 |
| Hardware | Runtime capability detection | Planned | Phase 2 |
| Inference | llama.cpp GGUF text inference | Planned | Phase 3 |
| Chat | Streaming chat and persistence | Planned | Phase 4 |
| Agent | Coding agent, scoped filesystem, terminal | Planned | Phase 5 |
| Code | Editor, Git, projects | Planned | Phase 6 |
| Documents | PDF and office documents | Planned | Phase 7 |
| Images | Image understanding and generation | Planned | Phase 8 |
| Audio | Speech-to-text and TTS | Planned | Phase 9 |
| Video | Video understanding and generation | Planned | Phase 10 |
| Connect | MCP, LAN/cloud providers, automation | Planned | Phase 11 |
| Builds | Build manager and release | Planned | Phase 12 |
