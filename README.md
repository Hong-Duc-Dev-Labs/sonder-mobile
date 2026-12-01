<div align="center">

<img src="docs/assets/sonder-logo.svg" alt="Sonder Mobile" width="128" />

<h1>Sonder Mobile</h1>

**Trình phát nhạc lossless trên Android với USB Direct Bit-Perfect, chuỗi DSP chuẩn audiophile và chế độ đồng hành Sonder Desktop.**

[![Latest Release](https://img.shields.io/github/v/release/Hong-Duc-Dev-Labs/sonder-mobile?style=for-the-badge&color=389BFF)](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases)
[![Downloads](https://img.shields.io/github/downloads/Hong-Duc-Dev-Labs/sonder-mobile/total?style=for-the-badge&color=1B49C8)](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases)
![Platform](https://img.shields.io/badge/Platform-Android%2010%2B%20(API%2029%2B)-0B1A3A?style=for-the-badge)
![Audio](https://img.shields.io/badge/Audio-USB%20Direct%20Bit--Perfect%20%C2%B7%20DSP-111111?style=for-the-badge)

[Tiếng Việt](README.md) | [English](README.en.md)

</div>

---

Sonder Mobile kết hợp giao diện Kotlin + Jetpack Compose (Material Design 3 Expressive) với lõi âm thanh Rust (`sonder-mobile-core` qua UniFFI, dùng chung `sonder-decode` và `sonder-dsp` với Sonder Desktop). Giao diện Atmospheric Cosmic Glass trên nền đen tuyệt đối (`#000000`) đi kèm lớp sương mù GPU (`FogBackdrop`), đĩa than & tay cơ (`VinylTurntable`) và màn Signal Path minh bạch từng tầng xử lý.

## ✨ Tính năng nổi bật

**🎧 Lossless & USB Direct Bit-Perfect**
- Thư viện nhạc cục bộ độc lập (quét thư mục SAF hoặc MediaStore, lập chỉ mục bằng Room) với bộ giải mã Rust hỗ trợ FLAC, ALAC, WAV, AIFF và DSD (DSF/DFF → PCM 176.4 kHz).
- Chế độ **USB Direct (Bit-Perfect)** xuất thẳng qua USB Host UAC1/UAC2 isochronous (`UsbDirectAudioSink`) bỏ qua bộ trộn Android, kèm phát hiện USB DAC tự động, bộ chuyển đổi đầu ra trong app và đàm phán bit-perfect trên Android 14+.

**🎛️ Chuỗi DSP chuyên nghiệp**
- Xử lý 64-bit float qua `sonder-dsp`: **Parametric EQ (PEQ)** hỗ trợ nhập/xuất EqualizerAPO `.txt`, tìm kiếm & áp dụng **AutoEQ** cho tai nghe chỉ với một chạm, **Crossfeed** (Default, Chu Moy, Jan Meier, Subtle) và **ReplayGain** (Track/Album + Preamp).
- Bảng **Signal Path** hiển thị từng tầng âm thanh; khi tắt DSP, luồng tín hiệu đi thẳng nguyên bản (bit-perfect passthrough).

**📱 Đồng hành Sonder Desktop qua LAN**
- Khởi động độc lập mặc định; có thể ghép nối tùy chọn với [Sonder Desktop](https://github.com/Hong-Duc-Dev-Labs/sonder) để stream lossless qua LAN HTTPS ghim chứng chỉ TLS (`SPKI SHA-256`, lưu khóa trong Android Keystore AES-256-GCM).
- Hỗ trợ duyệt thư viện, tìm kiếm, lời bài hát đồng bộ và định tuyến luồng HTTPS từ Desktop qua `RustPlaybackBackend` để dùng USB Direct và DSP trên điện thoại.

**✨ Material 3 Expressive & Trải nghiệm hằng ngày**
- Thanh điều hướng `HorizontalFloatingToolbar`, kệ album M3 Carousel, bật/tắt `FogBackdrop`, chuyển đổi chế độ Đĩa than / Ảnh bìa và sân khấu lời bài hát đồng bộ LRC.
- Yêu thích, Playlist cục bộ, quản lý Hàng đợi, Hẹn giờ tắt (Sleep Timer), Lịch sử & Thống kê nghe nhạc, song ngữ Tiếng Việt / Tiếng Anh.

## 🔗 Ghép nối với Sonder Desktop

1. Trên [Sonder Desktop](https://github.com/Hong-Duc-Dev-Labs/sonder/releases/latest), mở `Settings → Mobile Streaming` và bật stream thư viện (mặc định cổng `48210`).
2. Nhấn **Pair Android device** để hiện mã QR dùng một lần (hiệu lực 5 phút, chứa dấu vân tay TLS SHA-256).
3. Trên Sonder Mobile, mở `Cài đặt → Kết nối Sonder Desktop → Ghép nối / Kết nối`, rồi quét mã QR hoặc chọn máy chủ tìm thấy qua mDNS (`_sonder._tcp.`).

## 📥 Tải xuống & Cài đặt

| Ứng dụng | Nền tảng | Liên kết |
|---|---|---|
| 📱 **Sonder Mobile** | Android 10+ (API 29+) · `.apk` | [Sonder Mobile Releases](https://github.com/Hong-Duc-Dev-Labs/sonder-mobile/releases) |
| 🖥️ **Sonder Desktop** | Windows · macOS · Linux | [Sonder Desktop Releases](https://github.com/Hong-Duc-Dev-Labs/sonder/releases/latest) |

Ứng dụng tích hợp trình kiểm tra cập nhật từ GitHub Releases ngay trong `Cài đặt → Phiên bản & Cập nhật` (`Settings → App Version & Updates`).

## 🛠️ Biên dịch & Kiểm thử

Yêu cầu JDK 17, Android SDK (`compileSdk 35`, `minSdk 29`). Thư viện native `libsonder_mobile_core.so` đã được biên dịch sẵn trong `app/src/main/jniLibs/`; nếu cần build lại lõi Rust (`rust/sonder-mobile-core`), cần thêm Rust toolchain, `cargo-ndk` và repo anh em `Sonder` tại `D:/Dev/Sonder` (cung cấp `sonder-decode` và `sonder-dsp`).

```sh
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug   # unit test, lint và build APK debug
cargo test --manifest-path rust/sonder-mobile-core/Cargo.toml            # kiểm thử lõi Rust
```

Chi tiết kết quả kiểm chứng và danh mục kiểm tra trên thiết bị thật nằm ở [`docs/verification.md`](docs/verification.md); lịch sử thay đổi ở [`CHANGELOG.md`](CHANGELOG.md) và hệ thống thiết kế ở [`DESIGN.md`](DESIGN.md).
