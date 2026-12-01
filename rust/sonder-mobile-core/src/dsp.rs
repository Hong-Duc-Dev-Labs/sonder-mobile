use sonder_dsp::{
    BiquadKind, Crossfeed, CrossfeedPreset, Gain, GainHandle, LevelingStage, Peq, PeqBand,
    PeqStage, Stage, StreamFormat,
};

use crate::CoreError;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PeqBandKind {
    Peak,
    LowShelf,
    HighShelf,
    LowPass,
    HighPass,
    BandPass,
    Notch,
}

impl From<PeqBandKind> for BiquadKind {
    fn from(value: PeqBandKind) -> Self {
        match value {
            PeqBandKind::Peak => BiquadKind::Peak,
            PeqBandKind::LowShelf => BiquadKind::LowShelf,
            PeqBandKind::HighShelf => BiquadKind::HighShelf,
            PeqBandKind::LowPass => BiquadKind::LowPass,
            PeqBandKind::HighPass => BiquadKind::HighPass,
            PeqBandKind::BandPass => BiquadKind::BandPass,
            PeqBandKind::Notch => BiquadKind::Notch,
        }
    }
}

impl From<BiquadKind> for PeqBandKind {
    fn from(value: BiquadKind) -> Self {
        match value {
            BiquadKind::Peak => PeqBandKind::Peak,
            BiquadKind::LowShelf => PeqBandKind::LowShelf,
            BiquadKind::HighShelf => PeqBandKind::HighShelf,
            BiquadKind::LowPass => PeqBandKind::LowPass,
            BiquadKind::HighPass => PeqBandKind::HighPass,
            BiquadKind::BandPass => PeqBandKind::BandPass,
            BiquadKind::Notch => PeqBandKind::Notch,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PeqBandConfig {
    pub kind: PeqBandKind,
    pub freq_hz: f64,
    pub gain_db: f64,
    pub q: f64,
    pub enabled: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum CrossfeedPresetKind {
    Default,
    ChuMoy,
    JanMeier,
    Subtle,
}

impl From<CrossfeedPresetKind> for CrossfeedPreset {
    fn from(value: CrossfeedPresetKind) -> Self {
        match value {
            CrossfeedPresetKind::Default => CrossfeedPreset::Default,
            CrossfeedPresetKind::ChuMoy => CrossfeedPreset::ChuMoy,
            CrossfeedPresetKind::JanMeier | CrossfeedPresetKind::Subtle => CrossfeedPreset::JanMeier,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ReplayGainMode {
    Off,
    Track,
    Album,
}

#[derive(Debug, Clone, PartialEq, Default, uniffi::Record)]
pub struct TrackReplayGain {
    pub track_gain_db: Option<f64>,
    pub track_peak: Option<f64>,
    pub album_gain_db: Option<f64>,
    pub album_peak: Option<f64>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DspConfig {
    pub enabled: bool,
    pub peq_enabled: bool,
    pub peq_preamp_db: f64,
    pub peq_bands: Vec<PeqBandConfig>,
    pub crossfeed_enabled: bool,
    pub crossfeed_preset: CrossfeedPresetKind,
    pub replay_gain_mode: ReplayGainMode,
    pub replay_gain_preamp_db: f64,
}

impl Default for DspConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            peq_enabled: false,
            peq_preamp_db: 0.0,
            peq_bands: Vec::new(),
            crossfeed_enabled: false,
            crossfeed_preset: CrossfeedPresetKind::Default,
            replay_gain_mode: ReplayGainMode::Off,
            replay_gain_preamp_db: 0.0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ApoParseResult {
    pub preamp_db: f64,
    pub bands: Vec<PeqBandConfig>,
    pub warnings: Vec<String>,
}

#[uniffi::export]
pub fn parse_equalizer_apo(text: String) -> Result<ApoParseResult, CoreError> {
    let imported = Peq::from_apo_text(&text).map_err(|e| CoreError::Decode(e.to_string()))?;
    Ok(ApoParseResult {
        preamp_db: imported.peq.preamp_db,
        bands: imported
            .peq
            .bands
            .into_iter()
            .map(|b| PeqBandConfig {
                kind: b.kind.into(),
                freq_hz: b.freq_hz,
                gain_db: b.gain_db,
                q: b.q,
                enabled: b.enabled,
            })
            .collect(),
        warnings: imported.warnings,
    })
}

#[uniffi::export]
pub fn export_equalizer_apo(preamp_db: f64, bands: Vec<PeqBandConfig>) -> String {
    let peq = Peq {
        preamp_db,
        bands: bands
            .into_iter()
            .map(|b| PeqBand {
                kind: b.kind.into(),
                freq_hz: b.freq_hz,
                gain_db: b.gain_db,
                q: b.q,
                enabled: b.enabled,
            })
            .collect(),
    }
    .sanitized();
    peq.to_apo_text()
}

pub(crate) fn select_replay_gain(
    mode: ReplayGainMode,
    preamp_db: f64,
    tags: &TrackReplayGain,
) -> Option<Gain> {
    let (raw_gain, raw_peak) = match mode {
        ReplayGainMode::Off => return None,
        ReplayGainMode::Track => (
            tags.track_gain_db.or(tags.album_gain_db)?,
            tags.track_peak.or(tags.album_peak).unwrap_or(0.0),
        ),
        ReplayGainMode::Album => (
            tags.album_gain_db.or(tags.track_gain_db)?,
            tags.album_peak.or(tags.track_peak).unwrap_or(0.0),
        ),
    };
    Some(Gain {
        gain_db: raw_gain + preamp_db,
        peak: raw_peak,
    })
}

pub(crate) struct DspChain {
    stages: Vec<Box<dyn Stage>>,
    gain_handle: GainHandle,
    scratch_a: Vec<f64>,
    scratch_b: Vec<f64>,
}

impl DspChain {
    pub fn new() -> Self {
        Self {
            stages: Vec::new(),
            gain_handle: GainHandle::default(),
            scratch_a: Vec::new(),
            scratch_b: Vec::new(),
        }
    }

    pub fn is_bypassed(&self) -> bool {
        self.stages.is_empty()
    }

    pub fn configure(&mut self, config: &DspConfig, track_rg: &TrackReplayGain, format: StreamFormat) {
        self.stages.clear();
        if !config.enabled {
            return;
        }

        if config.peq_enabled {
            let peq = Peq {
                preamp_db: config.peq_preamp_db,
                bands: config
                    .peq_bands
                    .iter()
                    .map(|b| PeqBand {
                        kind: b.kind.into(),
                        freq_hz: b.freq_hz,
                        gain_db: b.gain_db,
                        q: b.q,
                        enabled: b.enabled,
                    })
                    .collect(),
            }
            .sanitized();
            if peq.active() {
                let mut stage = PeqStage::new(peq);
                stage.configure(format);
                self.stages.push(Box::new(stage));
            }
        }

        if config.crossfeed_enabled {
            let mut stage = Crossfeed::new(config.crossfeed_preset.into());
            stage.configure(format);
            self.stages.push(Box::new(stage));
        }

        if let Some(gain) = select_replay_gain(config.replay_gain_mode, config.replay_gain_preamp_db, track_rg) {
            self.gain_handle.set_gain(gain);
            let mut stage = LevelingStage::new(self.gain_handle.clone());
            stage.configure(format);
            self.stages.push(Box::new(stage));
        }
    }

    pub fn reset(&mut self) {
        for stage in &mut self.stages {
            stage.reset();
        }
    }

    pub fn process_i32_in_place(&mut self, samples: &mut [i32], channels: usize) {
        if self.stages.is_empty() || samples.is_empty() {
            return;
        }
        let channels = channels.max(1);
        let frames = samples.len() / channels;
        if frames == 0 {
            return;
        }

        let scale_in = 1.0 / 2_147_483_648.0;
        self.scratch_a.clear();
        self.scratch_a.reserve(samples.len());
        for &s in samples.iter() {
            self.scratch_a.push((s as f64) * scale_in);
        }

        let mut current_frames = frames;
        for stage in &mut self.stages {
            let max_frames = stage.max_out(current_frames);
            self.scratch_b.resize(max_frames * channels, 0.0);
            let written = stage.process(&self.scratch_a[..current_frames * channels], &mut self.scratch_b);
            current_frames = written;
            std::mem::swap(&mut self.scratch_a, &mut self.scratch_b);
        }

        let out_len = (current_frames * channels).min(samples.len());
        for (dst, &src) in samples[..out_len].iter_mut().zip(&self.scratch_a[..out_len]) {
            let clamped = src.clamp(-1.0, 0.999_999_999);
            *dst = (clamped * (i32::MAX as f64)) as i32;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_and_exports_equalizer_apo() {
        let apo = "Preamp: -4.2 dB\nFilter 1: ON PK Fc 105 Hz Gain 3.5 dB Q 0.71\nFilter 2: ON LSC Fc 100 Hz Gain 2.0 dB Q 0.70\n";
        let parsed = parse_equalizer_apo(apo.to_string()).expect("should parse APO text");
        assert!((parsed.preamp_db - (-4.2)).abs() < 1e-6);
        assert_eq!(parsed.bands.len(), 2);
        assert_eq!(parsed.bands[0].kind, PeqBandKind::Peak);
        assert!((parsed.bands[0].freq_hz - 105.0).abs() < 1e-6);
        assert_eq!(parsed.bands[1].kind, PeqBandKind::LowShelf);

        let exported = export_equalizer_apo(parsed.preamp_db, parsed.bands.clone());
        let reparsed = parse_equalizer_apo(exported).expect("round-trip APO");
        assert_eq!(reparsed.bands.len(), 2);
    }

    #[test]
    fn replay_gain_selection_prefers_mode_and_falls_back() {
        let tags = TrackReplayGain {
            track_gain_db: Some(-6.5),
            track_peak: Some(0.95),
            album_gain_db: Some(-4.0),
            album_peak: Some(0.98),
        };
        assert!(select_replay_gain(ReplayGainMode::Off, 0.0, &tags).is_none());

        let track = select_replay_gain(ReplayGainMode::Track, 1.0, &tags).unwrap();
        assert!((track.gain_db - (-5.5)).abs() < 1e-6);
        assert!((track.peak - 0.95).abs() < 1e-6);

        let album = select_replay_gain(ReplayGainMode::Album, 0.0, &tags).unwrap();
        assert!((album.gain_db - (-4.0)).abs() < 1e-6);
        assert!((album.peak - 0.98).abs() < 1e-6);
    }

    #[test]
    fn dsp_chain_bypasses_when_disabled_and_shapes_when_enabled() {
        let mut chain = DspChain::new();
        let fmt = StreamFormat { rate: 48_000, channels: 2 };
        let cfg_off = DspConfig::default();
        chain.configure(&cfg_off, &TrackReplayGain::default(), fmt);
        assert!(chain.is_bypassed());

        let cfg_on = DspConfig {
            enabled: true,
            peq_enabled: true,
            peq_preamp_db: -6.0,
            peq_bands: vec![],
            crossfeed_enabled: false,
            crossfeed_preset: CrossfeedPresetKind::Default,
            replay_gain_mode: ReplayGainMode::Off,
            replay_gain_preamp_db: 0.0,
        };
        chain.configure(&cfg_on, &TrackReplayGain::default(), fmt);
        assert!(!chain.is_bypassed());

        let mut samples = vec![1_000_000_000i32, -1_000_000_000i32];
        chain.process_i32_in_place(&mut samples, 2);
        // -6 dB is roughly half amplitude
        assert!(samples[0] < 600_000_000 && samples[0] > 400_000_000);
    }
}
