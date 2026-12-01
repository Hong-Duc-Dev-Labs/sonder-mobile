<div align="center">

<img src="docs/assets/sonder-logo.svg" alt="Sonder Mobile" width="128" />

<h1>Sonder Mobile</h1>

**A local lossless music player for Android with USB Direct bit-perfect output, an audiophile DSP chain, and optional Sonder Desktop companion mode.**

[![Latest Release](https://img.shields.io/github/v/release/Hong-Duc-Dev-Labs/sonder-mobile?style=for-the-badge&color=389BFF)](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases)
[![Downloads](https://img.shields.io/github/downloads/Hong-Duc-Dev-Labs/sonder-mobile/total?style=for-the-badge&color=1B49C8)](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases)
![Platform](https://img.shields.io/badge/Platform-Android%2010%2B%20(API%2029%2B)-0B1A3A?style=for-the-badge)
![Audio](https://img.shields.io/badge/Audio-USB%20Direct%20Bit--Perfect%20%C2%B7%20DSP-111111?style=for-the-badge)

[Tiếng Việt](README.md) | [English](README.en.md)

</div>

---

Sonder Mobile pairs a Kotlin + Jetpack Compose (Material Design 3 Expressive) UI with a Rust audio core (`sonder-mobile-core` over UniFFI, sharing `sonder-decode` and `sonder-dsp` with Sonder Desktop). Its Atmospheric Cosmic Glass interface sits on pure black (`#000000`) with a GPU volumetric fog backdrop (`FogBackdrop`), a spinning record and tonearm (`VinylTurntable`), and a stage-by-stage Signal Path sheet.

## ✨ Key Features

**🎧 Lossless & USB Direct Bit-Perfect**
- Standalone local music library (SAF folder picker & MediaStore scanner indexed in Room) with a Rust decoder supporting FLAC, ALAC, WAV, AIFF, and DSD (DSF/DFF → PCM 176.4 kHz).
- **USB Direct Mode (Bit-Perfect)** via USB Host UAC1/UAC2 isochronous output (`UsbDirectAudioSink`) bypassing the Android OS mixer, plus live USB DAC discovery, an in-app Output Switcher, and Android 14+ bit-perfect mixer negotiation.

**🎛️ Pro DSP Chain**
- 64-bit float processing via `sonder-dsp`: **Parametric EQ (PEQ)** with EqualizerAPO `.txt` import/export, **AutoEQ** headphone profile search and one-tap apply, **Crossfeed** (Default, Chu Moy, Jan Meier, Subtle), and **ReplayGain** (Track/Album + Preamp).
- The **Signal Path** sheet reports every active stage; when DSP is off, audio passes through untouched for bit-perfect playback.

**📱 Sonder Desktop Companion over LAN**
- Boots standalone by default, with optional pairing to [Sonder Desktop](https://github.com/Hong-Duc-Dev-Labs/sonder) for lossless LAN HTTPS streaming with pinned-TLS (`SPKI SHA-256`, credentials encrypted in Android Keystore AES-256-GCM).
- Browse and search your desktop library, view synced lyrics, and route Desktop HTTPS streams through `RustPlaybackBackend` for USB Direct output and mobile DSP.

**✨ Material 3 Expressive & Daily-Driver UX**
- `HorizontalFloatingToolbar` navigation, Material 3 Carousel home shelves, toggleable `FogBackdrop`, Vinyl Turntable vs. Album Cover view, and a synchronized LRC lyrics stage.
- Favorites, local Playlists, Queue management, Sleep Timer, Listening History & Stats, and full English / Vietnamese localization.

## 🔗 Pairing with Sonder Desktop

1. On [Sonder Desktop](https://github.com/Hong-Duc-Dev-Labs/sonder/releases/latest), open `Settings → Mobile Streaming` and enable library streaming (default port `48210`).
2. Click **Pair Android device** to display the single-use QR code (5-minute expiry, carries the TLS SHA-256 fingerprint).
3. On Sonder Mobile, open `Settings → Sonder Desktop Connection → Pair / Connect`, then scan the QR code or select the server discovered via mDNS (`_sonder._tcp.`).

## 📥 Download & Install

| App | Platform | Link |
|---|---|---|
| 📱 **Sonder Mobile** | Android 10+ (API 29+) · `.apk` | [Sonder Mobile Releases](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases) |
| 🖥️ **Sonder Desktop** | Windows · macOS · Linux | [Sonder Desktop Releases](https://github.com/Hong-Duc-Dev-Labs/sonder/releases/latest) |

The app includes a built-in GitHub Releases update checker under `Settings → App Version & Updates`.

## 🛠️ Build & Verify

Requires JDK 17 and Android SDK (`compileSdk 35`, `minSdk 29`). Prebuilt native libraries (`libsonder_mobile_core.so`) are checked into `app/src/main/jniLibs/`; if rebuilding the Rust core (`rust/sonder-mobile-core`), you also need the Rust toolchain, `cargo-ndk`, and a sibling `Sonder` checkout at `D:/Dev/Sonder` (for `sonder-decode` and `sonder-dsp`).

```sh
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug   # unit tests, lint, and debug APK
cargo test --manifest-path rust/sonder-mobile-core/Cargo.toml            # Rust core tests
```

Automated test results and real-device verification checklists are in [`docs/verification.md`](docs/verification.md); release notes are in [`CHANGELOG.md`](CHANGELOG.md), and the design system is in [`DESIGN.md`](DESIGN.md).
