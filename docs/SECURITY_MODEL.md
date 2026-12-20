# TDSE security model

## Trust boundaries

- Telegram network/API: handled by TDLib once integrated.
- Local Telegram database: must be encrypted by TDLib with a random key supplied by TDSE.
- TDSE small secrets: encrypted with AES-256-GCM using a non-exportable Android Keystore key.
- UI surfaces: protected with Android FLAG_SECURE; app lock uses AndroidX BiometricPrompt.
- User-selected local files: accessed through Android's Storage Access Framework grants.

## Required invariants

- Never log OTPs, passwords, API hashes, database keys, authorization state payloads, or file contents.
- Never import another app's private session or attempt to read another app's sandbox.
- Do not store Telegram database encryption keys in plaintext preferences, source code, or build artifacts.
- Do not silently reset a lost database key; explain that encrypted local data may become unrecoverable.
- Do not expose a local HTTP/WebDAV/file server to the LAN.
- Disable Android backup for secrets and session data.
- Do not claim that a separate app prevents phishing, SIM swaps, malware, rooted-device compromise, or Telegram-side account takeover.

## Known limitations

The Telegram engine and its local database encryption flow are not implemented yet. The current repository is a foundation only, not a hardened Telegram client.
