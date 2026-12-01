mod decoder;
mod dsp;
mod probe;
mod progressive;
mod usb_sink;

use std::fs::File;

pub use decoder::RustAudioDecoder;
pub use dsp::{
    ApoParseResult, CrossfeedPresetKind, DspConfig, PeqBandConfig, PeqBandKind, ReplayGainMode,
    TrackReplayGain, export_equalizer_apo, parse_equalizer_apo,
};
pub use progressive::ProgressiveStreamControl;
pub use usb_sink::{UsbDirectAudioSink, UsbDirectPlayer, UsbDirectPlayerStatus};

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum CoreError {
    #[error("I/O error: {0}")]
    Io(String),
    #[error("Probe error: {0}")]
    Probe(String),
    #[error("Decode error: {0}")]
    Decode(String),
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct LocalAudioMeta {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub track_no: Option<u32>,
    pub disc_no: Option<u32>,
    pub year: Option<i32>,
    pub genre: Option<String>,
    pub format: String,
    pub sample_rate: u32,
    pub bit_depth: Option<u32>,
    pub channels: u16,
    pub is_dsd: bool,
    pub duration_ms: u64,
    pub rg_track_gain: Option<f64>,
    pub rg_track_peak: Option<f64>,
    pub rg_album_gain: Option<f64>,
    pub rg_album_peak: Option<f64>,
    pub lyrics: Option<String>,
    pub cover_bytes: Option<Vec<u8>>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DecoderFormatInfo {
    pub sample_rate: u32,
    pub output_sample_rate: u32,
    pub bit_depth: u32,
    pub channels: u16,
    pub is_dsd: bool,
    pub duration_ms: u64,
}

#[uniffi::export]
pub fn probe_audio_fd(fd: i32, ext_hint: String) -> Result<LocalAudioMeta, CoreError> {
    probe::probe_audio_fd_impl(fd, ext_hint)
}

#[uniffi::export]
pub fn probe_audio_path(path: String, ext_hint: String) -> Result<LocalAudioMeta, CoreError> {
    probe::probe_audio_path_impl(path, ext_hint)
}

#[cfg(unix)]
pub(crate) fn dup_fd_to_file(fd: i32) -> Result<File, CoreError> {
    use std::os::fd::FromRawFd;
    let dup_fd = unsafe { libc::dup(fd) };
    if dup_fd < 0 {
        return Err(CoreError::Io(format!(
            "dup({fd}) failed: {}",
            std::io::Error::last_os_error()
        )));
    }
    Ok(unsafe { File::from_raw_fd(dup_fd) })
}

#[cfg(not(unix))]
pub(crate) fn dup_fd_to_file(_fd: i32) -> Result<File, CoreError> {
    Err(CoreError::Io(
        "probe_audio_fd/open_fd is only supported on Unix/Android targets".to_string(),
    ))
}
