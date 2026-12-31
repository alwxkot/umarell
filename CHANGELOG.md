# Changelog

All notable changes to **Umarell** are documented in this file.

## [0.9.0] — 2026-12-31
### Added
- **Dual canonical UI style engine** switchable globally in **Settings → Interface style** (no restart required):
  - **Material You (default):** real Android 12+ Monet wallpaper Dynamic Color (`android.R.color.system_*`) with clean M3 fallback on Android 8–11, typographic `Umarell` header, M3 Assist & Filter Chips, smooth Google Pixel Recorder vertical capsule-bar waveform, M3 checkmark switches, tonal squircle buttons, and large red Record/Stop FAB.
  - **Nothing:** authentic Nothing OS 3.0 / Nothing X OLED aesthetic (`#000000` / `#F2F2F0`) with red-tail dot-matrix `umarell` logo, 5×7 LED `DotClockView`, rotating dual `CassetteReelsView`, dot-matrix waveform, centered micro-pills, stadium-pill bordered recording cards, 5-dot chevrons, circular header actions, editorial serif recording titles, monochrome capsule toggles, and Nothing X bottom dock.
- **Maintainable plain-text user guides:** replaced the legacy image-heavy PDF/HTML guide with lightweight Markdown guides ([GUIDE.md](GUIDE.md) and [GUIDE.ru.md](GUIDE.ru.md)).

## [0.8.1] — 2026-12-31
### Changed
- **Universal wording:** removed device-specific brand/folder mentions from the app UI, documentation, and issue templates so call import and background battery hints apply cleanly to all Android phones.
- **Signature red tail on `umarell` logo & easter egg:** the final `l` of the dot-matrix `umarell` header logo now ends with two red accent dots, and the 7-tap shatter easter egg scatters and reassembles those exact red dots seamlessly.
- **Dotted chevrons & toggle switches:** all right/dropdown chevrons now render as crisp 5-dot matrices, and boolean settings rows (**Dark theme**, **Haptic feedback**, **Volume buttons**) now use inverted monochrome toggle switches instead of chevrons.

## [0.8.0] — 2026-12-31
### Added
- **Swipe actions on recording cards** (Home & Archive): swipe left to reveal red **Delete** button, swipe right to reveal **Topic** quick-move button. Replaced long-press menu on Home with swipes; kept long-press in Archive for multi-select.
- **Undo snackbar (5 s)** with countdown progress bar for single recording and photo deletions instead of modal confirmation dialogs.
- **Drag-down gesture** on the mini-camera handle/preview to smoothly close the camera while recording.
- **Hardware volume keys** during recording (toggleable in Settings): shutter trigger when mini-camera is open; Volume Up adds a mark and Volume Down toggles pause/resume when recording.
- **Dynamic App Shortcuts** on launcher icon (*Start recording*, *Latest recording*, *Archive*), synced with the selected UI language.
- **YouTube-style ±5 s double-tap seek** on the player card & waveform with rapid-tap accumulation (`+10s`, `+15s`).
- **Long-press on any transcript phrase** to copy it immediately to clipboard with a quick `+ Time` action.
- **Subtle tactile haptics** across UI interactions, strictly muted whenever active recording is running so vibration never leaks into audio (toggleable in Settings).

## [0.7.0] — 2026-12-31
### Added
- **Downloadable TinyASR language packs (75 languages across 37 official packs):** in-app browser with search, 1-tap download with progress bar & cancel, pack deletion, and manual `.tzf` / `.tzf.gz` import. Built-in `en-ru-uk.tzf` exposes Russian, English, and Ukrainian out of the box.
- **Full RU / EN app localization** with System / Русский / English selector in Settings.

## [0.6.1] — 2026-12-30
### Added
- **Inline timestamped photos** rendered directly inside the transcript feed and interleaved chronologically in `Расшифровка.txt`, `Таймкоды.txt`, public `.txt`, and clipboard exports.
- **Live photo management during recording:** mini-camera latest-photo pill (`✕` quick delete & gallery) and recording screen thumbnail strip.
- **Compact floating vertical camera menu** (`⋮` → Torch, Flash Off/Auto/On, Flip camera) and compact anchored language dropdown.
- **Dedicated Settings screen** and 7-tap dot-matrix logo physics easter egg.

## [0.6.0] — 2026-12-30
### Added
- **Decoupled background transcription queue:** start a new recording immediately while previous audio is still transcribing (background processing pauses cooperatively and resumes once mic capture ends).
- **Built-in Camera2 mini-camera** overlay during recording with timestamp-bound photos.
- **Multi-recording ZIP export** (`Full archive`) combining transcripts, timestamps, photos, attached materials, and optional audio.
- **Automatic reset to "No topic"** on fresh entry and smooth screen/sheet transition animations.

## [0.5.0 – 0.5.5] — 2026-12-30
### Added
- Public `Download/Umarell/<Topic>/` folder storage without file duplication; compact `M4A` default format (with lossless `WAV` option).
- Topics & subtopics organization, Archive search across titles and transcripts, bulk selective deletion (audio-only / transcript-only / full).
- Call recordings auto-import with contact-based subtopics and safety confirmation flow.
- System **Share → Umarell** import for audio (`WAV/M4A/MP3/OGG`) and video (`MP4/MKV/WEBM`).
- Interactive waveform scrubbing, transcript search, segment editing, and MediaStyle notification controls with icons.
