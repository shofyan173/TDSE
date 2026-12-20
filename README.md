# TDSE — Telegram Drive Secure Edition

TDSE is a separate Android client project intended to provide a security-focused Telegram file workspace. It uses its own Android application ID, com.shofyan173.tdse, and does not share private app storage or Telegram sessions with Telegram Drive or the official Telegram app.

## Current implementation status

This repository is under active development and is not yet a usable Telegram client.

Implemented foundation:
- Android/Kotlin application scaffold with Jetpack Compose.
- Separate application identity and Android 7.0+ minimum API (API 24).
- Android Keystore AES-256-GCM secret vault, with secret names authenticated as AES-GCM additional data.
- Screenshot and recent-task preview protection via FLAG_SECURE.
- Optional biometric / device-credential app gate.
- Local Android document picker.
- Backup disabled for the app and explicit exclusion rules for local secret preferences.
- Pinned official TDLib JSON-JNI Android build pipeline in GitHub Actions.
- Telegram login flow for phone number, one-time code, two-step password, email verification, and optional account registration with explicit terms consent.
- Saved Messages file list, document upload, file download, and export through Android's document picker.
- Confirmed TDLib logout flow that destroys its local session data and removes the local database key.
- GitHub Actions debug APK build workflow.

Not implemented yet:
- Remaining Telegram authorization edge cases such as password recovery, QR/passkey flows, and recovery states.
- Full chat and folder browser beyond Saved Messages.
- Robust transfer queue with cancellation, retry, resume, and background-service handling.
- Complete encrypted database recovery and sign-out lifecycle UX.
- Verified CI build, device testing, and release signing.

This is still a development build. Do not store irreplaceable files until the release gate is passed.

## Build

The GitHub Actions workflow builds a debug APK on pushes to rebuild/** and on pull requests targeting main. Debug artifacts are not release-signed.

## Security

Read SECURITY.md and docs/SECURITY_MODEL.md. Never send OTPs, Telegram passwords, API hashes, session files, keystore files, or signing passwords to contributors or chat assistants.

## License

The planned Telegram engine is TDLib, licensed under the Boost Software License. Any code reused from Telegram Drive must retain its original GPL-3.0-only obligations and notices. See LICENSE-AND-NOTICES.md before adding upstream code.
