# Roadmap

A phase is done when it compiles, its tests pass, it has run on the target tablet, and
FEATURE_MATRIX.md is updated. **No phase has run on the tablet yet**, so that check is still open for phases 1–4.

| Phase | Scope | State |
|---|---|---|
| 1 | Foundation: navigation, adaptive shell, settings | Built, tests pass |
| 2 | Capability detection, diagnostics, dynamic hardware settings | Built |
| 3 | llama.cpp (GGUF) via JNI, model library/manager, compatibility registry, benchmark; Adreno OpenCL and Hexagon NPU backends | Built; native bridge tested on a host build; accelerators need the Pad |
| 4 | Chat with Room: streaming, branching, search, folders, tags, export/import, attachments | Built, tests pass |
| 5 | Coding agent, workspace-scoped filesystem, terminal | Built, tests pass |
| 6 | Editor, Git (JGit), projects | Built |
| 7 | PDF and office documents, document Q&A with citations | Built, tests pass |
| 8 | Image understanding (mtmd projectors); image generation via LAN/cloud | Built; local vision host-tested |
| 9 | Audio: recording, decoding, transcription (audio models or provider endpoint), dictation, TTS | Built |
| 10 | Video understanding (frames + transcript) | Built; generation not offered (no runtime fits the device) |
| 11 | LAN/cloud providers, limits, MCP client, automation | Built, tests pass |
| 12 | Build manager, GPU/NPU backends, release build | Built |

## Next steps

1. Install the APK on the Pad 8 and run docs/TEST_REPORT.md › "On-device checklist", especially the GPU/NPU items.
2. Benchmark CPU vs Adreno OpenCL vs Hexagon NPU per model and make Auto pick the fastest measured one.
3. On-device speech-to-text with whisper.cpp, so transcription doesn't need an audio LLM or a provider.
