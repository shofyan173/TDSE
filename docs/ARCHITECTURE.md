# TDSE Architecture & Build Plan

## Scope

A new Android application inspired by Telegram Drive's file-workspace workflow. The existing Telegram Drive v4.7.0 archive is used only to understand user-facing workflows and feature expectations. Its missing native Android project means it is not a directly buildable Android source package.

## Proposed stack

- Kotlin + Jetpack Compose for Android UI.
- Android Keystore for non-exportable wrapping keys.
- Room for non-secret metadata and transfer queue state.
- Encrypted, app-private storage for session-related secrets and sensitive metadata.
- WorkManager for durable background transfer scheduling, subject to Android background execution limits.
- A maintained MTProto/TDLib integration selected only after license, Android ABI, API compatibility and security review.

## Milestones

### M0 — Foundation
- Separate application ID and signing configuration.
- Compose navigation, theme, app lock shell and settings.
- Secure storage abstraction, redacted logging and backup policy.
- CI build and test workflow.

### M1 — Telegram authentication
- User-provided API ID/hash stored securely.
- Phone/code/password authentication and session restoration.
- Explicit logout and local-session deletion.
- No session import from another app.

### M2 — File workspace
- Saved Messages and channel listing.
- Folder-like organization, file listing, search and sorting.
- Upload/download with progress, retry, pause/resume and cancellation.

### M3 — Preview and reliability
- Image/PDF/media preview.
- Atomic download publication, integrity checks and recovery after process death.
- Network and storage pressure tests.

### M4 — Security hardening and release
- PIN/biometric lock, auto-lock and protected task snapshots.
- Security review of session persistence, backup and diagnostics.
- Device matrix, signed APK verification and release notes.

## Security decisions

- Do not copy Telegram session databases from Telegram Drive or Telegram clients.
- Do not transmit API credentials, login codes, passwords or session data to any server controlled by TDSE.
- No local REST, WebDAV or LAN listener in the Android MVP.
- Do not add optional file encryption until format, key derivation, recovery and interoperability have been independently reviewed.
- Security features are not considered implemented until code and device tests demonstrate them.
