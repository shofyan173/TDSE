# Third-party notices

## TDLib

TDSE's Android build downloads and builds the official Telegram Database Library (TDLib) from the upstream repository at https://github.com/tdlib/td.

Pinned source revision: ba53e6aefe05047ca11c476bfad519c5d580e7d5

TDLib is distributed under the Boost Software License, Version 1.0. The corresponding license text is packaged in the APK at assets/third_party/TDLIB_LICENSE.txt by the CI workflow.

## Telegram Drive source reference

The supplied Telegram Drive v4.7.0 source snapshot is licensed GPL-3.0-only. TDSE's current implementation is a separate Android rebuild and does not copy that desktop/Tauri source tree. If any code from that project is incorporated later, its copyright notices and GPL-3.0-only obligations must be preserved and reviewed before distribution.

## OpenSSL

The TDLib Android native build statically links OpenSSL 1.1.1w. It is distributed under the OpenSSL License and the original SSLeay license. The complete license text is packaged in the APK at assets/third_party/OPENSSL_LICENSE.txt.

## AndroidX

AndroidX libraries are used under their respective Apache License 2.0 terms. Their license texts and notices remain with their respective upstream distributions.
