# Kiln

A local-first AI assistant for Android, built tablet-first for the Xiaomi Pad 8
(Snapdragon 8s Gen 4, 8 GB RAM). Models run on the device through llama.cpp.
LAN or cloud servers are used only when you add one, allow its location, and pick it for a chat.

**Status:** all 12 phases are built. That covers local inference on the CPU, Adreno GPU (OpenCL) or Hexagon NPU; chat with
attachments; the coding agent, editor, terminal and Git; documents, images, audio and video; MCP; automation; and the
build manager. Pictures can be made on the device (SD-Turbo, CPU), by a free online maker, or by your own LAN/cloud provider; video generation is not offered.
[docs/FEATURE_MATRIX.md](docs/FEATURE_MATRIX.md) is the exact list.
**Nothing has been run on a real device by the developer yet**, and GPU/NPU acceleration in particular needs confirming on the Pad.

## Build

```bash
git clone --recursive <repo>        # llama.cpp is a submodule (third_party/llama.cpp)
cd studio-app
./gradlew :core:test                # 63 pure-Kotlin tests; needs only a JDK 17+
./gradlew :app:testDebugUnitTest    # 30 Robolectric tests (chat, agent, media, MCP, builds, automation)
./gradlew :app:assembleDebug        # needs Android SDK 35, NDK 27.2.12479018, CMake 3.31.6 (GPU/NPU: see docs/BUILDING.md)
./gradlew :app:assembleRelease      # minified; uses keystore.properties if present, else the debug key
llama/hosttest/run.sh               # builds llama.cpp + the JNI bridge for your PC and runs 24 checks with real models
```

Outputs are in `app/build/outputs/apk/`. The app is arm64-v8a only.

## Using it

1. **Model Library**: download a model (Qwen2.5 Coder 1.5B is a good first choice), or import a `.gguf`.
2. **AI Chat**: new chat, pick the model in the header, type. Every reply shows where it ran (On device / LAN / Cloud) and its measured speed.
3. **Settings › Hardware**: resource profile, threads, mmap. Only hardware Kiln can actually use is offered here.
4. **Settings › Network**: add an OpenAI-compatible server (llama-server, Ollama, LM Studio…) and allow LAN or cloud.
5. **Usage / Performance**: usage per day, benchmarks, and the full hardware diagnostics report.

## Known limitations

- Inference runs on the CPU only. The GPU (Adreno/Vulkan/OpenCL) and NPU (Hexagon/QNN) are detected and
  reported, but no backend for them is compiled in, so they're never offered as options.
- Text only. Image, audio, video and document input aren't built yet.
- A reply that is still generating stops if Android kills Kiln in the background. The partial text is kept and marked "interrupted".
- Cost budgets aren't shown: Kiln has no pricing data, and won't invent any.
- Downloads use Android's DownloadManager, which needs the network the user started them on.

Docs: [Roadmap](docs/ROADMAP.md) · [Architecture](docs/ARCHITECTURE.md) · [Feature matrix](docs/FEATURE_MATRIX.md) ·
[Models and compatibility](docs/MODELS.md) · [Security and privacy](docs/SECURITY.md) · [Test report](docs/TEST_REPORT.md) ·
[Environment](docs/ENVIRONMENT_REPORT.md) · [Naming](docs/NAMING.md)
