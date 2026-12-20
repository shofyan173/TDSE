# Third-party notices

## TDLib

TDSE's Android build downloads and builds the official Telegram Database Library (TDLib) from the upstream repository at https://github.com/tdlib/td.

Pinned source revision: ba53e6aefe05047ca11c476bfad519c5d580e7d5

TDLib is distributed under the Boost Software License, Version 1.0. The corresponding license text is packaged in the APK at assets/third_party/TDLIB_LICENSE.txt by the CI workflow.

## Telegram Drive source reference

The supplied Telegram Drive v4.7.0 source snapshot is licensed GPL-3.0-only. TDSE's current implementation is a separate Android rebuild and does not copy that desktop/Tauri source tree. If any code from that project is incorporated later, its copyright notices and GPL-3.0-only obligations must be preserved and reviewed before distribution.

## OpenSSL

The TDLib Android native build statically links OpenSSL 3.5.10 LTS. It is distributed under Apache License 2.0. The exact upstream license text is packaged in the APK at assets/third_party/OPENSSL_LICENSE.txt. OpenSSL 3.5 LTS is supported through April 8, 2030.

## AndroidX

AndroidX libraries are used under Apache License 2.0. The full license text is packaged in the APK at assets/third_party/APACHE-2.0.txt.
