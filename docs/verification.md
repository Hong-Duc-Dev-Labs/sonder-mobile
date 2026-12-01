# Verification

What Sonder Mobile proves automatically, what must be verified on real Android hardware, and how each `v0.1.0` acceptance criterion is covered. Update the "Real-device evidence" column when a hardware run happens; an unrecorded cell means **not yet run**, never "passed".

## Run the automated suite

```sh
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
cargo test --manifest-path rust/sonder-mobile-core/Cargo.toml
```

### Latest recorded automated run (`2026-12-02`, base commit `5cdfd60`)

- **Android Unit Tests (`:app:testDebugUnitTest`)**: **24 suites, 95 tests passed, 0 failed, 0 skipped**.
- **Android Lint (`:app:lintDebug`)**: **Passed** (`BUILD SUCCESSFUL`).
- **Debug APK Build (`:app:assembleDebug`)**: **Passed** (`BUILD SUCCESSFUL`).
- **Rust Core Tests (`sonder-mobile-core`)**: **6 passed, 0 failed, 0 ignored** (USB packet sizer, stalled sink error handling, DSP chain bypass/shaping, ReplayGain selection, EqualizerAPO parse/export).
- **Release APK Build (`:app:assembleRelease`)**: **Not run** in this pass (verify signing config and release APK before tagging `v0.1.0`).

## Acceptance criteria

| # | Criterion | Automated evidence | Real-device evidence (`SM-S721B` / USB DAC) |
|---|---|---|---|
| 1 | Standalone local lossless library (SAF folders + MediaStore + Room index) with metadata/cover art and search | `LocalLibraryGroupingAndSearchTest`, `LocalScanDiffTest`, `AudioHeaderParserTest` (`:app:testDebugUnitTest`) | **Not yet run** — pending manual verification on `SM-S721B` before tagging `v0.1.0` |
| 2 | Rust UniFFI lossless decoding (FLAC, ALAC, WAV, AIFF, DSF/DFF → PCM 176.4 kHz) & playback routing | `PlaybackRoutingTest`, `RemoteStreamCacheTest` (`:app:testDebugUnitTest`); `sonder-decode` tests in `Sonder` | **Not yet run** — pending real-device listening & seek/gapless check before tagging `v0.1.0` |
| 3 | USB Host Direct bit-perfect UAC1/UAC2 output (`UsbDirectAudioSink`) & live USB DAC Output Switcher | `UacDescriptorParserTest` (`:app:testDebugUnitTest`); `packet_sizer_*` & `write_pcm_returns_error_when_sink_stalls` (`cargo test`) | **Not yet run** — pending USB DAC plug/unplug, permission prompt, and bit-perfect rate/LED check on `SM-S721B` before tagging `v0.1.0` |
| 4 | Audiophile DSP chain (PEQ, EqualizerAPO import/export, AutoEQ search/apply, Crossfeed, ReplayGain, Signal Path) | `DspAndAutoEqTest`, `SignalPathTest` (`:app:testDebugUnitTest`); `dsp::tests::*` (`cargo test`) | **Not yet run** — pending audible EQ/Crossfeed/bypass check & Signal Path sheet inspection on `SM-S721B` |
| 5 | Daily-driver UX (Favorites, local Playlists, Queue, Sleep Timer, Listening History/Stats, Turntable/Cover, Fog Backdrop, EN/VI) | `QueueAndHistoryTest`, `SleepTimerControllerTest`, `AppPreferencesTest`, `AmbientBackdropTest`, `VinylTurntableTest`, `WavyProgressBarTest`, `HomeCarouselLayoutTest`, `SonderMotionTest`, `SonderThemeTest` (`:app:testDebugUnitTest`) | **Not yet run** — pending full UI walkthrough in EN/VI on `SM-S721B` |
| 6 | Optional Sonder Desktop companion (QR pairing, mDNS `_sonder._tcp.`, pinned-TLS `SPKI SHA-256`, LAN HTTPS streaming via `RustPlaybackBackend`) | `DesktopConnectionStateTest`, `PairingUriParserTest`, `PinnedTlsFactoryTest`, `SonderApiClientTest` (`:app:testDebugUnitTest`) | **Not yet run** — pending live QR pairing & LAN stream check against Sonder Desktop |
| 7 | In-app GitHub Releases update checker (`Hong-Duc-Dev-Labs/sonder-mobile`) | `GitHubUpdateCheckerTest`, `SemVerTest` (`:app:testDebugUnitTest`) | **Not yet run** — pending check against published `v0.1.0` GitHub Release |
