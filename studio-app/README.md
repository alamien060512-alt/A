# Local AI Studio (working title)

Local-first Android AI assistant and coding workspace, built tablet-first for the
Xiaomi Pad 8. **Status: phase 1 of 12 (foundation).** See `docs/FEATURE_MATRIX.md`
for exactly what works.

The name is a placeholder. To change it, see `docs/NAMING.md`; it's one line in
`gradle.properties`.

```bash
./gradlew :core:test            # runs anywhere with a JDK
./gradlew :app:assembleDebug    # needs an Android SDK (ANDROID_HOME or local.properties)
```

Docs: [Roadmap](docs/ROADMAP.md) · [Architecture](docs/ARCHITECTURE.md) ·
[Feature matrix](docs/FEATURE_MATRIX.md) · [Environment](docs/ENVIRONMENT_REPORT.md) ·
[Naming](docs/NAMING.md)
