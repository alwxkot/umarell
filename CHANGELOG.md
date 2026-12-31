# Changelog

All notable changes to **Umarell** are documented in this file.

## [0.9.3] — 2026-12-31
### Changed — Nothing OS 3.0 Concept 1 Pixel-Accurate Overhaul
- **Borderless matte-graphite hierarchy (dark mode):** removed gray outlines across Nothing dark cards, buttons, settings groups, and recent rows; lifted surface tones to authentic Concept 1 matte graphite (`#1A1A1C` cards, `#1E1E20` circular buttons, `#2B2B2D` topic pill) on `#000000` OLED black.
- **Proportional tall Hero Cassette Card (`H / W ≈ 1.09` on every screen size/DPI):** Hero card now scales proportionally to screen width & height (no more fixed `760dp` threshold), eliminating excess bottom black space and matching Concept 1's vertical rhythm on every Android display.
- **Authentic cassette window & sprocket holes (`CassetteReelsView`):** elevated light-graphite capsule (`#292A2D`, lighter than the card) with large concentric sprocket reels (`~80%` of capsule height), solid thick outer ring, 6 inward-pointing cassette teeth aligned to 12/2/4/6/8/10 o'clock, dark inner hole, and symmetric 9-tick center tape gauge.
- **In-place Cassette ↔ Live Wave morph on Nothing Recording:** tapping Record smoothly morphs the Hero Cassette Card height in place into the focused live dot-matrix waveform card (Concept 1 right phone: glowing `● REC MM:SS`, `MARK MM:SS` badge, large live transcript, borderless `PHOTO` pill, and `66dp` white-ring Stop button); stopping morphs cleanly back into the cassette card.
- **Denser 6-row `umarell` Ndot logo, glowing `00:00:00` clock, sculpted waveform & full-width dock:** denser dots with soft OLED glow, single-dot waveform valleys with readable top/bottom ruler ticks, full stadium-pill recent cards (`56dp`, `R=28dp`) with bright dotted chevrons, and edge-aligned `58dp` circular dock buttons with circular ripple masks.

## [0.9.2] — 2026-12-31
### Added
- **In-place Home ↔ Recording transformation (Material 3 Expressive & Nothing):** starting or stopping a recording now transforms the Home screen cleanly in place with zero sideways slide navigation. The logo, Hero Card, and bottom dock stay locked in identical screen coordinates while the top-right gear morphs into the live recording badge, Recent recordings morph into live transcript + `Photo` + `Mark`, and dock icons morph (`Import → Pause`, `Record → Stop`, `Archive → Mark`). In **Nothing** mode, the tall Hero Cassette Card stays visible throughout recording with live ticking Ndot clock, gently spinning cassette reels, and scrolling dot-matrix waveform; pausing updates in place without resetting reel rotation.
- **Pure digital zoom in the built-in mini-camera:** smooth pinch-to-zoom and a tap-to-cycle zoom pill (`1× → 2× → 3×`, up to `6×`) using sensor `SCALER_CROP_REGION` (pure digital crop on the active lens without switching physical camera modules), applied identically to both preview and captured JPEG photos, plus an outer shutter ring for instant recognition.

### Fixed & Improved
- **Flicker-free 1:1 live waveform scrolling:** fixed non-integer resampling jitter in `Signal` (`WAVE_LIVE`) so both Nothing dot-matrix columns and Material 3 capsule bars sample a contiguous 1:1 integer slice centered on the recording head (`33ms` poll cadence) — peaks now glide smoothly leftward with zero blinking.
- **Concept 1 `umarell` dot-matrix logo & elongated Nothing Hero Card:** redesigned the Nothing `umarell` wordmark on a compact 7-row Ndot grid with crisp, separated circular dots and red base dots on `ll` (synced with the 7-tap shatter easter egg), and elongated the Nothing Hero Cassette Card with generous breathing space above and below `00:00:00`.
- **Single-line Russian Settings layout:** shortened the Nothing right-side system language label (`Системный` / `System`) and enforced clean single-line alignment so `"Язык приложения"` never wraps onto two lines.
- **Cohesive Undo snackbar (`Recording deleted`):** restyled the 5-second Undo pill natively for **Material 3 Expressive** (elevated Monet-tinted pill, solid accent Undo pill, full-width countdown track) and **Nothing** (OLED bordered pill, bold red monospace `UNDO`), while smoothly hiding the bottom dock underneath while the snackbar is active.

## [0.9.1] — 2026-12-31
### Added
- **Switchable Adaptive App Icon (Material 3 Expressive & Nothing):** choose between the Google Material 3 Expressive icon (chunky blue/coral capsule waveform with Android 13+ `<monochrome>` Themed Icon support) and the Nothing dot-matrix icon via **Settings → App icon** (also auto-synced when switching **Interface style**), with dynamic App Shortcuts wired to the active launcher alias.
- **Google Material 3 Expressive polish (Android 16):**
  - Animated sinusoidal **`WavyProgressView`** (`LinearWavyProgressIndicator`) on background transcription banners, language pack downloads, and processing dialogs.
  - **Chunky 27-bar capsule waveform** with dynamic peak contrast and a bold coral-red center playhead pill.
  - **Android 16 segmented grouped cards** (`22dp` outer / `6dp` inner corners with `3dp` gaps) across Recent recordings, Detail actions, and modular Settings groups (*Appearance*, *Recording & speech*, *Controls*).
  - **Unified floating pill dock** on Home and Recording, tabular `tnum` timestamps, and Google Pixel Recorder 4.2 transport bar (vertical `-10` / `+10` pills, wide oblong morphing `Play` button, rounded-square speed badge).
  - **Letter-shatter easter egg in Material You:** 7 taps on `Umarell` now scatter the actual bouncing/rotating letters `U m a r e l l` in Monet colors before smoothly reassembling into the wordmark.
- **Nothing Concept 1 & 2 exact 1:1 refinement:** recessed dark capsule cassette window with refined sprocket reels, clean open `0` in `5×7` LED `DotClockView`, denser `umarell` dot-matrix wordmark with vertical `ll` and red base dots, uniform-height dock with filled mic icon, focused live recording card (`● REC` + `MARK MM:SS` + inline `PHOTO` pill), dead-center Player `Play` button with first-viewport visible transcript, and modular Settings cards with crisp white OFF toggle thumbs.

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
