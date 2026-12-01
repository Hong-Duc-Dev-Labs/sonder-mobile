use std::fs::File;
use std::sync::{Arc, Mutex};

use sonder_decode::{ReadSeek, SourceDecoder, TrackFormat};
use sonder_dsp::{DSD_PCM_RATES, DsdToPcm, StreamFormat};

use crate::dsp::{DspChain, DspConfig, TrackReplayGain};
use crate::progressive::{ProgressiveFile, ProgressiveStreamControl};
use crate::{CoreError, DecoderFormatInfo, dup_fd_to_file};

struct DecoderInner {
    decoder: Option<SourceDecoder>,
    dsd_to_pcm: Option<DsdToPcm>,
    source_rate: u32,
    output_rate: u32,
    bit_depth: u32,
    channels: u16,
    is_dsd: bool,
    duration_ms: u64,
    /// Interleaved left-justified `i32` samples buffered for frame-aligned reads.
    pending_i32: Vec<i32>,
    pending_offset: usize,
    raw_i32_scratch: Vec<i32>,
    raw_dsd_scratch: Vec<u8>,
    dsd_f64_scratch: Vec<f64>,
    /// Item 136 DSP chain (PEQ, Crossfeed, ReplayGain Leveling).
    dsp_chain: DspChain,
    output_frames_read: u64,
}

#[derive(uniffi::Object)]
pub struct RustAudioDecoder {
    inner: Mutex<DecoderInner>,
}

#[uniffi::export]
impl RustAudioDecoder {
    #[uniffi::constructor]
    pub fn open_fd(fd: i32, ext_hint: String) -> Result<Arc<Self>, CoreError> {
        let file = dup_fd_to_file(fd)?;
        let byte_len = file.metadata().ok().map(|m| m.len());
        Self::open_reader(Box::new(file), byte_len, &ext_hint)
    }

    #[uniffi::constructor]
    pub fn open_path(path: String, ext_hint: String) -> Result<Arc<Self>, CoreError> {
        let file = File::open(&path).map_err(|e| CoreError::Io(e.to_string()))?;
        let byte_len = file.metadata().ok().map(|m| m.len());
        Self::open_reader(Box::new(file), byte_len, &ext_hint)
    }

    #[uniffi::constructor]
    pub fn open_progressive_path(
        path: String,
        ext_hint: String,
        control: Arc<ProgressiveStreamControl>,
    ) -> Result<Arc<Self>, CoreError> {
        let file = File::open(&path).map_err(|e| CoreError::Io(e.to_string()))?;
        let byte_len = control.content_length();
        let reader = ProgressiveFile::new(file, control);
        Self::open_reader(Box::new(reader), byte_len, &ext_hint)
    }

    pub fn format_info(&self) -> DecoderFormatInfo {
        let g = self.inner.lock().unwrap();
        DecoderFormatInfo {
            sample_rate: g.source_rate,
            output_sample_rate: g.output_rate,
            bit_depth: g.bit_depth,
            channels: g.channels,
            is_dsd: g.is_dsd,
            duration_ms: g.duration_ms,
        }
    }

    pub fn set_dsp_config(&self, config: DspConfig, track_rg: TrackReplayGain) {
        let mut g = self.inner.lock().unwrap();
        let format = StreamFormat {
            rate: g.output_rate.max(1),
            channels: g.channels.max(1),
        };
        g.dsp_chain.configure(&config, &track_rg, format);
    }

