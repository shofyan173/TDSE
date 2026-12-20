# TDSE Security Policy

## Reporting

Do not include Telegram API hashes, login codes, Telegram passwords, session files, private keys, personal files or unredacted logs in bug reports.

## Security principles

- Credentials and session material are sensitive and must remain local to the device.
- Secret values must never appear in logs, analytics, crash reports or exported diagnostics.
- Sensitive local state must use authenticated encryption with keys protected by Android Keystore.
- Private app data must not be included in automatic cloud backup by default.
- Protected screens should use Android secure-window protections.
- The Android MVP must not expose local network services.
- Security claims require reproducible tests and documented limitations.

## Scope limitations

A third-party Telegram client cannot guarantee the security of the user's Telegram account by itself. Users should enable Telegram two-step verification, protect their device lock screen and review active Telegram sessions periodically.
