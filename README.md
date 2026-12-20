# TDSE — Telegram Drive Secure Edition

TDSE is an independent Android-first file workspace that connects to the user's own Telegram account. It is a clean-room application project; Telegram Drive is a feature and workflow reference, not an application binary or source-code dependency.

## Product goals

- Android APK only; package identity is separate from Telegram Drive.
- Browse and organize Telegram Saved Messages and selected channels as file storage.
- Upload, download, search, preview, rename and manage files where Telegram permits.
- Durable transfer queue with progress, retry, pause/resume and cancellation.
- Local-first operation: file transfers go directly between the app and Telegram.
- Security-first storage of credentials, session material and local metadata.

## Security baseline

- Never log API hashes, login codes, Telegram passwords, session keys or file contents.
- Keep secrets out of preferences, databases, crash reports and exported diagnostics.
- Use Android Keystore-backed key material; encrypt sensitive local state with authenticated encryption.
- Require explicit user authentication before revealing protected content; support PIN/biometric lock and configurable auto-lock.
- Exclude secrets and private app data from Android backup unless a reviewed encrypted recovery design is implemented.
- Block screenshots and sensitive task previews on protected screens.
- Validate downloaded content and publish completed files atomically.
- Do not expose local HTTP/WebDAV services in the Android MVP.
- Do not claim end-to-end encryption for ordinary Telegram uploads. Optional client-side file encryption must be a separately reviewed feature with documented recovery semantics.

## Telegram connection

The app requires the user's own Telegram API ID and API hash from Telegram's official developer portal. Login is performed through Telegram's supported MTProto authentication flow. TDSE must never ask the user to share credentials, login codes or session files with maintainers.

## Build and verification

The Android application is not considered release-ready until:
1. Debug and release builds succeed from a clean checkout.
2. Static analysis and unit tests pass.
3. Authentication, session restore, upload/download, retry and cancellation are tested.
4. Keystore protection, app lock, screenshot protection and backup exclusions are verified on-device.
5. The signed APK's package identity, certificate and SHA-256 are recorded.
6. A clean install and upgrade path are tested on supported Android versions.

## License

This project is being developed independently. Any later use of third-party libraries or protocol implementations must retain their license notices and comply with their distribution terms.
