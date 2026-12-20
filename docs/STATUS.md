# Development status

Last updated: 2026-12-21

## Completed in repository

- Android Gradle project configuration and GitHub Actions debug build workflow.
- Compose application shell.
- Separate package identity: com.shofyan173.tdse.
- Keystore AES-GCM vault for small secrets; secret names are authenticated as AAD.
- FLAG_SECURE window protection.
- Biometric/device credential gate with retry and foreground relock behavior.
- Local document picker with persisted read grants.
- Backup disabled and extraction exclusions for secret preferences.

## Blocking work before usable release

1. Build and pin official TDLib for Android ABIs; include generated Java bindings and native libraries.
2. Implement TDLib authorization states (phone number, code, optional password, recovery/error states) without logging secrets.
3. Generate a random TDLib database encryption key, persist it only in the Keystore-backed vault, and handle key loss safely.
4. Implement account/session lifecycle and sign-out that removes the local TDLib database only after explicit confirmation.
5. Implement remote file browsing, download/upload, progress, cancellation, retry, and safe temporary-file handling.
6. Add unit/instrumentation tests and validate on supported Android versions.
7. Produce a release-signed APK using a user-controlled signing key without sharing that key with maintainers.
8. Run dependency/license checks and a security review.

## Release gate

A build is not considered ready until CI passes, Telegram login works end-to-end against a test account, file transfer is verified, app lock and relock behavior are tested on devices, and a signed release APK is produced.
