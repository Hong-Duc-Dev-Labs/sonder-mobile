# Changelog

All notable changes to **Sonder Mobile** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - Unreleased

### Added
- **Standalone Local Lossless Library**: SAF folder picker and MediaStore scanner indexed in Room (`LocalLibraryDatabase`), with native metadata probing (`probe_audio_fd` / `probe_audio_path`).
- **Rust UniFFI Audio Core (`sonder-mobile-core`)**: Integrated `sonder-decode` and `sonder-dsp` for FLAC, ALAC, WAV, AIFF, and DSD (DSF/DFF → PCM 176.4 kHz) decoding, with prebuilt `.so` libraries for `arm64-v8a`, `armeabi-v7a`, and `x86_64`.
- **USB Host Direct Bit-Perfect Output**: Isochronous UAC1/UAC2 USB audio sink (`UsbDirectAudioSink`), live USB DAC discovery, in-app Audio Output Switcher, and Android 14+ `setPreferredMixerAttributes` bit-perfect mixer negotiation.
- **Audiophile DSP Chain**: 64-bit float Parametric EQ (PEQ) with EqualizerAPO `.txt` import/export, AutoEQ headphone profile search & apply, Headphone Crossfeed presets (Default, Chu Moy, Jan Meier, Subtle), ReplayGain leveling (Track/Album + preamp), and a Now Playing Signal Path sheet.
- **Daily-Driver Player Features**: Favorites, local Playlists (create, rename, save queue as playlist), Queue reordering & shuffle, Sleep Timer (duration or end-of-track), Listening History & Stats, Turntable vs. Album Cover mode, Fog Backdrop toggle, and EN/VI localization.
- **Sonder Desktop Companion Mode**: Optional pinned-TLS (`SPKI SHA-256`) LAN HTTPS streaming and pairing via QR code or mDNS (`_sonder._tcp.`), routing Desktop HTTPS streams through `RustPlaybackBackend` for USB Direct and mobile DSP.
- **Material Design 3 Expressive UI**: Atmospheric Cosmic Glass (`#000000`), `HorizontalFloatingToolbar` navigation, Material 3 Carousel home shelves, `WavyProgressBar`, `FogBackdrop` AGSL shader with fallback, and `VinylTurntable` with draggable tonearm seeking.
- **In-App Updater & Branding**: GitHub Releases update checker/downloader (`Hong-Duc-Dev-Labs/sonder-mobile`) and Lume-styled adaptive launcher icon (`v0.1.0`).