    /// Reads up to `max_frames` interleaved PCM frames packed according to `target_bits`:
    /// - `16`: signed 16-bit LE (`ENCODING_PCM_16BIT`)
    /// - `24`: signed 24-bit packed LE (`ENCODING_PCM_24BIT_PACKED`)
    /// - `32`: signed 32-bit LE (`ENCODING_PCM_32BIT`)
    /// - `0`: 32-bit IEEE float LE (`ENCODING_PCM_FLOAT`)
    ///
    /// Returns an empty vector at end-of-stream.
    pub fn read_pcm_bytes(&self, target_bits: u32, max_frames: u32) -> Result<Vec<u8>, CoreError> {
        let mut out = Vec::new();
        self.read_pcm_into(target_bits, max_frames, &mut out)?;
        Ok(out)
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<(), CoreError> {
        let mut g = self.inner.lock().unwrap();
        let is_dsd = g.is_dsd;
        let source_rate = g.source_rate;
        let decoder = g
            .decoder
            .as_mut()
            .ok_or_else(|| CoreError::Decode("decoder closed".to_string()))?;

        let unit = if is_dsd {
            let byte_rate = decoder.source_format().rate as u64;
            (position_ms.saturating_mul(byte_rate)) / 1000
        } else {
            (position_ms.saturating_mul(source_rate as u64)) / 1000
        };

        decoder
            .seek(unit)
            .map_err(|e| CoreError::Decode(e.to_string()))?;

        if let Some(dsd2pcm) = g.dsd_to_pcm.as_mut() {
            dsd2pcm.reset();
        }
        g.dsp_chain.reset();
        g.pending_i32.clear();
        g.pending_offset = 0;
        g.output_frames_read = (position_ms.saturating_mul(g.output_rate as u64)) / 1000;
        Ok(())
    }

    pub fn position_ms(&self) -> u64 {
        let g = self.inner.lock().unwrap();
        if g.output_rate == 0 {
            return 0;
        }
        (g.output_frames_read.saturating_mul(1000)) / u64::from(g.output_rate)
    }

    pub fn close_decoder(&self) {
        let mut g = self.inner.lock().unwrap();
        g.decoder = None;
        g.dsd_to_pcm = None;
        g.pending_i32.clear();
        g.pending_offset = 0;
    }
}

impl RustAudioDecoder {
    pub(crate) fn read_pcm_into(
        &self,
        target_bits: u32,
        max_frames: u32,
        out: &mut Vec<u8>,
    ) -> Result<usize, CoreError> {
        out.clear();
        let mut g = self.inner.lock().unwrap();
        let channels = usize::from(g.channels.max(1));
        let want_samples = usize::try_from(max_frames).unwrap_or(4096).saturating_mul(channels);
        if want_samples == 0 {
            return Ok(0);
        }

        while g.pending_offset >= g.pending_i32.len() {
            if !fill_next_block(&mut g)? {
                return Ok(0);
            }
            if !g.dsp_chain.is_bypassed() {
                let mut block = std::mem::take(&mut g.pending_i32);
                g.dsp_chain.process_i32_in_place(&mut block, channels);
                g.pending_i32 = block;
            }
        }

        let avail = g.pending_i32.len() - g.pending_offset;
        let take_samples = avail.min(want_samples);
        let slice = &g.pending_i32[g.pending_offset..g.pending_offset + take_samples];
        pack_i32_samples_into(slice, target_bits, out);
        g.pending_offset += take_samples;
        g.output_frames_read += (take_samples / channels) as u64;
        Ok(out.len())
    }

