use std::fs::File;
use std::io::{BufReader, Cursor, Read, Seek, SeekFrom};

use lofty::config::ParseOptions;
use lofty::file::{AudioFile, FileType, TaggedFileExt};
use lofty::mpeg::MpegFile;
use lofty::picture::PictureType;
use lofty::probe::Probe;
use lofty::tag::{Accessor, ItemKey, Tag};
use sonder_decode::SourceDecoder;

use crate::{CoreError, LocalAudioMeta, dup_fd_to_file};

pub fn probe_audio_fd_impl(fd: i32, ext_hint: String) -> Result<LocalAudioMeta, CoreError> {
    let file = dup_fd_to_file(fd)?;
    probe_file(file, &ext_hint)
}

pub fn probe_audio_path_impl(path: String, ext_hint: String) -> Result<LocalAudioMeta, CoreError> {
    let file = File::open(&path).map_err(|e| CoreError::Io(e.to_string()))?;
    probe_file(file, &ext_hint)
}

fn probe_file(mut file: File, ext_hint: &str) -> Result<LocalAudioMeta, CoreError> {
    let byte_len = file.metadata().ok().map(|m| m.len());
    let ext = ext_hint.trim().trim_start_matches('.').to_ascii_lowercase();

    let mut magic = [0u8; 4];
    let is_dsd = file.read_exact(&mut magic).is_ok() && (&magic == b"DSD " || &magic == b"FRM8");
    file.seek(SeekFrom::Start(0))
        .map_err(|e| CoreError::Io(e.to_string()))?;

    if is_dsd {
        return probe_dsd(file, byte_len, &ext, &magic);
    }

    let mut reader = BufReader::new(file);
    let mut probe = Probe::new(&mut reader).options(ParseOptions::new());
    if let Some(ft) = file_type_from_ext(&ext) {
        probe = probe.set_file_type(ft);
    } else {
        probe = probe.guess_file_type().map_err(|e| CoreError::Probe(e.to_string()))?;
    }

    let tagged = probe.read().map_err(|e| CoreError::Probe(e.to_string()))?;
    let props = tagged.properties();
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag());

    let format = detect_format_name(&ext, tagged.file_type());
    let sample_rate = props.sample_rate().unwrap_or(44_100);
    let bit_depth = props.bit_depth().map(u32::from);
    let channels = props.channels().map(u16::from).unwrap_or(2);
    let duration_ms = props.duration().as_millis() as u64;

    Ok(build_meta_from_tag(
        tag,
        format,
        sample_rate,
        bit_depth,
        channels,
        false,
        duration_ms,
    ))
}

fn probe_dsd(
    mut file: File,
    byte_len: Option<u64>,
    ext: &str,
    magic: &[u8; 4],
) -> Result<LocalAudioMeta, CoreError> {
    let id3_bytes = if magic == b"DSD " {
        read_dsf_id3(&mut file)
    } else {
        read_dff_id3(&mut file)
    };
    file.seek(SeekFrom::Start(0))
        .map_err(|e| CoreError::Io(e.to_string()))?;

    let decoder = SourceDecoder::open_source(Box::new(file), byte_len, Some(ext))
        .map_err(|e| CoreError::Decode(e.to_string()))?;

    let (sample_rate, channels, duration_ms) = match decoder.format() {
        sonder_decode::TrackFormat::Dsd(dsd) => {
            let dur = dsd.duration().map(|d| d.as_millis() as u64).unwrap_or(0);
            (dsd.rate, dsd.channels, dur)
        }
        sonder_decode::TrackFormat::Pcm(pcm) => (pcm.rate, pcm.channels, 0),
    };

    let format = if magic == b"DSD " { "dsf" } else { "dff" }.to_string();
    let id3_tag = id3_bytes.and_then(|bytes| parse_id3_blob(&bytes));

    Ok(build_meta_from_tag(
        id3_tag.as_ref(),
        format,
        sample_rate,
        Some(1),
        channels,
        true,
        duration_ms,
    ))
}

fn parse_id3_blob(bytes: &[u8]) -> Option<Tag> {
    if bytes.len() < 10 || &bytes[0..3] != b"ID3" {
        return None;
    }
    let file = MpegFile::read_from(
        &mut Cursor::new(bytes),
        ParseOptions::new().read_properties(false),
    )
    .ok()?;
    file.id3v2().cloned().map(Tag::from)
}

fn read_dsf_id3(file: &mut File) -> Option<Vec<u8>> {
    file.seek(SeekFrom::Start(20)).ok()?;
    let mut ptr_buf = [0u8; 8];
    file.read_exact(&mut ptr_buf).ok()?;
    let id3_offset = u64::from_le_bytes(ptr_buf);
    if id3_offset == 0 {
        return None;
    }
    let len = file.metadata().ok()?.len();
    if id3_offset >= len || len - id3_offset > 32 * 1024 * 1024 {
        return None;
    }
    file.seek(SeekFrom::Start(id3_offset)).ok()?;
    let mut out = Vec::with_capacity((len - id3_offset) as usize);
    file.read_to_end(&mut out).ok()?;
    Some(out)
}

