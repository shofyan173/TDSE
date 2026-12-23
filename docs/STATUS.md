# Development status

## Product principle

TDSE is a Telegram Saved Messages file manager. Telegram Saved Messages is the source of truth for file contents; TDSE reads message metadata, retrieves thumbnails/previews on demand, and provides upload, download, search, sorting, sharing, and deletion controls. The local database is only an index/cache and transfer ledger. TDSE does not implement a separate cloud-storage backend.

Last updated: 2026-12-23

## Implemented in the development branch

- Android Gradle project and GitHub Actions debug build workflow.
- Compose application shell with Transfer, File Manager, and API Settings pages.
- Separate package identity: `com.shofyan173.tdse`.
- AES-GCM vault for Telegram API hash and TDLib database key; secret names are authenticated as AAD.
- `FLAG_SECURE` window protection and biometric/device-credential app lock.
- Local document picker and upload to Telegram Saved Messages.
- Pinned official TDLib JSON-JNI Android build pipeline for ARM64 and ARMv7.
- Phone, code, two-step-password, email verification, and optional registration authentication paths.
- Saved Messages discovery, message metadata listing, pagination, search, media categories, sorting, grid/list display, multi-select deletion, download, Save As, and sharing.
- Live insertion of newly received Saved Messages through TDLib message updates, plus a manual refresh action to re-read the newest 100 messages after reconnects.
- Media metadata includes message date, caption, and thumbnail file IDs; available thumbnails are downloaded and rendered in File Manager.
- Persistent local transfer-history ledger for uploads and downloads.
- Failed uploads can be retried from Transfer history across app-process restarts: the source copy is kept in app-private `filesDir/tdse_uploads`, while its path and MIME type are persisted in transfer-history schema v3. On startup, interrupted RUNNING uploads with an intact source are recovered as FAILED and can be retried. Completed uploads release the source copy and clear retry metadata; explicit logout removes the private upload directory. This survives process restarts/app updates, not app uninstall or user-data clearing. The retry action reuses the same history entry to avoid duplicate rows.
- Failed downloads are correlated to their Telegram file ID, recorded as failed in transfer history, and can be retried using the same history entry. The remote file ID is persisted in the local transfer database (schema migration v1 → v2), so retry references survive app restarts when the TDLib session/database remains intact. This restarts the download request; it is not byte-offset resume.
- Active user-initiated downloads now expose a cancel action in Transfer history, wired to TDLib `cancelDownloadFile`. The action removes the app's active history mapping and marks the entry CANCELLED; runtime behavior still requires device testing.
- Explicit logout; local TDLib session data and temporary uploads are removed after TDLib reports the session closed.
- Backup disabled and extraction exclusions for secret preferences.
- Thumbnail downloads are isolated from user download status and transfer history (commit `1050a60`).
- A built-in paginated PDF preview using Android `PdfRenderer` is available for downloaded PDF files.
- Full-resolution photo preview can be requested on demand from the photo entry in File Manager. The original Telegram photo file is downloaded through TDLib, excluded from the user transfer ledger, and shown in the in-app image dialog; thumbnails remain available for quick browsing.
- On-demand in-app video preview is implemented for Telegram video, video-note, and animation entries. TDLib downloads the media first, then an Android `VideoView` dialog plays the local cached file with playback controls; preview downloads are excluded from the user transfer ledger.
- Photo and thumbnail bitmap decoding now uses sampled dimensions and RGB_565 to reduce peak memory usage; cached originals remain unchanged.

## Remaining before release

1. Verify in-app video playback and full-resolution photo preview behavior with different Telegram media sizes, codecs, and large files on real devices.
2. Validate thumbnail quality, caching, and request volume with a large Saved Messages history.
3. Complete transfer queue scheduling/concurrency limits, true byte-offset resume where supported, background transfers, and queue-wide cancellation/reordering. Validate persistent upload retry and interrupted-upload recovery on real devices.
4. Validate live Saved Messages updates and manual refresh against messages sent from the regular Telegram app, including reconnect and duplicate handling.
5. Complete supported Telegram authorization recovery and QR/device-confirmation paths; do not expose unsupported passkey behavior as complete.
6. Add unit/instrumentation tests and dependency/license/security checks.
7. Validate TDLib JNI loading, login, upload/download/delete, app lock, and relock on real Android devices.
8. Produce a release-signed APK using a user-controlled signing key stored only in GitHub Actions secrets.

## Current validation

- Commit `cfcaa1742b6b099df58941ca25c5f88f8a44e3c9` completed GitHub Actions run #50988226663 successfully and produced the debug APK artifact.
- Commit `44a03acec2578b6d8805527758bc5f8d74092ad7` completed PR GitHub Actions run #190 successfully and produced a 35,187,236-byte debug APK artifact.
- Commit `74971e844dddd9dffe7d79092d1bd163d1a67f26` completed PR GitHub Actions run #194 successfully and produced a 35,195,469-byte debug APK artifact (SHA-256 `666ef48359b7f2e98160161bc673a3fb6df3d90d610d4edd0c83e6a333cc3f93`). This validates the photo and video preview code compiles and packages; device playback remains unverified.
- Commit `9a6e6665939008555f69fb3aede7e71a60753dc5` adds sampled bitmap decoding to limit preview memory use; run #195 was cancelled before compilation.
- Commit `754880fa21e921f42a96e1176a7132093d083a5d` adds retry for failed uploads when the temporary source file remains available; CI validation is pending.
- Commit `2290e5f5114c43c9bb49753d2365d1f703d5d3f1` completed GitHub Actions run #185 successfully and produced the debug APK artifact.
- CI success confirms compilation/package creation only; it does not replace runtime testing on an Android device.

## Release gate

A build is not considered ready until CI passes, Telegram login works end-to-end against a test account, file transfer is verified, app lock and relock behavior are tested on devices, and a signed release APK is produced.

- Commit `1c02e60a26d11dc650d83a004080885fd3973a99` completed GitHub Actions run #206 successfully and produced debug APK artifact ID `17583304132` (35,206,863 bytes). This validates download failure reporting and in-session retry code at compile/package level.
- Commits `f24c076df1b17ec011a80cbba1b1911885e119ba` and `669d44db71495ed68ed9bcae8e4173a973c18677` persist Telegram file IDs for download history and restore retry lookup after app restart. CI validation for these commits is pending.

- Commit `ff3be94ab408aee4e9c8698e7578dffeb789c033` completed GitHub Actions run #209 successfully, validating the v1→v2 transfer database migration and persisted download retry references at compile/package level.
- Commits `7ae8cd0fcf10bd5d20f618d7a659966b86f76af0` and `cc02430988e0d7c055287e17f6516f5dfb63ac13` add a TDLib download cancellation API and a Transfer history cancel control. CI validation is pending.


## Planned / wishlist (not implemented)

- Recursive folder upload with virtual folder hierarchy stored in a versioned Telegram-side index/manifest.
- Automatic index backup after folder/file changes and automatic restore after reinstall when the same Telegram account signs in. Telegram remains the file-content store; local DB remains a cache. Include integrity checks, versioning, conflict handling, and recovery from deleted index messages before implementation.
