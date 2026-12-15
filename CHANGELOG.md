# Changelog

All notable changes to **Sonder Mobile** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.2] - 2026-12-15

### Added
- **Advanced USB DAC Controls**: Added a Material 3 DAC Controls screen with hardware PEQ, filters, gain, volume, balance, and per-device snapshot persistence for supported USB DACs (CB/TTGK, KT02H20/KT0231H, CX31993, GM55).
- **USB DAC Vendor Transport & Profiles**: Added HID/EP0 vendor transport, device profile registry, and capability detection for vendor DSP control.

### Fixed
- USB permission handling on Android 12+ when the system withholds `EXTRA_PERMISSION_GRANTED`, now surfacing permission errors in the DAC screen.
- Prefer live volume/balance/LED values over the stored snapshot on readable DACs.
- Honor bypassed KT bands on reads/writes with clamped non-zero Q, validate CB reply headers and Q2.30 ranges, and flatten bypassed CB/GM55 gain metadata.
- Close USB/HID transports on every failure path including cancellation, and clear the snapshot on EQ reset with flash save blocked while dirty.
- DAC UI fixes: inverted L/R balance label, empty DAC options card, unsupported filter import, log frequency slider, single busy spinner, and localized unsupported-feature labels.

## [0.1.1] - 2026-12-02

### Added
- **Hi-Res Audio Badges (`HiResAudioBadge`)**: Added bundled JAS `Hi·Res AUDIO` badge (`ic_hires_audio.jpg`) with hybrid placement across album cards, `ArtistDetailScreen`, `AlbumDetailScreen`, and `NowPlayingSheet` (cover overlay or inline chip in vinyl/lyrics mode).
- **Hi-Res Detection & Server Override**: Added `isHiResAudio(...)`, `TrackDto.isHiRes` server override, `AlbumDto.isHiResAlbum`, DSD format detection, and `LocalAlbumDao` SQL Hi-Res aggregation without schema migration.
- **Smooth Running Lyrics**: Added enhanced LRC word-timing parser, `LyricsTiming` interpolation engine, and 60/120fps draw-phase running sweep with spring centering and interlude dots in `LyricStage`.

### Changed
- **Motion Transitions**: Removed `SharedTransitionLayout` shared-element morph transitions across `MainActivity`, `SonderMotion`, `MiniPlayerBar`, `NowPlayingSheet`, `VinylTurntable`, `HomeScreen`, and `LibraryScreens` while preserving standard `AnimatedVisibility`/`AnimatedContent` transitions and smooth running lyrics.

## [0.1.0] - 2026-12-01

### Added
- **Standalone Local Lossless Library**: SAF folder picker and MediaStore scanner indexed in Room (`LocalLibraryDatabase`), with native metadata probing (`probe_audio_fd` / `probe_audio_path`).
- **Rust UniFFI Audio Core (`sonder-mobile-core`)**: Integrated `sonder-decode` and `sonder-dsp` for FLAC, ALAC, WAV, AIFF, and DSD (DSF/DFF → PCM 176.4 kHz) decoding, with prebuilt `.so` libraries for `arm64-v8a`, `armeabi-v7a`, and `x86_64`.
- **USB Host Direct Bit-Perfect Output**: Isochronous UAC1/UAC2 USB audio sink (`UsbDirectAudioSink`), live USB DAC discovery, in-app Audio Output Switcher, and Android 14+ `setPreferredMixerAttributes` bit-perfect mixer negotiation.
- **Audiophile DSP Chain**: 64-bit float Parametric EQ (PEQ) with EqualizerAPO `.txt` import/export, AutoEQ headphone profile search & apply, Headphone Crossfeed presets (Default, Chu Moy, Jan Meier, Subtle), ReplayGain leveling (Track/Album + preamp), and a Now Playing Signal Path sheet.
- **Daily-Driver Player Features**: Favorites, local Playlists (create, rename, save queue as playlist), Queue reordering & shuffle, Sleep Timer (duration or end-of-track), Listening History & Stats, Turntable vs. Album Cover mode, Fog Backdrop toggle, and EN/VI localization.
- **Sonder Desktop Companion Mode**: Optional pinned-TLS (`SPKI SHA-256`) LAN HTTPS streaming and pairing via QR code or mDNS (`_sonder._tcp.`), routing Desktop HTTPS streams through `RustPlaybackBackend` for USB Direct and mobile DSP.
- **Material Design 3 Expressive UI**: Atmospheric Cosmic Glass (`#000000`), `HorizontalFloatingToolbar` navigation, Material 3 Carousel home shelves, `WavyProgressBar`, `FogBackdrop` AGSL shader with fallback, and `VinylTurntable` with draggable tonearm seeking.
- **In-App Updater & Branding**: GitHub Releases update checker/downloader (`Hong-Duc-Dev-Labs/sonder-mobile`) and Lume-styled adaptive launcher icon (`v0.1.0`).