fn read_dff_id3(file: &mut File) -> Option<Vec<u8>> {
    let len = file.metadata().ok()?.len();
    let mut pos = 12u64;
    while pos + 12 <= len {
        file.seek(SeekFrom::Start(pos)).ok()?;
        let mut hdr = [0u8; 12];
        file.read_exact(&mut hdr).ok()?;
        let size = u64::from_be_bytes(hdr[4..12].try_into().ok()?);
        if &hdr[0..4] == b"ID3 " && size <= 32 * 1024 * 1024 && pos + 12 + size <= len {
            let mut out = vec![0u8; size as usize];
            file.read_exact(&mut out).ok()?;
            return Some(out);
        }
        let step = 12u64.saturating_add(size).saturating_add(size & 1);
        if step == 0 {
            break;
        }
        pos = pos.saturating_add(step);
    }
    None
}

fn build_meta_from_tag(
    tag: Option<&Tag>,
    format: String,
    sample_rate: u32,
    bit_depth: Option<u32>,
    channels: u16,
    is_dsd: bool,
    duration_ms: u64,
) -> LocalAudioMeta {
    let title = tag.and_then(|t| t.title().map(|s| s.trim().to_string())).filter(|s| !s.is_empty());
    let artist = tag.and_then(|t| t.artist().map(|s| s.trim().to_string())).filter(|s| !s.is_empty());
    let album = tag.and_then(|t| t.album().map(|s| s.trim().to_string())).filter(|s| !s.is_empty());
    let album_artist = tag
        .and_then(|t| t.get_string(ItemKey::AlbumArtist).map(|s| s.trim().to_string()))
        .filter(|s| !s.is_empty());
    let track_no = tag.and_then(|t| t.track());
    let disc_no = tag.and_then(|t| t.disk());
    let year = tag.and_then(|t| {
        t.date()
            .map(|d| i32::from(d.year))
            .or_else(|| t.get_string(ItemKey::Year).and_then(parse_year_str))
            .or_else(|| t.get_string(ItemKey::RecordingDate).and_then(parse_year_str))
    });
    let genre = tag.and_then(|t| t.genre().map(|s| s.trim().to_string())).filter(|s| !s.is_empty());

    let rg_track_gain = tag.and_then(|t| parse_rg_db(t.get_string(ItemKey::ReplayGainTrackGain)));
    let rg_track_peak = tag.and_then(|t| parse_rg_float(t.get_string(ItemKey::ReplayGainTrackPeak)));
    let rg_album_gain = tag.and_then(|t| parse_rg_db(t.get_string(ItemKey::ReplayGainAlbumGain)));
    let rg_album_peak = tag.and_then(|t| parse_rg_float(t.get_string(ItemKey::ReplayGainAlbumPeak)));

    let lyrics = tag
        .and_then(|t| {
            t.get_string(ItemKey::Lyrics)
                .or_else(|| t.get_string(ItemKey::UnsyncLyrics))
                .map(|s| s.trim().to_string())
        })
        .filter(|s| !s.is_empty());

    let cover_bytes = tag.and_then(|t| {
        let pics = t.pictures();
        pics.iter()
            .find(|p| p.pic_type() == PictureType::CoverFront)
            .or_else(|| pics.first())
            .map(|p| p.data().to_vec())
    });

    LocalAudioMeta {
        title,
        artist,
        album,
        album_artist,
        track_no,
        disc_no,
        year,
        genre,
        format,
        sample_rate,
        bit_depth,
        channels,
        is_dsd,
        duration_ms,
        rg_track_gain,
        rg_track_peak,
        rg_album_gain,
        rg_album_peak,
        lyrics,
        cover_bytes,
    }
}

fn parse_year_str(raw: &str) -> Option<i32> {
    let digits: String = raw.trim().chars().take(4).collect();
    if digits.len() == 4 {
        digits.parse::<i32>().ok().filter(|&y| (1000..=9999).contains(&y))
    } else {
        None
    }
}

fn parse_rg_db(raw: Option<&str>) -> Option<f64> {
    let s = raw?.trim();
    let num = s.split_whitespace().next()?;
    num.parse::<f64>().ok().filter(|v| v.is_finite())
}

fn parse_rg_float(raw: Option<&str>) -> Option<f64> {
    let s = raw?.trim();
    s.parse::<f64>().ok().filter(|v| v.is_finite())
}

fn file_type_from_ext(ext: &str) -> Option<FileType> {
    match ext {
        "flac" => Some(FileType::Flac),
        "wav" => Some(FileType::Wav),
        "aif" | "aiff" | "aifc" => Some(FileType::Aiff),
        "m4a" | "mp4" | "alac" => Some(FileType::Mp4),
        "mp3" => Some(FileType::Mpeg),
        "ogg" => Some(FileType::Vorbis),
        "opus" => Some(FileType::Opus),
        "aac" => Some(FileType::Aac),
        _ => None,
    }
}

fn detect_format_name(ext: &str, ft: FileType) -> String {
    match ft {
        FileType::Flac => "flac".to_string(),
        FileType::Wav => "wav".to_string(),
        FileType::Aiff => "aiff".to_string(),
        FileType::Mp4 => if ext == "alac" || ext == "m4a" { "alac".to_string() } else { "mp4".to_string() },
        FileType::Mpeg => "mp3".to_string(),
        FileType::Vorbis => "ogg".to_string(),
        FileType::Opus => "opus".to_string(),
        FileType::Aac => "aac".to_string(),
        _ => if ext.is_empty() { "unknown".to_string() } else { ext.to_string() },
    }
}
