# Development status

## Product principle

TDSE is a Telegram Saved Messages file manager. Telegram Saved Messages is the source of truth for file contents; TDSE reads message metadata, retrieves thumbnails/previews on demand, and provides upload, download, search, sorting, sharing, and deletion controls. The local database is only an index/cache and transfer ledger. TDSE does not implement a separate cloud-storage backend.

Last updated: 2026-12-21

## Completed in repository

- Android Gradle project configuration and GitHub Actions debug build workflow.
- Compose application shell.
- Separate package identity: com.shofyan173.tdse.
- Keystore AES-GCM vault for small secrets; secret names are authenticated as AAD.
- FLAG_SECURE window protection.
- Biometric/device credential gate with retry and foreground relock behavior.
- Local document picker with persisted read grants.
- Pinned official TDLib JSON-JNI Android build pipeline for ARM64 and ARMv7.
- Phone, code, two-step-password, email verification, and optional registration login UI and engine calls.
- Saved Messages chat discovery and recent media metadata listing.
- Media metadata now includes Telegram message date, caption, and thumbnail file IDs; File Manager requests available thumbnails and renders them in grid/list entries.
- Document upload to Saved Messages, download requests, and Save As through Android's document picker.
- Explicit logout confirmation; after TDLib reports the session closed, local Telegram directories, temporary uploads, and database key are removed.
- Backup disabled and extraction exclusions for secret preferences.

## Blocking work before usable release

1. Verify the latest CI build after transfer-history changes and verify the generated JNI library loads on real Android devices.
2. Complete remaining authorization states including password recovery, QR/passkey, and device-confirmation flows.
3. Add complete account/session lifecycle and sign-out that removes the local TDLib database only after explicit confirmation.
4. Complete transfer queue cancellation, retry/resume, reliable per-file progress, background operation, and temporary upload cleanup. A persistent metadata-only transfer ledger has been added, but its end-to-end behavior still needs validation.
5. Add pagination and a full chat/folder browser beyond Saved Messages.
6. Add unit/instrumentation tests and validate on supported Android versions.
7. Produce a release-signed APK using a user-controlled signing key without sharing that key with maintainers.
8. Add thumbnail retrieval and internal photo/video/PDF preview.
9. Complete remaining Telegram authorization states and automatic Saved Messages synchronization.
10. Add automated tests and perform a full security and dependency review.
8. Run dependency/license checks and a security review.

## Release gate

A build is not considered ready until CI passes, Telegram login works end-to-end against a test account, file transfer is verified, app lock and relock behavior are tested on devices, and a signed release APK is produced.
