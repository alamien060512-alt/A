# Roadmap

A phase is done when it compiles, its tests pass, it has run on the target tablet, and
FEATURE_MATRIX.md is updated. **No phase has run on the tablet yet**, so that check is still open for phases 1–4.

| Phase | Scope | State |
|---|---|---|
| 1 | Foundation: navigation, adaptive shell, settings | Built, tests pass |
| 2 | Capability detection, diagnostics, dynamic hardware settings | Built |
| 3 | llama.cpp (GGUF) via JNI, model library/manager, compatibility registry, benchmark | Built; native bridge tested on a host build |
| 4 | Chat with Room: streaming, branching, search, folders, tags, export/import | Built |
| 5 | Coding agent, workspace-scoped filesystem, terminal | Not started |
| 6 | Editor, Git (JGit), projects | Not started |
| 7 | PDF and office documents | Not started |
| 8 | Image understanding (llama.cpp multimodal projectors), image generation | Not started |
| 9 | Audio: whisper.cpp STT, TTS | Not started |
| 10 | Video understanding; generation via LAN/cloud | Not started |
| 11 | LAN/cloud providers, limits (**built**); MCP, automation (not started) | Partial |
| 12 | Build manager, Vulkan/OpenCL GPU backend, hardening, release | Not started |

## Next steps

1. Install the debug APK on the Pad 8 and run through docs/TEST_REPORT.md › "On-device checklist".
2. Try llama.cpp's Vulkan and OpenCL (Adreno) backends. Enable one only if benchmarks beat the CPU
   and its output matches; the capability probe already reports what the device exposes.
3. Phase 5. The hard part is running tools on Android: shell commands need an app-private userland,
   and the agent must stay inside workspace folders the user granted through Storage Access Framework (SAF).
