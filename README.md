<div align="center">

# umarell

**Free, open-source smart offline voice recorder for Android powered by [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) & [Silero VAD](https://github.com/snakers4/silero-vad).**

[![Latest Release](https://img.shields.io/github/v/release/alwxkot/umarell?color=FF3927&style=flat-square)](https://github.com/alwxkot/umarell/releases/latest)
[![License](https://img.shields.io/badge/license-Apache%202.0-202022?style=flat-square)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B-202022?style=flat-square)](https://github.com/alwxkot/umarell/releases/latest)
[![Offline ASR](https://img.shields.io/badge/ASR-100%25%20Offline%20%C2%B7%2075%20languages-202022?style=flat-square)](#language-packs)

**English** · [Русский](README.ru.md) · [User Guide](GUIDE.md) · [Download APK](https://github.com/alwxkot/umarell/releases/latest) · [Changelog](CHANGELOG.md)

</div>

---

**Umarell** records lectures, meetings, voice notes, and calls completely on-device and turns speech into searchable, time-synced transcripts — no accounts, no subscriptions, no cloud uploads. Audio and transcripts are stored in an open `Download/Umarell/<Topic>/` folder you can browse with any file manager.

> **100% Offline Privacy:** Recording, speech-to-text, editing, and ZIP export run purely on your phone's CPU. Network access (`INTERNET`) is used **only** when you explicitly choose to download additional TinyASR language packs from HuggingFace.

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/home.jpg" width="24%" alt="Home — Material You" />
  <img src="docs/screenshots/home_nothing.jpg" width="24%" alt="Home — Nothing style" />
  <img src="docs/screenshots/recording.jpg" width="24%" alt="Live recording — Nothing style" />
  <img src="docs/screenshots/player.jpg" width="24%" alt="Synced player — Material You" />
</p>

<p align="center">
  <img src="docs/screenshots/player_nothing.jpg" width="24%" alt="Synced player — Nothing style" />
  <img src="docs/screenshots/settings.jpg" width="24%" alt="Settings — Style switcher & M3 toggles" />
  <img src="docs/screenshots/languages.jpg" width="24%" alt="Downloadable language packs" />
  <img src="docs/screenshots/transcript.jpg" width="24%" alt="Inline timestamped photos and phrase copy" />
</p>

---

## Key Features

- **Free & On-Device TinyASR Speech-to-Text** — live text preview during recording plus full high-accuracy transcription after stopping, using TinyASR + Silero VAD directly on the phone.
- **75 Languages via Downloadable Packs** — Russian (`ru`), English (`en`), and Ukrainian (`uk`) work out of the box; 37 official `TelegramMessenger/TinyASR` packs (~30–38 MB each) can be downloaded in 1 tap or imported manually (`.tzf` / `.tzf.gz`).
- **Decoupled Background Queue** — start a new recording immediately while a previous recording or imported file is still transcribing; background processing pauses cooperatively and resumes once the mic stops.
- **Built-In Mini-Camera with Timestamped Photos & Digital Zoom** — snap whiteboard diagrams or slides mid-recording without leaving the recorder (pinch-to-zoom & `1×/2×/3×` digital crop up to `6×`, torch, flash `Off / Auto / On`, front/back flip, drag-down to dismiss). Photos attach to the exact recording second, render **inline inside the transcript**, and export chronologically in TXT and ZIP archives.
- **Fast One-Handed Gestures & Undo:**
  - **Swipe left** on any recording → red **Delete** button + **5-second Undo bar** (also works for photo deletion).
  - **Swipe right** → quick **Move to topic**.
  - **Hardware volume keys** while recording: shutter trigger when mini-camera is open; `Vol +` places a mark and `Vol −` pauses/resumes.
  - **YouTube-style ±5 s double-tap** on the player (with rapid-tap accumulation), waveform scrubbing, `±10 s`, and `1×–2×` playback speed.
  - **Long-press any transcript phrase** to copy it instantly (+ quick `+ Time` action).
  - **App Shortcuts** on launcher icon (*Start recording*, *Latest recording*, *Archive*).
  - **Silent Haptics** — subtle tactile feedback across the UI that **automatically mutes during active recording** so vibration never leaks into the audio track.
- **Topics, Archive Search & Selective Storage Cleanup** — organize recordings into custom topics, search across titles and full transcript text, or multi-select recordings in Archive to delete **audio only** (keep transcripts), delete **transcripts only**, move topics, or export multiple recordings into a single **Full archive (ZIP)**.
- **Open Folder & Compact `M4A`** — saves to `Download/Umarell/<Topic>/` without duplicating storage (`M4A` by default ~15–30 MB per 1.5 h, or lossless `WAV` in Settings).
- **Import Audio/Video & System Share** — share any `WAV / M4A / MP3 / OGG` audio or `MP4 / MKV / WEBM` video directly from your file manager or messenger via **Share → Umarell**.
- **Call Recordings Auto-Import** — optionally connect your phone's call recording folder to transcribe calls into **Calls** grouped by contact name.
- **Two Built-In Canonical UI Styles & Switchable App Icons (`Material 3 Expressive` & `Nothing`)** — switch globally in **Settings → Appearance** between **Material 3 Expressive** (Android 12+ wallpaper Dynamic Color, chunky capsule waveform, animated wavy progress bars, segmented Android 16 cards — default) and **Nothing** (pure OLED dark/light, 5×7 LED clock, recessed cassette reels, dot-matrix waveform, 5-dot chevrons), complete with matching switchable adaptive launcher icons (including Android 13+ Themed Icon support), Dark/Light themes, and System / Русский / English UI.

---

## Gestures & Shortcuts Reference

| Screen | Gesture / Key | Action |
|---|---|---|
| Home / Archive | Swipe left → **Delete** | Instant delete with 5 s **Undo** bar |
| Home / Archive | Swipe right → **Topic** | Quick-move recording into a topic folder |
| Archive | Long-press row | Multi-select (multi-ZIP, audio-only delete, move) |
| Recording | `Volume +` / `Volume −` | Add mark / Pause & resume (haptics muted!) |
| Mini-camera | Pinch / `Volume ±` / Swipe down | Digital zoom (`1×–6×`) / Capture photo / Dismiss camera |
| Player | Double-tap left / right | Seek `−5 s` / `+5 s` (chains on rapid taps) |
| Transcript | Tap / Long-press phrase | Seek to moment / Copy phrase (+ `+ Time`) |
| Launcher icon | Long-press **Umarell** | Shortcuts: Start recording · Latest · Archive |

---

## Installation

1. Download the latest signed APK from [**Releases**](https://github.com/alwxkot/umarell/releases/latest) (`Umarell-0.9.2.apk`, Android 8.0+, `arm64-v8a` / `armeabi-v7a`).
2. Install the APK on your Android device (updates install seamlessly on top of older versions while preserving recordings, topics, and settings).
3. Grant **Microphone** and **Notifications** permissions on first recording (**Camera** is requested only if you open the mini-camera).
4. See the full [User Guide (GUIDE.md)](GUIDE.md) for all features, styles, and tips.

### Important: Background Battery Settings

Many Android phones aggressively pause background apps when the screen turns off. To ensure long recordings and background transcription never stop, enable unrestricted background usage once (**Settings → Background battery** inside Umarell opens the app settings page directly):

- **App info → Battery:** select **Unrestricted** (or **Allow high background power consumption** / **No restrictions**, depending on your Android skin).
- If your device has an **Autostart / Background activity** switch, enable it for **Umarell**.

---

## Language Packs

Built-in `en-ru-uk.tzf` provides **Russian**, **English**, and **Ukrainian** immediately. To add German, French, Spanish, Italian, Chinese, Japanese, Korean, Polish, Turkish, Arabic, or any of the other **75 TinyASR languages**:

1. Open **Settings → Language packs** (or tap `+ More languages…` in the language picker on Home).
2. Search and tap any pack to download (~30–38 MB), or tap the top-right import icon to load a local `.tzf` / `.tzf.gz` file.

---

## Building from Source

### Prerequisites
- JDK 17
- Android SDK (`compileSdk 34`, `minSdk 26`, Build-Tools `34.0.0`, NDK `27.0.12077973`, CMake `3.22.1`)
- Rust toolchain with targets `aarch64-linux-android` and `armv7-linux-androideabi` (and `x86_64-linux-android` for emulator builds)

### Steps
1. Clone the repository:
   ```bash
   git clone https://github.com/alwxkot/umarell.git
   cd umarell
   ```
2. Download the built-in TinyASR model (`en-ru-uk.tzf`):
   - **Windows (PowerShell):**
     ```powershell
     .\Fetch-Model.ps1
     ```
   - **Linux / macOS:**
     ```bash
     mkdir -p app/src/main/assets/models
     curl -L https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz | gunzip > app/src/main/assets/models/en-ru-uk.tzf
     ```
3. Build native `libtinyasr.a` from `third_party/tinyasr` and compile the APK:
   - **Windows (portable toolchain script):**
     ```powershell
     powershell -ExecutionPolicy Bypass -File .\Build-Umarell.ps1 -RebuildNative
     ```
   - **Gradle (after placing `libtinyasr.a` in `app/src/main/cpp/prebuilt/<abi>/`):**
     ```bash
     ./gradlew assembleDebug
     ```

---

## Credits & License

- **Umarell** is licensed under the [**Apache License 2.0**](LICENSE).
- [**TinyASR**](https://github.com/dkaraush/tinyasr) & [**TelegramMessenger/TinyASR models**](https://huggingface.co/TelegramMessenger/TinyASR) — Apache License 2.0 (training data attribution: YODAS v3 / ESPnet, CC BY 3.0).
- [**Silero VAD**](https://github.com/snakers4/silero-vad) — MIT License ([SILERO-LICENSE.txt](SILERO-LICENSE.txt)).
- **AndroidX Core** — Apache License 2.0.

See [NOTICE](NOTICE) for full third-party attribution.
