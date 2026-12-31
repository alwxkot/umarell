# Umarell — User Guide

[Русская инструкция](GUIDE.ru.md) · [README](README.md) · [Download APK](https://github.com/alwxkot/umarell/releases/latest)

**Umarell** is a free, open-source offline smart voice recorder for Android (8.0+) powered by **TinyASR** and **Silero VAD**. Recording, speech-to-text, editing, and exporting all run locally on your device — no accounts, subscriptions, or cloud uploads.

---

## 1. Installation & First-Time Setup

1. Download the latest signed APK from [Releases](https://github.com/alwxkot/umarell/releases/latest) and install it. Newer versions install cleanly on top of older ones while preserving your recordings, topics, and settings.
2. Grant **Microphone** and **Notifications** permissions on your first recording (**Camera** is requested only if you open the mini-camera).
3. **Important — Background battery setup:** many Android devices restrict background apps once the screen turns off. To prevent interruptions during long recordings or transcription:
   - Open **Settings → Background battery → Umarell app settings**.
   - Under **Battery**, select **Unrestricted** (may be labeled *Allow high background power consumption* or *No restrictions* depending on your Android skin).
   - If your device has an **Autostart** or **Background activity** toggle, enable it for **Umarell**.

---

## 2. Interface Styles & Appearance

Open **Settings → Appearance & recording** to switch visuals immediately without restarting:

- **Interface style:**
  - **Material You** *(default)* — Google **Material 3 Expressive** (Android 16) with Android 12+ wallpaper Dynamic Color, chunky capsule waveform bars, animated **wavy progress indicators**, segmented Android 16 cards, floating pill dock, and expressive transport controls.
  - **Nothing** — high-contrast borderless OLED matte-graphite layout with the compact Ndot `umarell` logo, elongated cassette hero card (`5×7` glowing LED clock, elevated capsule with 6-tooth sprocket reels), smooth in-place morph into the focused live dot-matrix waveform card while recording, stadium-pill recent cards, and 5-dot chevrons.
- **App icon:** switchable adaptive home-screen icon (**Material 3 Expressive** with Android 13+ Themed Icon support, or **Nothing** dot-matrix) — auto-syncs with your chosen style or can be picked independently.
- **Dark theme:** toggle between dark and light palettes in either style.
- **App language:** *System / Русский / English* — updates all screens and launcher shortcuts.
- **Haptic feedback:** subtle tactile feedback on UI actions (toggleable in Settings; always automatically muted while recording so vibration never leaks into the microphone).

*Easter egg:* tap the header logo 7 times on the Home screen — `Umarell` bursts into bouncing letters in **Material You**, or into dot-matrix particles in **Nothing**.

---

## 3. Recording & Built-In Mini-Camera

- **Topic & speech language:** pick them right above the timer. On a fresh launch, Umarell resets to **No topic** so quick recordings never land in the wrong folder by accident — you can move them anytime afterward.
- **Controls & notification shade:** pause, place a timestamp mark, or stop from the recording screen or directly from the MediaStyle notification card on the lock screen.
- **Background transcription queue:** start a new recording immediately while a previous recording or imported file is still transcribing; background work pauses cooperatively and resumes once the mic stops.
- **Built-in mini-camera (`Photo` button):**
  - Slides up over the bottom half of the recording screen while keeping the timer visible.
  - **Digital zoom:** pinch on the preview for smooth digital zoom (up to `6×`) or tap the bottom-center zoom pill (`1× / 2× / 3×`) — pure sensor crop on the active lens without switching camera modules.
  - Every photo attaches to the exact recording second and appears inline inside the transcript later.
  - Tap `⋮` for the compact floating menu: **Torch**, **Flash** (`Off / Auto / On`), and **Flip camera** (back / front).
  - Preview and delete shots immediately via the camera pill or thumbnail strip (`✕` with 5-second Undo).
  - Drag the camera panel downward or press Back to dismiss it.

---

## 4. Gestures & Hardware Keys

| Screen | Gesture / Key | Action |
|---|---|---|
| Home / Archive | Swipe left → **Delete** | Instant delete with 5 s **Undo** bar |
| Home / Archive | Swipe right → **Topic** | Quick-move recording to a topic folder |
| Archive | Long-press row | Multi-select mode |
| Recording | `Volume +` / `Volume −` | Add mark / Pause & resume |
| Mini-camera | `Volume +` or `−` | Capture timestamped photo |
| Mini-camera | Pinch / Tap `1×` pill | Smooth digital zoom (up to `6×`) without switching lenses |
| Mini-camera | Swipe down | Smoothly dismiss camera |
| Player | Double-tap left / right | Seek `−5 s` / `+5 s` (chains on rapid taps) |
| Player | Drag across waveform | Precision scrubbing |
| Transcript | Tap phrase | Seek to moment (or edit when Edit mode is on) |
| Transcript | Long-press phrase | Copy phrase to clipboard (+ `+ Time` button) |
| Launcher icon | Long-press **Umarell** | Shortcuts: *Start recording*, *Latest recording*, *Archive* |

Hardware volume keys can be toggled in **Settings → Volume buttons**.

---

## 5. Player, Transcripts, Editing & Export

- **Synced player:** scrub directly on the waveform, jump `±10 s`, double-tap `±5 s`, or switch playback speed (`1× / 1.25× / 1.5× / 2×`).
- **Inline photos & marks:** photos appear both in the top strip and **inline inside the transcript** at their capture timestamp. Tap a photo to view it, or tap its timestamp to jump to that moment in the audio.
- **Search & editing:**
  - Tap the search icon to find phrases inside a recording and jump straight to them.
  - Tap the pencil icon to enter Edit mode, then tap any segment to edit or delete it. Changes sync immediately to the public `.txt` file.
- **Export (Share icon on a recording):**
  - **Full archive (ZIP)** — transcript, timestamps (with interleaved photo references), recording info, all attached photos/files, and optional audio.
  - **Copy text / Copy with timestamps** — straight to clipboard.
  - **TXT** (plain or timestamped) and **Audio file** — share or save to device.
- **Materials:** attach PDFs, slides, documents, or extra photos to any recording.

---

## 6. Archive, Topics & Storage Cleanup

- **Search** at the top of Archive searches titles, topics, and full transcript text across all recordings.
- **Topics:** create via `+`; rename or delete by long-pressing a topic chip or topic row (deleting a topic keeps all recordings intact).
- **Bulk actions** (long-press any recording in Archive):
  - **Full archive (ZIP)** — package multiple recordings, transcripts, photos, and materials into one organized ZIP with a table of contents.
  - **Delete audio only (keep text)** — reclaim storage while keeping transcripts and attachments.
  - **Delete transcripts only (keep audio)** — useful if you plan to re-transcribe later.
  - **Move to another topic** or **Delete selected completely**.

---

## 7. Language Packs (75 Languages)

The built-in `en-ru-uk.tzf` model supports **Russian**, **English**, and **Ukrainian** immediately.

To add German, French, Spanish, Italian, Chinese, Japanese, Korean, Polish, Turkish, Arabic, and more:
1. Open **Settings → Language packs** (or tap `+ More languages…` from the Home language picker).
2. Search and tap any pack to download (~30–38 MB from HuggingFace).
3. Or import a local `.tzf` / `.tzf.gz` file using the top-right import button.

Once downloaded, transcription runs 100% offline.

---

## 8. File Import, Open Folder & Call Auto-Import

- **Import audio/video:** tap **Import** on Home or Archive, or use Android's **Share → Umarell** from any file manager or messenger. Supports audio (`WAV`, `M4A`, `MP3`, `OGG`, etc.) and video (`MP4`, `MKV`, `WEBM` — audio track extracted automatically).
- **Where files live:**
  - Android 10+: `Download/Umarell/<Topic>/` (single copy of `.m4a`/`.wav` and `.txt`, no storage duplication).
  - Choose **M4A** *(default, ~15–30 MB per 1.5 h)* or lossless **WAV** in **Settings → Audio format**.
- **Call auto-import (optional):**
  - Open **Settings → Call auto-import** and select the folder where your phone's call recorder saves files.
  - Pick an import mode (*New calls only*, *Latest 10 and new*, or *All and new*).
  - Transcribed calls are organized under **Calls** with automatic subtopics by contact name and **Unknown**.
