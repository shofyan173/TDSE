# Development status

## Product principle

TDSE is a Telegram Saved Messages file manager. Telegram Saved Messages is the source of truth for file contents; TDSE reads message metadata, retrieves thumbnails/previews on demand, and provides upload, download, search, sorting, sharing, and deletion controls. The local database is only an index/cache and transfer ledger. TDSE does not implement a separate cloud-storage backend.

Last updated: 2026-12-24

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
- Failed uploads can be retried across app-process restarts. The source copy is held in app-private `filesDir/tdse_uploads`; its path and MIME type are persisted in transfer-history schema v3. On startup, interrupted RUNNING uploads with an intact source are changed to FAILED and made retryable. A successful upload clears retry metadata and removes its private source copy. This survives process restarts and app updates, but not app uninstall or user-data clearing.
- Failed downloads are correlated to their Telegram file ID, recorded as FAILED in transfer history, and can be retried using the same history entry. The remote file ID is persisted in local schema v2; retry restarts the download request and is not byte-offset resume.
- Active user-initiated downloads expose a cancel action wired to TDLib `cancelDownloadFile`. Runtime behavior still requires device testing.
- Explicit logout; local TDLib session data and temporary uploads are removed after TDLib reports the session closed.
- Backup disabled and extraction exclusions for secret preferences.
- Thumbnail downloads are isolated from user download status and transfer history.
- Built-in paginated PDF preview using Android `PdfRenderer`.
- On-demand full-resolution photo preview and video/video-note/animation preview, downloaded through TDLib and shown in-app; preview downloads are excluded from the user transfer ledger.
- Photo and thumbnail bitmap decoding uses sampled dimensions and RGB_565 to reduce peak memory usage; cached originals remain unchanged.

## Google Drive-style File Manager (development branch)

- Folder cards, folder breadcrumb navigation, file search within the open Telegram chat, media-category filters, and grid/list layouts.
- Sort files by date, name, or size.
- File details dialog with type, size, message ID, date, caption, and current folder.
- Multi-select files and perform bulk copy, move, or delete.
- Copy and move use TDLib `forwardMessages` with `send_copy=true`; move removes the source message only after Telegram confirms the copied messages and accepts source deletion.
- Rename is implemented as download → upload a renamed copy to the same Telegram chat → delete the original only after Telegram confirms the new message. If the new upload fails, the original remains.
- Rename is a Telegram re-upload operation, not an in-place metadata edit; large files consume download and upload bandwidth and temporary app storage.
- Folder-path mapping is cached in app-private preferences and backed up as a versioned manifest in Saved Messages so another TDSE installation can restore folder-to-Chat-ID mappings.
- Search within the open Telegram chat, plus global filename search across Saved Messages and every locally registered TDSE folder channel. Global search scans up to 5,000 recent messages per storage chat (up to fifty 100-message pages), with the active media-category filter also applied to global results. Older results remain accessible by opening the folder and using history pagination.
- Folder upload recursively walks the selected Android document tree, creates/reuses a Telegram channel for each subfolder, and routes files into the corresponding channel.
- Folder channel Chat IDs are cached locally and registered with TDLib on connection. Opening a folder requests its history by Chat ID, so archiving that channel in Telegram should not remove the mapping or change the ID used by TDSE. This behavior still needs end-to-end verification on a real account after archiving a channel.
- A versioned `TDSE_DRIVE_INDEX_V1` manifest is written as chunked text messages in Saved Messages. It stores folder paths and Chat IDs (not file contents), is read automatically after Saved Messages becomes ready, merges with the local cache, and is refreshed after folder creation or folder-tree preparation. Recovery scans up to 5,000 messages and selects the complete generation with the newest embedded update timestamp; it no longer stops at an older complete generation. Real-account reinstall/recovery and archived-channel access still require device verification.
- Drive UI now has a compact workspace header, connection indicator, summary cards, clearer upload actions, folder empty state, and separate global-search and current-folder filter fields. Existing category filters also narrow global search results.

## Remaining before release

1. Verify upload success cleanup, failed-upload retry after process restart, and interrupted-upload recovery on real devices.
2. Verify download cancellation/retry and database migrations with a Telegram test account.
3. Add pause/resume and cancel controls for queued/running uploads, persist full queue target metadata, and implement a foreground transfer service for reliable background work. Upload requests are now serialized through an in-memory queue; failed upload sources remain available for manual retry. True byte-offset resume still needs TDLib/device verification.
4. Validate live Saved Messages updates and manual refresh against messages sent from the regular Telegram app, including reconnect and duplicate handling.
5. Test photo/video/PDF previews with different media sizes, codecs, large files, and low-memory devices.
6. Complete supported Telegram authorization recovery and QR/device-confirmation paths; do not expose unsupported passkey behavior as complete.
7. Add unit/instrumentation tests and dependency/license/security checks.
8. Validate TDLib JNI loading, login, upload/download/delete, app lock, and relock on real Android devices.
9. Produce a release-signed APK using a user-controlled signing key stored only in GitHub Actions secrets.

## Current validation

- Latest branch head before this change: `263815ac33a6e8620d12c5d8c4262b5168003af5`.
- GitHub Actions PR run #215 passed for that exact commit: [run #215](https://github.com/shofyan173/TDSE/actions/runs/51207380246).
- Run #215 produced debug artifact `TDSE-debug-apk`, 35,209,207 bytes, SHA-256 `8580a019f2d93d496f27870c60d97af73b9423f75f638f2216dec3f72ccbf21b`. The artifact is temporary and expires 2027-01-06.
- CI success confirms native build, Gradle compilation, and APK packaging only. It does not prove Telegram runtime behavior or replace testing on physical Android devices.
- Earlier run #209 passed for commit `ff3be94ab408aee4e9c8698e7578dffeb789c033`, validating the v1→v2 transfer database migration and persisted download retry references at compile/package level.

## Device verification

- Manual real-device/account test matrix: [`DEVICE_TEST_PLAN.md`](DEVICE_TEST_PLAN.md). Fresh-install recovery, archived-channel access, interrupted transfers, previews, app lock, and ABI coverage remain unverified until the checklist is run on physical devices.

## Release gate

A build is not considered ready until CI passes for the latest source, Telegram login works end-to-end against a test account, file transfer is verified, app lock/relock and recovery are tested on devices, and a signed release APK is produced.

## Remaining manifest hardening

- Manifest integrity is checked by generation, chunk count, Base64 decoding, and JSON version. Incomplete or malformed generations are ignored; if no usable Telegram manifest exists, the app can seed it from the local folder map.
- A formal conflict-resolution UI and manifest tombstone/deletion recovery remain future hardening work. Recovery pagination is bounded to 5,000 messages; very old manifests beyond that window require manual recovery.
- Folder rename and move now remap the selected folder path and all descendant paths while preserving Telegram Chat IDs, then sync the updated manifest to Saved Messages. Folder deletion is intentionally not exposed yet: deleting only the index would orphan channel contents, while deleting Telegram channels requires a separate destructive confirmation and recovery design.
