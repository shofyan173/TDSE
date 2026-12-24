# TDSE device verification plan

This checklist must be completed with a real Telegram test account. A successful GitHub Actions build is only a compile/package check.

## Test devices

Record each device, Android version, app build SHA, and test date before testing.

| Device | Android | Build SHA | Date | Result |
|---|---|---|---|---|
| Primary Android device | | | | Pending |
| Secondary Android device | | | | Pending |

## Account and recovery

- [ ] Fresh install; enter API ID/hash and complete Telegram authorization.
- [ ] Close and relaunch TDSE; confirm the TDLib session reconnects without asking for API hash again.
- [ ] Create nested folders; confirm each Telegram channel is created and folder index is written to Saved Messages.
- [ ] Clear TDSE app data/reinstall, sign into the same Telegram account, and confirm the folder index restores the same Chat IDs.
- [ ] Archive a TDSE folder channel in the regular Telegram app; confirm TDSE can still open and browse it.
- [ ] Rename a folder with descendants; confirm paths update and file contents remain in the original Telegram channels.
- [ ] Move a folder to an existing parent; confirm paths update and folder Chat IDs remain unchanged.

## Upload and transfer queue

- [ ] Upload multiple mixed files; confirm one-at-a-time upload scheduling and correct destination.
- [ ] Upload a nested Android document-tree folder; confirm each file lands in its matching folder channel.
- [ ] Interrupt network during upload; confirm the item fails visibly and its local retry source remains available.
- [ ] Force-stop and relaunch during a queued/running upload; confirm interrupted work is marked retryable rather than left stuck.
- [ ] Retry a failed upload; confirm the file appears exactly once in Telegram and history becomes Completed.
- [ ] Download a small file and a large file; confirm output bytes and filename.
- [ ] Cancel a download and retry it; confirm status transitions and resulting file integrity.

## File manager, search, and previews

- [ ] Refresh Saved Messages after sending files from the regular Telegram app; confirm no duplicate rows.
- [ ] Search globally across Saved Messages and multiple folder channels; confirm the category filter narrows results.
- [ ] Browse beyond the newest 100 messages using history pagination.
- [ ] Verify list/grid layouts, sorting, multi-select, copy, move, delete, rename, and details.
- [ ] Preview JPG/PNG, video, and PDF; test large files and low-memory conditions.
- [ ] Confirm thumbnails do not appear as user downloads in transfer history.

## Security and reliability

- [ ] Enable app lock; background and resume the app; confirm authentication is required.
- [ ] Confirm sensitive screens are hidden in Android Recents and screenshots are blocked.
- [ ] Test logout; confirm TDLib session data and temporary upload copies are removed.
- [ ] Test reconnect after airplane mode/network changes.
- [ ] Verify the APK starts on every supported ABI included in the build.

## Result log

For every failed item, record the device, Android version, exact steps, expected result, actual result, and relevant logcat excerpt. Do not mark the release ready until all critical items pass.
