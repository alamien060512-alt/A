# Development environment report (phase 1)

Inspected in the cloud build container where this milestone was written.

| Item | Found | Effect |
|---|---|---|
| JDK | OpenJDK 21 | Builds `:core`; targets Java 17 bytecode |
| Gradle | 8.14.3 (wrapper committed) | OK |
| Android SDK | **Not installed**. Installing it was blocked by this session's permission policy (it needs SDK licence acceptance) | `:app` not compiled; `settings.gradle.kts` skips it automatically |
| Network | Google Maven, Maven Central, Gradle Plugin Portal reachable (Central rate-limits bursts) | Dependencies resolve |
| Device | None attached | No on-device testing; nothing about the Xiaomi Pad 8 has been measured yet |

## To build the app

1. Install Android Studio (or the command-line tools) and accept the SDK licences.
2. Install `platforms;android-35` and `build-tools;35.0.0`.
3. In `studio-app/`, run `./gradlew :core:test :app:assembleDebug`.
4. Install `app/build/outputs/apk/debug/app-debug.apk` on the tablet.
