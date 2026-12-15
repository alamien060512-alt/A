# Test report (2026-12-15)

All of these ran in the cloud build container (x86_64 Linux, JDK 21). **No test has run on an Android device.**

| Suite | Command | Result |
|---|---|---|
| Core (pure Kotlin) | `./gradlew :core:test` | 73 passed, 0 failed |
| App JVM tests (Robolectric) | `./gradlew :app:testDebugUnitTest` | 33 passed, 0 failed |
| Native bridge (host build, real models) | `llama/hosttest/run.sh` | 35 checks passed, including vision |
| Release APK (R8) | `./gradlew :app:assembleRelease` | builds; contains the CPU variants, `libggml-opencl.so`, `libggml-hexagon.so` and the HTP skels v73–v85 |

## What the app tests cover

- **Chat:** a provider reply streams and is saved. Images attached to a message are sent as content parts with that message only. Messages survive conversation updates: this is the regression test for the "invisible chat" bug.
- **Agent:** a scripted model reads a file, an edit waits for approval and then applies, a command runs, the agent answers, and Undo restores the files.
- **Documents:** docx extraction, storage and Q&A with numbered passages; PDF text per page (PDFBox).
- **Images:** sent as `image_url` data URLs. In "Local only" mode nothing is sent to a LAN provider, for image questions and image generation alike.
- **Audio:** the transcription multipart request (model, language, WAV); WAV encoding and resampling.
- **Image generation:** `b64_json` is decoded and saved.
- **MCP:** initialize and session id, tools/list, a tools/call answered over SSE (with a progress notification first), string→integer argument typing, tool names exposed to the agent as Network risk, and blocking by the processing mode.
- **Build Manager:** stdout and stderr are captured, the exit code is reported, the log is saved, and Stop kills a running command within a second.
- **Automation:** a run goes through the gateway and its result is kept; the processing mode blocks it.
- **Chat features:** the identity line ("Kiln, developed by imhungry1480") is in every system prompt; an attached spreadsheet's passages are added to the model's view of the question while the saved message stays the plain question; "Create picture" goes through `/images/generations` and stores a PNG on the reply, or asks the model to draw SVG when no image provider is set.
- **Drawing (native graphics):** an SVG renders to the expected pixels; Word and Excel exports read back through Kiln's own document reader. PDF export can't run under Robolectric (no native PDF writer), so it is verified only on a device.
- **Screenshots:** the wide dark and narrow light layouts render, including a streaming reply.

## Picture engine host test (`sdimage/hosttest`)

Real SD-Turbo checkpoint, x86 server with 4 cores (not the tablet): a missing model fails cleanly; the model loads in about 1.6 s;
a 512x512 picture with 2 steps takes about 89 s and is a real, photo-like image (checked by eye and by pixel statistics); the same
seed repeats exactly and another seed differs; Stop ends generation within a sampling step; a fresh model works after a Stop.
The Android arm64 library builds and exports only its 7 JNI functions (no ggml symbols). Speed on the Pad is not measured yet.

## Website builder, checked against real models

Qwen2.5-Coder-1.5B (the tablet's model) and Qwen2.5-0.5B were given the real site prompt on this server (about 35 s and 26 s, 2,000 to 3,200
characters of output). Both wrote the right shape but with typical small-model slips: a missing comma, `"..."` as a section title, the
word `cake` as an icon, a copied list of themes. The reader keeps what it can read and fills the rest in; the 1.5B output became a
complete 9-section site, rendered in Chromium at 1280 px and 390 px wide, in light and dark, with no console errors.

## What the native host test covers

The host test uses Qwen2.5-0.5B-Instruct, stories260K and SmolVLM-256M (with its mmproj), through the same `kiln_llama.cpp` the app uses. It checks:

- loading
- templates
- greedy answers
- KV-cache reuse
- stopping from the token callback and from another thread
- context limits
- token counting
- benchmarking
- choosing a device by name
- vision: SmolVLM read "The New York Times" from a test photo
- a corrupt image is reported as an error
- the cache is clean after a media turn

## On-device checklist (not yet done)

1. Install the APK. Usage › Hardware diagnostics should list OpenCL (Adreno) and the NPU (HTP) as usable if the
   vendor libraries are exposed to apps. Settings › Hardware › Compute device then offers them.
2. Load a 1.5B–3B model with Auto. The reply badge must say "NPU (Hexagon) N/N layers" or "GPU (OpenCL) …". If the
   accelerator refuses the model, the badge says CPU and gives the reason. Compare the tok/s figures with CPU.
3. Start a long reply, switch to another app for a minute, then come back. The notification should have shown
   progress, and the reply should be complete.
4. Chat: send several messages, leave the chat and reopen it. Every message must still be there.
5. Chat: attach a photo, a PDF, an Excel file and a short video; try "Create picture", then export an answer as PDF. Multimodal: import a PDF and ask about it; attach a photo to a vision model; record 10 s of speech; ask about a short video.
6. Projects → Agent → Build Manager on the Python template. Python is not on Android by default, so expect "not found".
7. Add an MCP server on your PC (LAN) and call a tool from the MCP screen, then from the agent.
8. Create an hourly automation that runs while charging, plug the tablet in, and wait for the notification.
