# TDSE security model

## Trust boundaries

- Telegram network/API: handled by the official TDLib JSON-JNI client integration; the native build and device behavior still require verification.
- Saved Messages: a Telegram Cloud Chat. It uses client-server/server-client encryption, not end-to-end encryption. Secret Chats are end-to-end encrypted but are device-specific and not part of Telegram Cloud, so they are not the storage backend for this drive workflow.
- Local Telegram database: configured for TDLib encryption with a random 256-bit key held in the Keystore-backed vault.
- TDSE small secrets: encrypted with AES-256-GCM using a non-exportable Android Keystore key.
- UI surfaces: protected with Android FLAG_SECURE; app lock uses AndroidX BiometricPrompt.
- User-selected local files: accessed through Android's Storage Access Framework grants; upload staging and downloaded cache remain inside app-private storage until cleanup/export.

## Required invariants

- Never log OTPs, passwords, API hashes, database keys, authorization state payloads, or file contents.
- Never import another app's private session or attempt to read another app's sandbox.
- Do not store Telegram database encryption keys in plaintext preferences, source code, or build artifacts.
- Do not silently reset a lost database key; explain that encrypted local data may become unrecoverable.
- Do not expose a local HTTP/WebDAV/file server to the LAN.
- Disable Android backup for secrets and session data.
- Do not claim that a separate app prevents phishing, SIM swaps, malware, rooted-device compromise, or Telegram-side account takeover.

## Known limitations

The TDLib bridge, phone/code/password/email/registration flows, Saved Messages file listing, upload/download, export, and explicit logout are implemented in source. A debug CI build has succeeded for an earlier code revision; newer transfer-history changes require another successful CI run and real-device validation. Do not upload highly sensitive documents to Saved Messages: Telegram documents Cloud Chats as client-server/server-client encrypted, while only Secret Chats use end-to-end encryption; Secret Chats are not cloud-synced. Password recovery, QR/passkey authorization, full chat/folder browsing, transfer retry/resume/cancellation, and background transfer service are still incomplete. Downloaded cache files are app-private and rely on Android device file-based encryption; they are not separately encrypted by TDSE. The app lock is a UI gate and does not make a rooted or compromised device safe. This project is not yet a hardened or release-ready Telegram client.
