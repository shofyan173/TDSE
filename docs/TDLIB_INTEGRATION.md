# TDLib Android integration

The Android workflow builds the official TDLib source at a pinned commit, using the upstream Android example scripts. It builds the JSON-Java JNI interface for ARM64 and ARMv7, then places the generated JsonClient Java binding and native libraries into the Android app source set before Gradle compilation.

The native build is intentionally performed in CI rather than checking compiled binaries into Git. This keeps generated artifacts out of the repository and makes the TDLib source revision visible and repeatable.

## Current bridge

TdlibEngine currently:
- Creates a single TDLib JSON client.
- Initializes TDLib with an app-private database/files directory.
- Creates a random 256-bit database encryption key and stores it in the Keystore-backed SecretVault.
- Handles authorization-state updates and the initial phone/code/password steps.
- Exposes basic chat history and file download requests.

The engine still needs UI integration, request correlation, complete error handling, account lifecycle controls, and end-to-end transfer testing before release.
