# Architecture

```
studio-app/
  core/   Plain Kotlin/JVM. Product rules with no Android dependency:
          navigation model, capability states + visibility rule,
          typed settings (validation, defaults, encoding), feature matrix,
          AppBrand (generated from gradle.properties).
          Builds and tests on any JDK.
  app/    Android (Compose, Material 3). UI shell, screens, DataStore.
```

Planned modules as phases land: `inference` (NDK/llama.cpp), `providers`
(LAN/cloud adapters), `agent`, `workspace` (scoped filesystem), `terminal`,
`git`, `mcp`, `media`, `documents`, `persistence` (Room), `security` (Keystore).
Each one depends on `core`, never the other way round.

## Principles in code

- **Truthful capability reporting.** `CapabilityState` has the five states from
  the spec. `CapabilityVisibility` lets only `Usable` capabilities reach
  settings and selectors. Everything else is shown only on diagnostics.
- **No fake controls.** A setting exists in `Settings.all` only when the app
  honours it. Screens whose phase hasn't shipped show `PlannedScreen`, which
  has no controls.
- **Corrupt storage can't crash the app.** Stored values are decoded and
  validated in `core`. Anything invalid reads as the default.
- **Process death.** The current screen is held in `rememberSaveable`. Settings
  live in DataStore.
- **Privacy.** Phase 1 requests no permissions and makes no network calls.
  `data_extraction_rules.xml` keeps app data out of cloud backup and device
  transfer.

## Dependencies (phase 1)

| Dependency | Version | Licence |
|---|---|---|
| Android Gradle Plugin | 8.7.3 | Apache-2.0 |
| Kotlin | 2.1.0 | Apache-2.0 |
| Compose BOM | 2024.12.01 | Apache-2.0 |
| AndroidX Activity / Lifecycle / DataStore / Core | 1.9.3 / 2.8.7 / 1.1.1 / 1.15.0 | Apache-2.0 |
| kotlinx.coroutines | 1.9.0 | Apache-2.0 |

These versions are known to work together, not necessarily the newest
releases. Bump them once the app module compiles.
