# TDSE — Telegram Drive Secure Edition

TDSE is a separate Android client project intended to provide a security-focused Telegram file workspace. It uses its own Android application ID, com.shofyan173.tdse, and does not share private app storage or Telegram sessions with Telegram Drive or the official Telegram app.

## Current implementation status

This repository is under active development. A debug APK CI build has succeeded, and the app includes a basic Telegram login and Saved Messages file flow. Recent transfer-history changes still require CI verification and real-device testing. It is not release-ready.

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
- Encrypted database recovery after Keystore loss and complete account/session lifecycle UX beyond the explicit logout path.
- Verified CI build, device testing, and release signing.

This is still a development build. Do not store irreplaceable files until the release gate is passed.

## First connection

TDSE requires a Telegram API ID and API hash created by the account owner at https://my.telegram.org. They are entered locally in the app; the API hash is encrypted in Android Keystore storage. TDSE does not contain shared API credentials and does not import Telegram Drive's private session. Sign in as a new client session; the original Telegram Drive app remains separate.

Never share Telegram OTPs, two-step passwords, API hashes, session databases, or signing keys with anyone.

**Important:** the Saved Messages backend is a Telegram Cloud Chat, not an end-to-end encrypted Secret Chat. Telegram states that Cloud Chats use client-server/server-client encryption, while only Secret Chats use end-to-end encryption; Secret Chats are not part of the cloud. Do not store highly sensitive documents in this drive workflow.

## Build

The GitHub Actions workflow builds a debug APK on pushes to rebuild/** and on pull requests targeting main. Debug artifacts are development-signed, not release-signed.

## Security

Read SECURITY.md and docs/SECURITY_MODEL.md. Never send OTPs, Telegram passwords, API hashes, session files, keystore files, or signing passwords to contributors or chat assistants.

## License

The planned Telegram engine is TDLib, licensed under the Boost Software License. Any code reused from Telegram Drive must retain its original GPL-3.0-only obligations and notices. See THIRD_PARTY_NOTICES.md before adding upstream code.
