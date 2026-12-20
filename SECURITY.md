# Security policy

TDSE is an unfinished application. Do not use it for a production Telegram account until Telegram authorization, encrypted database handling, app-lock enforcement, and release builds have been independently tested.

## Reporting

Do not publish account credentials, OTPs, API hashes, Telegram session databases, private signing keys, or keystore passwords in issues. Redact account identifiers and logs before sharing.

## Current protections

- Android Keystore-backed AES-GCM for small app secrets.
- Secret-name binding through AES-GCM additional authenticated data.
- Android secure-window flag.
- Android backup disabled; local secret preference files excluded from transfer rules.
- Separate application ID and private app storage.

These controls do not prove the whole app is secure. The Telegram engine, its database encryption key lifecycle, file transfer, process lifecycle, dependency supply chain, and release signing still require implementation and audit.

## Account safety

Use Telegram two-step verification and review active sessions from an official Telegram client. TDSE cannot guarantee account security merely by being a separate client.