    fn open_reader(
        source: Box<dyn ReadSeek>,
        byte_len: Option<u64>,
        ext_hint: &str,
    ) -> Result<Arc<Self>, CoreError> {
        let ext = ext_hint.trim().trim_start_matches('.').to_ascii_lowercase();
        let ext_opt = if ext.is_empty() { None } else { Some(ext.as_str()) };

        let decoder = SourceDecoder::open_source(source, byte_len, ext_opt)
            .map_err(|e| CoreError::Decode(e.to_string()))?;

        let (source_rate, output_rate, bit_depth, channels, is_dsd, duration_ms, dsd_to_pcm) =
            match decoder.format() {
                TrackFormat::Pcm(pcm) => {
                    let dur = decoder
                        .total()
                        .map(|frames| (frames.saturating_mul(1000)) / u64::from(pcm.rate.max(1)))
                        .unwrap_or(0);
                    (pcm.rate, pcm.rate, pcm.bits, pcm.channels, false, dur, None)
                }
                TrackFormat::Dsd(dsd) => {
                    let out_rate = DSD_PCM_RATES[0]; // 176_400 Hz
                    let conv = DsdToPcm::new(dsd.rate, out_rate, dsd.channels).ok_or_else(|| {
                        CoreError::Decode(format!("unsupported DSD rate {} Hz", dsd.rate))
                    })?;
                    let dur = dsd.duration().map(|d| d.as_millis() as u64).unwrap_or(0);
                    (dsd.rate, out_rate, 24, dsd.channels, true, dur, Some(conv))
                }
            };

        Ok(Arc::new(Self {
            inner: Mutex::new(DecoderInner {
                decoder: Some(decoder),
                dsd_to_pcm,
                source_rate,
                output_rate,
                bit_depth,
                channels,
                is_dsd,
                duration_ms,
                pending_i32: Vec::new(),
                pending_offset: 0,
                raw_i32_scratch: Vec::new(),
                raw_dsd_scratch: Vec::new(),
                dsd_f64_scratch: Vec::new(),
                dsp_chain: DspChain::new(),
                output_frames_read: 0,
            }),
        }))
    }
}

fn fill_next_block(g: &mut DecoderInner) -> Result<bool, CoreError> {
    g.pending_i32.clear();
    g.pending_offset = 0;

    let Some(decoder) = g.decoder.as_mut() else {
        return Ok(false);
    };

    match decoder {
        SourceDecoder::Pcm(pcm_dec) => {
            let frames = pcm_dec
                .next_i32(&mut g.raw_i32_scratch)
                .map_err(|e| CoreError::Decode(e.to_string()))?;
            if frames == 0 {
                return Ok(false);
            }
            std::mem::swap(&mut g.pending_i32, &mut g.raw_i32_scratch);
            Ok(true)
        }
        SourceDecoder::Dsd(dsd_dec) => {
            let conv = g
                .dsd_to_pcm
                .as_mut()
                .ok_or_else(|| CoreError::Decode("missing DSD decimator".to_string()))?;
            loop {
                let bytes = dsd_dec
                    .next_bytes(&mut g.raw_dsd_scratch)
                    .map_err(|e| CoreError::Decode(e.to_string()))?;
                if bytes == 0 {
                    return Ok(false);
                }
                g.dsd_f64_scratch.clear();
                conv.process(&g.raw_dsd_scratch, &mut g.dsd_f64_scratch);
                if !g.dsd_f64_scratch.is_empty() {
                    g.pending_i32.reserve(g.dsd_f64_scratch.len());
                    for &s in &g.dsd_f64_scratch {
                        let clamped = s.clamp(-1.0, 0.999_999_999);
                        g.pending_i32.push((clamped * (i32::MAX as f64)) as i32);
                    }
                    return Ok(true);
                }
            }
        }
    }
}

fn pack_i32_samples_into(samples: &[i32], target_bits: u32, out: &mut Vec<u8>) {
    match target_bits {
        16 => {
            out.reserve(samples.len() * 2);
            for &s in samples {
                let v = (s >> 16) as i16;
                out.extend_from_slice(&v.to_le_bytes());
            }
        }
        24 => {
            out.reserve(samples.len() * 3);
            for &s in samples {
                let shifted = s >> 8;
                let b = shifted.to_le_bytes();
                out.extend_from_slice(&b[0..3]);
            }
        }
        32 => {
            out.reserve(samples.len() * 4);
            for &s in samples {
                out.extend_from_slice(&s.to_le_bytes());
            }
        }
        _ => {
            // IEEE float32 LE
            out.reserve(samples.len() * 4);
            let scale = 1.0f32 / 2_147_483_648.0f32;
            for &s in samples {
                let f = (s as f32) * scale;
                out.extend_from_slice(&f.to_le_bytes());
            }
        }
    }
}
