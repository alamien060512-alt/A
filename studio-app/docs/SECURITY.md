# Security and privacy

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Model downloads you start, and LAN/cloud providers you add and allow. Nothing else uses the network: no analytics, no telemetry, no update checks. |

There are no storage, camera, microphone or location permissions. Imports go through the system file picker.
`uses-native-library` entries for `libOpenCL.so` and `libcdsprpc.so` are optional. They exist only so that
hardware detection can tell "not exposed to apps" apart from "absent".

## Data

- Chats, providers, usage and benchmarks: Room database in app-private storage.
- Settings: DataStore, app-private.
- API keys: AES-256-GCM, with the key in the Android Keystore. Ciphertext is stored in a private preferences file.
  A key is sent only in the `Authorization` header to its own provider's base URL. Redirects are not followed,
  so a key can't be forwarded to another host. Keys are never logged and never put into prompts.
- Android cloud backup and device-to-device transfer are disabled (`allowBackup=false` and `data_extraction_rules.xml`).
- "Save chat history" off: every chat is deleted at each app start.

## Network rules (`ProviderRules`)

- Cloud providers must use `https://`.
- `http://` is accepted only for local-network hosts: RFC 1918, CGNAT, link-local, loopback, `.local`/`.lan`/`.home.arpa`, and single-label names.
- URLs with embedded credentials are refused.
- The cleartext permission in `network_security_config.xml` exists only for LAN servers. The rules above are enforced before any request.

## Untrusted content

- Model output is rendered as text. Links are shown with their URLs and are never opened automatically. Nothing in a reply is executed.
- Imported GGUF files: the header is parsed with size limits before anything is copied, and the file name is sanitised (no paths).
- Imported chat JSON: format checked, a message-count limit applied, all ids regenerated, and roles restricted to user/assistant/system.

## Not built yet

These belong to later phases, and the spec's rules for them still apply when they're built: agent approvals,
workspace scoping, a command-injection review for the terminal, MCP tool approvals, and archive path-traversal checks.
