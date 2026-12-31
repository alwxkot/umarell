# Contributing to Umarell

Thanks for your interest in improving **Umarell**!

## Reporting Bugs & Suggesting Ideas
- Check existing [Issues](https://github.com/alwxkot/umarell/issues) before opening a new one.
- For bug reports, please include your **Android version**, **device model / OEM firmware** (e.g., Pixel, Samsung One UI, vivo OriginOS, Xiaomi HyperOS), and **Umarell version**.
- Ideas for new visual styles/themes, UX gestures, and language support are very welcome!

## Building from Source
1. Clone the repository.
2. Download the base speech model (`en-ru-uk.tzf`):
   - On Windows: run `.\Fetch-Model.ps1`
   - On macOS/Linux:
     ```bash
     mkdir -p app/src/main/assets/models
     curl -L https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz | gunzip > app/src/main/assets/models/en-ru-uk.tzf
     ```
3. Build TinyASR static libraries from `third_party/tinyasr` for Android targets (`aarch64-linux-android`, `armv7-linux-androideabi`, or `x86_64-linux-android` for emulator) into `app/src/main/cpp/prebuilt/<abi>/libtinyasr.a`.
4. Build with Gradle (`./gradlew assembleDebug` or `.\Build-Umarell.ps1 -RebuildNative` on Windows).

## Pull Requests
- Keep PRs focused and small.
- Respect offline-first privacy: recording and transcription must never require network access.
- Verify `lintDebug` passes with 0 errors before submitting.
