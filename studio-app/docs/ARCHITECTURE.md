# Architecture

```
studio-app/
  core/    Pure Kotlin/JVM, no Android. Settings model, capability states and visibility rule,
           GGUF reader, compatibility + memory estimate, model catalog, Markdown parser,
           UTF-8 stream decoder, stop-sequence filter, context fitting, message tree (branches),
           routing modes, provider URL rules, resource profiles, feature matrix.
           Generated at build time: AppBrand (from gradle.properties) and LlamaRuntime
           (the architecture list parsed from the pinned llama.cpp source).
  llama/   Android library. CMake builds third_party/llama.cpp (pinned submodule, b13267)
           with every arm64 CPU variant; kiln_llama.cpp is the JNI bridge; LlamaEngine
           runs every native call on one thread.
  app/     Compose UI, Room (chats, providers, usage, benchmarks), DataStore (settings),
           Keystore secret store, hardware probe, model repository, inference controller,
           chat service, OpenAI-compatible client.
  third_party/llama.cpp   git submodule
```

## Request flow

1. The chat screen calls `ChatService.send()`. The user message is saved, then `reply()` resolves the
   chat's target: a local model file, or one named provider.
2. **Routing gate.** `ProcessingMode.allows(location)` must pass. If it doesn't, an error reply is
   saved ("Blocked … nothing was sent"). There's never a fallback to another location.
3. **Local path.** `InferenceController.ensureLoaded()` checks compatibility and estimated memory,
   then unloads any other model and loads this one. `ContextWindow.fit()` drops the oldest turns to fit.
   `LlamaEngine.generate()` formats the prompt with the model's own chat template (ChatML only if it has
   none, which is flagged on the reply), reuses the KV-cache prefix, and streams tokens.
4. **Remote path.** Daily limits are checked, then `/v1/chat/completions` streams the reply. Usage
   comes from the server, or is estimated and labelled as such.
5. The partial reply is saved about every 750 ms, so a killed process leaves an "interrupted" reply,
   not a lost one.

## Truthful reporting

- **Backends.** The backend shown is the one llama.cpp actually loaded (`ggml_backend_dev_*`, plus the
  CPU feature string of the variant it picked). It is never derived from the device name.
- **Capabilities.** Each has five states (`CapabilityState`). Settings, selectors and cards appear only
  for `Usable` ones. Everything else is explained on Usage / Performance › Hardware diagnostics.
- **Estimates.** Memory needs and missing token counts are labelled as estimates. Costs are not shown at all.

## Dependencies

| Dependency | Version | Licence |
|---|---|---|
| llama.cpp / ggml | b13267 | MIT |
| Android Gradle Plugin | 8.7.3 | Apache-2.0 |
| Kotlin / KSP | 2.1.0 / 2.1.0-1.0.29 | Apache-2.0 |
| Compose BOM | 2024.12.01 | Apache-2.0 |
| AndroidX Activity / Lifecycle / DataStore / Room | 1.9.3 / 2.8.7 / 1.1.1 / 2.6.1 | Apache-2.0 |
| kotlinx.coroutines | 1.9.0 | Apache-2.0 |
| LLVM OpenMP (libomp, from the NDK) | NDK 27.2 | Apache-2.0 with LLVM exception |

Model licences are listed per model in docs/MODELS.md and shown before each download.
