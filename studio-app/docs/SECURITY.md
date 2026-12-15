# Security and privacy

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Model downloads you start, and LAN/cloud providers and MCP servers you add and allow. Nothing else uses the network: no analytics, no telemetry, no update checks. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `WAKE_LOCK` | Keep a reply, model load, build or automation running while Kiln is in the background. A notification with **Stop** is shown the whole time; the wake lock is released when the work ends (30-minute cap). |
| `POST_NOTIFICATIONS` | That notification, and "automation finished". Asked for at first launch; Kiln works without it. |
| `RECORD_AUDIO` | Multimodal › Audio › Record only. Asked for at first use. Audio stays in memory on the device unless you send it to a LAN/cloud model. |

There are no storage, camera or location permissions. Imports go through the system file picker; photos come from the
system camera app (`TakePicturePreview`), so Kiln never holds the camera. A `FileProvider` exposes only
`files/media/` (generated images), and only when you tap Share.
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

## Agent, terminal, MCP

- The coding agent sees only its project folder (`ScopedFs`: no absolute paths, no `..`, symlinks that escape are refused).
  Writes, deletions and commands wait for approval unless you chose a looser permission mode; every run is logged
  to `.kiln/agent-log.md` and can be undone.
- Commands (terminal, agent, Build Manager) run as the app's own Linux user with a private HOME and TMP. They can't
  reach other apps' data. They can reach the network if the command does so itself; the processing mode governs
  model and MCP traffic, not what a command you approve does.
- MCP tools are always **Network** risk: each call is shown with its arguments and waits for approval. A server is LAN
  or cloud like a provider; cloud MCP servers need `https://`, and the processing mode can block them all. Tokens are
  Keystore-encrypted and sent only as `Authorization: Bearer` to that server.
- Git credentials: HTTPS tokens per host, Keystore-encrypted.

## Online image maker

Pictures can optionally be made by a free online service (image.pollinations.ai). Nothing is sent unless you pick it
(Chat › Create picture, or Studio › Image) **and** Settings › Network allows Cloud; the picture description (not your chats,
files or name) is the only thing sent. The reply is checked to really be a PNG/JPEG/WebP of at most 20 MB, and redirects
must stay on https.

## Documents and media

- Office/OpenDocument extraction parses XML with DTDs and external entities disabled (no XXE) and skips zip entries
  over 50 MB. PDFs are parsed by PDFBox; password-protected PDFs are refused.
- Imported documents, attachments, recordings and generated images live in app-private storage.
