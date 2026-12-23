# TDLib Android integration

The Android workflow builds the official TDLib source at a pinned commit, using the upstream Android example scripts. It builds the JSON-Java JNI interface for ARM64 and ARMv7, then places the generated JsonClient Java binding and native libraries into the Android app source set before Gradle compilation.

The native build is intentionally performed in CI rather than checking compiled binaries into Git. This keeps generated artifacts out of the repository and makes the TDLib source revision visible and repeatable.

## Current bridge

TdlibEngine currently:
- Creates a single TDLib JSON client.
- Initializes TDLib with an app-private database/files directory.
- Creates a random 256-bit database encryption key and stores it in the Keystore-backed SecretVault.
- Handles authorization-state updates for phone/code/password, email verification, and optional registration.
- Supports explicit TDLib logOut; local account database and encryption key are cleared only after TDLib reports a closed session.
- Discovers the self/Saved Messages chat, reads chat history, extracts supported media metadata, uploads documents to a selected chat, downloads files, and reports transfer progress.
- Creates private Telegram broadcast channels for TDSE folders, registers known folder-channel IDs, and routes uploads to the matching channel.
- Stores TDSE folder-path to Telegram chat-ID mappings in app-private preferences and browses media in the selected folder channel.
- Deletes upload staging files after TDLib confirms successful upload; logout removes remaining temporary staging data.

The current UI now connects the engine to phone/code/password/email authorization, optional account registration with explicit terms consent, discovers the Saved Messages chat, creates private Telegram channels for TDSE folders, recursively uploads device folder trees into matching channels, browses channel contents in File Manager, downloads remote files, and exports completed downloads with Android's document picker.

Remaining work includes password recovery and QR/passkey authorization, broader request/error correlation, pagination and richer folder management, transfer cancellation/retry/resume, cleanup of failed/stale upload staging files, background transfer operation, and end-to-end device testing before release.
