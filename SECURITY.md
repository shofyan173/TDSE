# Security policy

TDSE is still a development build. Do not use it for an irreplaceable or production Telegram account until the native build succeeds, the app is validated on real devices, and authorization, database encryption, logout, file transfers, and release signing have been independently reviewed.

## Reporting

Do not publish account credentials, OTPs, API hashes, Telegram session databases, private signing keys, or keystore passwords in issues. Redact account identifiers and logs before sharing.

## Current protections

- Android Keystore-backed AES-GCM for small app secrets.
- Secret-name binding through AES-GCM additional authenticated data.
- Android secure-window flag.
- Android backup disabled; local secret preference files excluded from transfer rules.
- Separate application ID and private app storage.
- Official TDLib JSON-JNI bridge code with phone/code/password/email authorization paths.
- TDLib database encryption configured with a random key stored in the Keystore-backed vault.
- Saved Messages file listing, upload/download, export, and explicit logout cleanup.

These controls do not prove the whole app is secure. Native build verification, real-device login and transfer tests, remaining authorization/recovery states, transfer cancellation/retry/resume, background service behavior, local file-retention review, dependency supply-chain review, and release signing remain outstanding.

## Account safety

Use Telegram two-step verification and review active sessions from an official Telegram client. TDSE cannot guarantee account security merely by being a separate client.
