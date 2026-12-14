# Test report (2026-12-14)

All of these ran in the cloud build container (x86_64 Linux, JDK 21). **No test has run on an Android device.**

| Suite | Command | Result |
|---|---|---|
| Core (pure Kotlin) | `./gradlew :core:test` | 32 passed, 0 failed |
| App JVM tests | `./gradlew :app:testDebugUnitTest` | 6 passed, 0 failed |
| Native bridge (host build, real models) | `llama/hosttest/run.sh` | 24 checks passed |
| Debug APK | `./gradlew :app:assembleDebug` | builds (87 MB) |
| Release APK (R8) | `./gradlew :app:assembleRelease` | builds (28 MB); JNI classes and methods kept (checked with dexdump); 7 CPU variants packaged |

## What the native host test covers

It uses Qwen2.5-0.5B-Instruct Q4_K_M and stories260K, through the same `kiln_llama.cpp` the app uses:

- Model loading, including a missing file failing cleanly.
- Chat-template formatting.
- Greedy answers: "Paris", then "Tokyo" in a follow-up turn, which reused 32 KV-cache tokens.
- Stop from the token callback.
- `requestStop()` from another thread, after which the cache stays coherent and generation still works.
- A prompt longer than the context is refused.
- Token counting and benchmarking.
- A model with no chat template returns null, so the app falls back to ChatML.

For reference, this x86 host measured pp128 ≈ 312 tok/s and tg32 ≈ 41 tok/s on the 0.5B model. That says nothing about the tablet.

## On-device checklist (not yet done)

1. Install `app-debug.apk`. Usage / Performance › Hardware diagnostics should list the CPU features, the GPU renderer, the Vulkan version and the thermal status, with the CPU as the only usable compute.
2. Settings › Hardware shows only CPU options. Nothing for GPU or NPU.
3. Model Library: download Qwen2.5 Coder 1.5B. Watch progress, then SHA-256 verification, then Installed.
4. Chat: send a message. The reply streams, and the badge says "On device", the model name and tok/s.
5. Stop mid-reply. Regenerate, then switch branches with < 1/2 >. Edit a user message.
6. Rotate the tablet and switch to another app. Kill Kiln mid-reply: on reopening, the reply is there, marked "interrupted".
7. Benchmark the 1.5B, 3B and 7B models in Model Manager. Note the RAM use and how hot the tablet gets.
8. Add a LAN llama-server and run Test. With "Local only" set, that chat must be blocked and nothing sent. Allow LAN, and it streams with a "LAN" badge.
