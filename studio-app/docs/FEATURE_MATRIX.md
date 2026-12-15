# Feature matrix

Statuses: **Tested** (built, and covered by passing automated tests), **Implemented** (built and compiles,
but not yet exercised on a device), **Partial**, **Unsupported**, **Planned**.
Mirrors `core/.../feature/FeatureMatrix.kt`; `CoreModelTest` fails if the two disagree.

Nothing has been run on the Xiaomi Pad 8 by the developer yet; GPU/NPU acceleration in particular must be confirmed there. "Tested" means automated tests on a development machine.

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
| Inference | Adreno GPU (OpenCL) and Hexagon NPU (HTP) backends | Implemented | Compiled in (Snapdragon toolchain); offered only if registered at runtime; CPU fallback with reason; verify on the Pad |
| Inference | Why-CPU reporting (badge reason + GPU/NPU start-up log) | Implemented | Load failures recorded on host test; device log needs the Pad |
| Inference | Background-safe generation (foreground service) | Implemented | Wake lock + notification with Stop; not yet run on a device |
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
| Chat | Messages kept when a conversation is updated | Tested | Fix: REPLACE had cascaded deletes |
| Chat | Chat-first UI: opens on a new chat, chats and tools in a sidebar, no home screen | Tested | Wide and narrow screenshot tests; UI not yet run on a device |
| Chat | Fixed identity: Kiln, developed by imhungry1480 | Tested | Added to every chat's system prompt; shown on the welcome page and in Settings |
| Chat | Attach PDF, Word, Excel, PowerPoint, OpenDocument, text; long files searched by passage | Tested | Passages with citations; scanned PDFs go to a vision model as pictures |
| Chat | Attach video (frames to a vision model) | Implemented | 6 frames, no sound; needs a device |
| Chat | Create picture: provider image generation, or the model draws SVG | Tested | Provider endpoint and drawing prompt tested; SVG rendering tested |
| Chat | SVG, Markdown tables shown as pictures and grids | Tested |  |
| Chat | Real files from requests (zip, PDF, Word, Excel, CSV, text) as file cards | Tested | Request detection and file building tested; PDF needs a device |
| Chat | Blurred progressive preview while a drawing is written | Tested | Partial SVG completion tested; animation UI not yet run on a device |
| Chat | Picture requests typed as plain chat go to an image maker (asks before turning on Cloud) | Tested | Request detection tested; dialog UI not yet run on a device |
| Images | On-device picture model (SD-Turbo via stable-diffusion.cpp, CPU) | Tested | Host test with the real model: loads, makes a 512x512 picture, same seed repeats, Stop works, reload works. arm64 library builds; speed on the Pad unmeasured |
| Images | Picture model in Get models (2 GB, SHA-256 verified) and quality setting | Tested | Catalog and routing tested; download UI not yet run on a device |
| Chat | Create picture uses the on-device model, with step progress and Stop | Tested | Routing tested with a stand-in generator; progress UI not yet run on a device |
| Images | Free online image maker (Pollinations), blocked unless Cloud is allowed | Implemented | Gating and image checks tested against a local fake server; the live service is untested |
| Chat | Date-grouped chat list, scroll-to-latest, Enter to send, bundled Inter font | Implemented | Screenshots checked; not run on a device |
| Chat | Export an answer as Word, Excel, text or .zip | Tested | Round-tripped through the document reader |
| Chat | Export an answer as PDF | Implemented | Android PdfDocument; Robolectric can't write PDFs, so verify on a device |
| Chat | Dictation and read-aloud in chat | Implemented | System speech recogniser and TTS engine |
| Chat | Website builder: the model writes the content, Kiln designs the site (8 themes, dark mode, mobile menu, works offline) | Tested | Run on the real Qwen2.5 Coder 1.5B and Qwen2.5 0.5B; rendered in Chromium at desktop and phone widths; preview card UI not yet run on a device |
| Chat | Change a built site by asking (colours, sections, titles) | Tested | Edit flow tested end to end with a stand-in model |
| Chat | Tolerant reading of small-model JSON (missing commas, comments, cut-off output, copied placeholders) | Tested | Cases taken from real model output |
| Images | Picture engine in its own process (crash or low-memory kill cannot close the app) | Tested | Message protocol tested; a real low-memory kill needs a device |
| Foundation | Reports why Kiln closed unexpectedly (Android exit reason, native trace, Java stack) | Implemented | Reads ApplicationExitInfo; needs a device to see a real report |
| Chat | Save code from replies as files, a .zip or a new project | Tested | File naming and zip unit-tested; save dialog UI not yet run |
| Chat | Sandboxed preview of HTML/CSS/JS and SVG from replies | Implemented | Page assembly tested; WebView needs a device |
| Chat | Image attachments and document text in chat | Tested | Provider path tested; local vision path host-tested |
| Agent | Coding agent with approvals, diffs and undo | Tested | Scripted model behind a fake LAN server |
| Agent | Repeat-call guard; Git tools only in Git repositories | Tested |  |
| Agent | Project-scoped filesystem | Tested |  |
| Code | Projects, templates, import/export | Implemented |  |
| Code | Code editor with diff view | Implemented | Compiles; not yet run on a device |
| Code | Terminal (Android shell) | Implemented | Only tools installed for the app's shell |
| Code | Git (JGit: clone, commit, branch, push, pull) | Implemented | HTTPS with Keystore tokens |
| Documents | Text extraction (docx, xlsx, pptx, odf, html, text) | Tested |  |
| Documents | PDF text per page (PDFBox) | Tested |  |
| Documents | Document Q&A with ranked passages and citations | Tested |  |
| Documents | Scanned PDFs read by a vision model | Implemented | Page rendering needs a device |
| Images | Image understanding (local projector or provider) | Tested | Local mtmd vision tested on host with SmolVLM; provider path tested |
| Images | Image generation | Partial | Through a LAN/cloud /images/generations endpoint only; no on-device diffusion |
| Audio | Recording and audio decoding to 16 kHz WAV | Implemented | Needs a device |
| Audio | Transcription (provider endpoint or local audio model) | Tested | Provider endpoint tested; local audio needs an audio model |
| Audio | Dictation and read-aloud (Android speech) | Implemented | System recogniser and TTS engine |
| Video | Video understanding (frames + optional transcript) | Implemented | Needs a device |
| Video | Video generation | Unsupported | No runtime that fits this device; not offered |
| Connect | MCP client (Streamable HTTP) as agent tools | Tested | Fake MCP server: session, SSE replies, typed args, mode gate |
| Connect | Automation (scheduled prompts) | Tested | Runs and mode gate tested; WorkManager scheduling needs a device |
| Builds | Build manager (tasks, live log, stop, history) | Tested |  |
| Builds | Release pipeline (signed APK) | Implemented | Gradle release build with R8; sign with your own key |
