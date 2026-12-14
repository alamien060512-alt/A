# Roadmap

One tested milestone at a time. A phase is done only when it compiles, its
tests pass, it has been run on the target tablet, and `FEATURE_MATRIX.md` is
updated. A placeholder screen never counts as a feature.

| Phase | Scope | Key risks |
|---|---|---|
| 1 | Foundation: navigation, adaptive shell, settings, single-source name | **Current.** The Android module hasn't been compiled yet (no SDK in the build environment) |
| 2 | Capability detection: CPU features, RAM, storage, Vulkan version, GPU renderer, OpenCL/NNAPI/QNN probes; diagnostics page; dynamic hardware settings | OpenCL and QNN libraries are often not readable by third-party apps on Android 7+ (vendor namespace). Expect "detected but unusable". |
| 3 | llama.cpp (GGUF) via JNI/NDK, model import/download, compatibility registry, benchmarking | NDK build time; 8 GB RAM limits practical models to about 7–8B at Q4 with modest context. The Vulkan backend in llama.cpp on Adreno is uneven, so CPU is the reliable baseline. |
| 4 | Chat with Room persistence, streaming, branching, search, export | Process death during generation |
| 5 | Coding agent, workspace-scoped filesystem (SAF + app-private workspaces), terminal | Android won't run arbitrary binaries from shared storage; a bundled toolchain (e.g. a proot/Termux-style userland) is a large, licence-sensitive dependency |
| 6 | Editor, Git (JGit), projects | Editor performance on large files |
| 7 | PDF (PdfRenderer + text extraction), office documents (Apache POI subset) | POI size and method count; memory on large files |
| 8 | Image understanding (llama.cpp multimodal projectors), image generation (local Stable Diffusion if feasible, otherwise LAN) | Local SD on 8 GB is slow and memory-tight |
| 9 | Audio: whisper.cpp STT, Android/local TTS | |
| 10 | Video: MediaCodec frame sampling plus vision model; generation via LAN/cloud only unless a local engine proves workable | Local video generation is likely not practical on this device |
| 11 | MCP (Streamable HTTP first; stdio depends on phase 5 process support), LAN/cloud providers, usage limits, automation | |
| 12 | Build manager (Gradle-on-device is a stretch; remote runner/CI is the realistic path for AAB/EXE), hardening, release | On-device Gradle needs a full JDK userland |

## Phase 1 acceptance

- [x] `:core` compiles; 11 unit tests pass (navigation, settings validation/defaults/corruption fallback, capability gating, name single-source, feature-matrix/doc sync)
- [ ] `:app` compiles (`./gradlew :app:assembleDebug`): needs an Android SDK
- [ ] Runs on the Xiaomi Pad 8: sidebar collapses, portrait and landscape, settings persist across process death
