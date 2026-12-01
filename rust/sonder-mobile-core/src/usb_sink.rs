use std::collections::VecDeque;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

use crate::CoreError;
use crate::decoder::RustAudioDecoder;

const MAX_PACKETS_PER_URB: usize = 64;
const NUM_URBS: usize = 8;
const FEED_CHUNK_FRAMES: u32 = 4096;

#[cfg(unix)]
fn set_urgent_audio_priority() {
    unsafe {
        libc::setpriority(libc::PRIO_PROCESS, 0, -19);
    }
}

#[cfg(not(unix))]
fn set_urgent_audio_priority() {}

struct RingState {
    buf: VecDeque<u8>,
    capacity: usize,
    paused: bool,
    running: bool,
    error: Option<String>,
}

struct SharedState {
    ring: Mutex<RingState>,
    space_available: Condvar,
}

#[derive(uniffi::Object)]
pub struct UsbDirectAudioSink {
    shared: Arc<SharedState>,
    worker: Mutex<Option<JoinHandle<()>>>,
}

#[uniffi::export]
impl UsbDirectAudioSink {
    #[uniffi::constructor]
    pub fn open(
        fd: i32,
        endpoint_address: u8,
        max_packet_size: u16,
        interval: u8,
        is_uac2: bool,
        sample_rate: u32,
        channels: u16,
        subslot_size: u8,
    ) -> Result<Arc<Self>, CoreError> {
        if fd < 0 {
            return Err(CoreError::Io("Invalid USB file descriptor".to_string()));
        }
        if max_packet_size == 0 || sample_rate == 0 || channels == 0 || !(2..=4).contains(&subslot_size) {
            return Err(CoreError::Io("Invalid USB audio stream parameters".to_string()));
        }

        let bytes_per_frame = usize::from(channels) * usize::from(subslot_size);
        let packets_per_sec = compute_packets_per_sec(interval, is_uac2);
        let packets_per_urb = compute_packets_per_urb(packets_per_sec);
        // ~250 ms ring buffer capacity, aligned to frame size
        let raw_cap = ((sample_rate as usize * bytes_per_frame) / 4).max(bytes_per_frame * 512);
        let capacity = (raw_cap / bytes_per_frame) * bytes_per_frame;

        let shared = Arc::new(SharedState {
            ring: Mutex::new(RingState {
                buf: VecDeque::with_capacity(capacity),
                capacity,
                paused: false,
                running: true,
                error: None,
            }),
            space_available: Condvar::new(),
        });

        let cfg = StreamConfig {
            fd,
            endpoint_address,
            max_packet_size: usize::from(max_packet_size),
            packets_per_sec,
            packets_per_urb,
            sample_rate,
            bytes_per_frame,
        };

        let shared_clone = Arc::clone(&shared);
        let handle = thread::Builder::new()
            .name("sonder-usb-iso".to_string())
            .spawn(move || {
                set_urgent_audio_priority();
                run_iso_loop(cfg, shared_clone);
            })
            .map_err(|e| CoreError::Io(format!("Failed to spawn USB audio thread: {e}")))?;

        Ok(Arc::new(Self {
            shared,
            worker: Mutex::new(Some(handle)),
        }))
    }

    pub fn write_pcm(&self, data: Vec<u8>) -> Result<(), CoreError> {
        self.write_pcm_slice(&data)
    }

    pub fn set_paused(&self, paused: bool) {
        let mut guard = self.shared.ring.lock().unwrap();
        guard.paused = paused;
        self.shared.space_available.notify_all();
    }

    pub fn flush(&self) {
        let mut guard = self.shared.ring.lock().unwrap();
        guard.buf.clear();
        self.shared.space_available.notify_all();
    }

    pub fn is_healthy(&self) -> bool {
        let guard = self.shared.ring.lock().unwrap();
        guard.running && guard.error.is_none()
    }

    pub fn close_sink(&self) {
        {
            let mut guard = self.shared.ring.lock().unwrap();
            guard.running = false;
            self.shared.space_available.notify_all();
        }
        if let Some(handle) = self.worker.lock().unwrap().take() {
            let _ = handle.join();
        }
    }
}

impl UsbDirectAudioSink {
    pub(crate) fn write_pcm_slice(&self, data: &[u8]) -> Result<(), CoreError> {
        self.write_pcm_slice_with_stall_timeout(data, Duration::from_secs(2))
    }

    fn write_pcm_slice_with_stall_timeout(
        &self,
        data: &[u8],
        stall_timeout: Duration,
    ) -> Result<(), CoreError> {
        if data.is_empty() {
            return Ok(());
        }
        let mut offset = 0;
        let mut stalled_since: Option<std::time::Instant> = None;
        let mut guard = self.shared.ring.lock().unwrap();
        while offset < data.len() {
            if let Some(ref err) = guard.error {
                return Err(CoreError::Io(err.clone()));
            }
            if !guard.running {
                return Err(CoreError::Io("USB sink closed".to_string()));
            }
            let free = guard.capacity.saturating_sub(guard.buf.len());
            if free > 0 {
                let to_copy = free.min(data.len() - offset);
                guard.buf.extend(&data[offset..offset + to_copy]);
                offset += to_copy;
                stalled_since = None;
                self.shared.space_available.notify_all();
            } else {
                if guard.paused {
                    stalled_since = None;
                } else {
                    let started = *stalled_since.get_or_insert_with(std::time::Instant::now);
                    if started.elapsed() >= stall_timeout {
                        let msg = "USB audio sink stalled (no URB completions)".to_string();
                        guard.error = Some(msg.clone());
                        guard.running = false;
                        self.shared.space_available.notify_all();
                        return Err(CoreError::Io(msg));
                    }
                }
                let (next_guard, _) = self
                    .shared
                    .space_available
                    .wait_timeout(guard, Duration::from_millis(20))
                    .unwrap();
                guard = next_guard;
            }
        }
        Ok(())
    }

    pub(crate) fn buffered_bytes(&self) -> usize {
        self.shared.ring.lock().unwrap().buf.len()
    }

    pub(crate) fn last_error(&self) -> Option<String> {
        self.shared.ring.lock().unwrap().error.clone()
    }
}

impl Drop for UsbDirectAudioSink {
    fn drop(&mut self) {
        self.close_sink();
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct UsbDirectPlayerStatus {
    pub position_ms: u64,
    pub is_finished: bool,
    pub error: Option<String>,
}

struct PumpState {
    running: bool,
    paused: bool,
    finished: bool,
    error: Option<String>,
}

/// Native Rust playback pump connecting [RustAudioDecoder] directly to [UsbDirectAudioSink]
/// on an `URGENT_AUDIO` thread with zero per-chunk JNI/UniFFI round-trips.
#[derive(uniffi::Object)]
pub struct UsbDirectPlayer {
    decoder: Arc<RustAudioDecoder>,
    sink: Arc<UsbDirectAudioSink>,
    pump: Arc<(Mutex<PumpState>, Condvar)>,
    position_ms: Arc<AtomicU64>,
    seek_generation: Arc<AtomicBool>,
    volume_bits: Arc<AtomicU32>,
    worker: Mutex<Option<JoinHandle<()>>>,
}

#[uniffi::export]
impl UsbDirectPlayer {
    #[uniffi::constructor]
    pub fn start(
        decoder: Arc<RustAudioDecoder>,
        sink: Arc<UsbDirectAudioSink>,
        target_bits: u32,
        initial_paused: bool,
        initial_volume_linear: f32,
    ) -> Result<Arc<Self>, CoreError> {
        sink.set_paused(initial_paused);
        let initial_pos = decoder.position_ms();
        let channels = usize::from(decoder.format_info().channels.max(1));
        let pump = Arc::new((
            Mutex::new(PumpState {
                running: true,
                paused: initial_paused,
                finished: false,
                error: None,
            }),
            Condvar::new(),
        ));
        let position_ms = Arc::new(AtomicU64::new(initial_pos));
        let seek_generation = Arc::new(AtomicBool::new(false));
        let clamped_vol = sanitize_linear_gain(initial_volume_linear);
        let volume_bits = Arc::new(AtomicU32::new(clamped_vol.to_bits()));

        let dec_clone = Arc::clone(&decoder);
        let sink_clone = Arc::clone(&sink);
        let pump_clone = Arc::clone(&pump);
        let pos_clone = Arc::clone(&position_ms);
        let vol_clone = Arc::clone(&volume_bits);

        let handle = thread::Builder::new()
            .name("sonder-usb-feed".to_string())
            .spawn(move || {
                set_urgent_audio_priority();
                run_feed_loop(
                    dec_clone,
                    sink_clone,
                    target_bits,
                    channels,
                    pump_clone,
                    pos_clone,
                    vol_clone,
                );
            })
            .map_err(|e| CoreError::Io(format!("Failed to spawn USB feed thread: {e}")))?;

        Ok(Arc::new(Self {
            decoder,
            sink,
            pump,
            position_ms,
            seek_generation,
            volume_bits,
            worker: Mutex::new(Some(handle)),
        }))
    }

    pub fn set_volume_linear(&self, gain: f32) {
        let clamped = sanitize_linear_gain(gain);
        self.volume_bits.store(clamped.to_bits(), Ordering::Relaxed);
    }

    pub fn set_paused(&self, paused: bool) {
        self.sink.set_paused(paused);
        let (lock, cvar) = &*self.pump;
        let mut g = lock.lock().unwrap();
        g.paused = paused;
        cvar.notify_all();
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<(), CoreError> {
        self.decoder.seek_ms(position_ms)?;
        self.sink.flush();
        self.position_ms.store(position_ms, Ordering::Relaxed);
        self.seek_generation.store(true, Ordering::Relaxed);
        Ok(())
    }

    pub fn poll_status(&self) -> UsbDirectPlayerStatus {
        let (lock, _) = &*self.pump;
        let g = lock.lock().unwrap();
        let err = g.error.clone().or_else(|| self.sink.last_error());
        UsbDirectPlayerStatus {
            position_ms: self.position_ms.load(Ordering::Relaxed),
            is_finished: g.finished,
            error: err,
        }
    }

    pub fn stop(&self) {
        {
            let (lock, cvar) = &*self.pump;
            let mut g = lock.lock().unwrap();
            g.running = false;
            cvar.notify_all();
        }
        self.sink.close_sink();
        if let Some(handle) = self.worker.lock().unwrap().take() {
            let _ = handle.join();
        }
    }
}

impl Drop for UsbDirectPlayer {
    fn drop(&mut self) {
        self.stop();
    }
}

fn sanitize_linear_gain(gain: f32) -> f32 {
    if gain.is_nan() {
        1.0
    } else {
        gain.clamp(0.0, 1.0)
    }
}

/// Applies a smooth per-frame linear gain ramp to packed little-endian PCM samples.
/// Returns the final gain at the end of the buffer.
///
/// When both `start_gain` and `end_gain` are `1.0` (within `1e-6`), this is a no-op
/// so digital samples remain 100% bit-exact.
fn apply_volume_ramp_pcm(
    buf: &mut [u8],
    target_bits: u32,
    channels: usize,
    start_gain: f32,
    end_gain: f32,
) -> f32 {
    let start = sanitize_linear_gain(start_gain);
    let end = sanitize_linear_gain(end_gain);
    if (start - 1.0).abs() <= 1e-6 && (end - 1.0).abs() <= 1e-6 {
        return 1.0;
    }

    let bytes_per_sample = match target_bits {
        16 => 2,
        24 => 3,
        _ => 4,
    };
    let ch = channels.max(1);
    let frame_bytes = bytes_per_sample * ch;
    let frames = buf.len() / frame_bytes;
    if frames == 0 {
        return end;
    }

    let delta = end - start;
    let inv_frames = 1.0f64 / (frames as f64);

    for f in 0..frames {
        let gain = if delta.abs() <= 1e-7 {
            end as f64
        } else {
            (start as f64) + (delta as f64) * ((f + 1) as f64) * inv_frames
        };
        let frame_start = f * frame_bytes;

        for c in 0..ch {
            let off = frame_start + c * bytes_per_sample;
            match target_bits {
                16 => {
                    let s = i16::from_le_bytes([buf[off], buf[off + 1]]) as f64;
                    let scaled = (s * gain).round().clamp(i16::MIN as f64, i16::MAX as f64) as i16;
                    let b = scaled.to_le_bytes();
                    buf[off] = b[0];
                    buf[off + 1] = b[1];
                }
                24 => {
                    let sign_ext = if (buf[off + 2] & 0x80) != 0 { -1i32 << 24 } else { 0 };
                    let s = ((buf[off] as i32)
                        | ((buf[off + 1] as i32) << 8)
                        | ((buf[off + 2] as i32) << 16)
                        | sign_ext) as f64;
                    let scaled = (s * gain).round().clamp(-8_388_608.0, 8_388_607.0) as i32;
                    let b = scaled.to_le_bytes();
                    buf[off] = b[0];
                    buf[off + 1] = b[1];
                    buf[off + 2] = b[2];
                }
                32 => {
                    let s = i32::from_le_bytes([buf[off], buf[off + 1], buf[off + 2], buf[off + 3]]) as f64;
                    let scaled = (s * gain).round().clamp(i32::MIN as f64, i32::MAX as f64) as i32;
                    let b = scaled.to_le_bytes();
                    buf[off..off + 4].copy_from_slice(&b);
                }
                _ => {
                    let s = f32::from_le_bytes([buf[off], buf[off + 1], buf[off + 2], buf[off + 3]]);
                    let scaled = (s * (gain as f32)).to_le_bytes();
                    buf[off..off + 4].copy_from_slice(&scaled);
                }
            }
        }
    }

    if (end - 1.0).abs() <= 1e-6 {
        1.0
    } else {
        end
    }
}

fn run_feed_loop(
    decoder: Arc<RustAudioDecoder>,
    sink: Arc<UsbDirectAudioSink>,
    target_bits: u32,
    channels: usize,
    pump: Arc<(Mutex<PumpState>, Condvar)>,
    position_ms: Arc<AtomicU64>,
    volume_bits: Arc<AtomicU32>,
) {
    let mut scratch = Vec::with_capacity(FEED_CHUNK_FRAMES as usize * 8);
    let mut current_gain = sanitize_linear_gain(f32::from_bits(volume_bits.load(Ordering::Relaxed)));
    let (lock, cvar) = &*pump;

    loop {
        {
            let mut g = lock.lock().unwrap();
            while g.running && g.paused {
                let (next_g, _) = cvar.wait_timeout(g, Duration::from_millis(50)).unwrap();
                g = next_g;
            }
            if !g.running {
                return;
            }
        }

        match decoder.read_pcm_into(target_bits, FEED_CHUNK_FRAMES, &mut scratch) {
            Ok(0) => {
                // Wait for ring buffer to drain to DAC before signaling track completion
                while sink.buffered_bytes() > 0 && sink.is_healthy() {
                    let g = lock.lock().unwrap();
                    if !g.running {
                        return;
                    }
                    drop(g);
                    thread::sleep(Duration::from_millis(15));
                }
                let mut g = lock.lock().unwrap();
                if g.running {
                    g.finished = true;
                }
                return;
            }
            Ok(_) => {
                let target_gain = sanitize_linear_gain(f32::from_bits(volume_bits.load(Ordering::Relaxed)));
                current_gain = apply_volume_ramp_pcm(
                    &mut scratch,
                    target_bits,
                    channels,
                    current_gain,
                    target_gain,
                );
                if let Err(e) = sink.write_pcm_slice(&scratch) {
                    let mut g = lock.lock().unwrap();
                    if g.running {
                        g.error = Some(e.to_string());
                    }
                    return;
                }
                position_ms.store(decoder.position_ms(), Ordering::Relaxed);
            }
            Err(e) => {
                let mut g = lock.lock().unwrap();
                if g.running {
                    g.error = Some(e.to_string());
                }
                return;
            }
        }
    }
}

#[derive(Clone, Copy)]
struct StreamConfig {
    fd: i32,
    endpoint_address: u8,
    max_packet_size: usize,
    packets_per_sec: u32,
    packets_per_urb: usize,
    sample_rate: u32,
    bytes_per_frame: usize,
}

pub(crate) fn compute_packets_per_sec(interval: u8, is_uac2: bool) -> u32 {
    if is_uac2 {
        let exp = interval.clamp(1, 4) - 1;
        8_000 / (1u32 << exp)
    } else {
        1_000 / u32::from(interval.max(1))
    }
}

pub(crate) fn compute_packets_per_urb(packets_per_sec: u32) -> usize {
    // Target ~4 ms per URB for High-Speed UAC2 microframes (32 packets @ 8000/s)
    // and at least 8 packets per URB for Full-Speed UAC1 (8 ms @ 1000/s).
    (packets_per_sec / 250).clamp(8, MAX_PACKETS_PER_URB as u32) as usize
}

struct PacketSizer {
    sample_rate: u32,
    packets_per_sec: u32,
    bytes_per_frame: usize,
    max_packet_size: usize,
    acc: u32,
}

impl PacketSizer {
    fn new(cfg: &StreamConfig) -> Self {
        Self {
            sample_rate: cfg.sample_rate,
            packets_per_sec: cfg.packets_per_sec.max(1),
            bytes_per_frame: cfg.bytes_per_frame,
            max_packet_size: cfg.max_packet_size,
            acc: 0,
        }
    }

    fn next_packet_bytes(&mut self) -> usize {
        self.acc = self.acc.saturating_add(self.sample_rate);
        let frames = (self.acc / self.packets_per_sec) as usize;
        self.acc %= self.packets_per_sec;
        (frames * self.bytes_per_frame).min(self.max_packet_size)
    }
}

pub(crate) fn drain_ring_into_slice(buf: &mut VecDeque<u8>, dst: &mut [u8]) -> usize {
    let avail = buf.len().min(dst.len());
    if avail == 0 {
        return 0;
    }
    let (front, back) = buf.as_slices();
    let first = avail.min(front.len());
    dst[..first].copy_from_slice(&front[..first]);
    if first < avail {
        let second = avail - first;
        dst[first..avail].copy_from_slice(&back[..second]);
    }
    buf.drain(..avail);
    avail
}

#[cfg(unix)]
fn run_iso_loop(cfg: StreamConfig, shared: Arc<SharedState>) {
    use std::ffi::c_void;
    use std::mem::size_of;

    const USBDEVFS_URB_TYPE_ISO: u8 = 0;
    const USBDEVFS_URB_ISO_ASAP: libc::c_uint = 0x02;

    #[repr(C)]
    #[derive(Clone, Copy)]
    struct UsbdevfsIsoPacketDesc {
        length: libc::c_uint,
        actual_length: libc::c_uint,
        status: libc::c_uint,
    }

    #[repr(C)]
    struct UsbdevfsUrbHeader {
        urb_type: u8,
        endpoint: u8,
        status: libc::c_int,
        flags: libc::c_uint,
        buffer: *mut c_void,
        buffer_length: libc::c_int,
        actual_length: libc::c_int,
        start_frame: libc::c_int,
        number_of_packets: libc::c_int,
        error_count: libc::c_int,
        signr: libc::c_uint,
        usercontext: *mut c_void,
    }

    #[repr(C)]
    struct IsoUrb {
        header: UsbdevfsUrbHeader,
        iso_frame_desc: [UsbdevfsIsoPacketDesc; MAX_PACKETS_PER_URB],
    }

    let ioctl_submit = ((2u32 << 30)
        | ((size_of::<UsbdevfsUrbHeader>() as u32) << 16)
        | ((b'U' as u32) << 8)
        | 10) as libc::c_int;
    let ioctl_discard = (((b'U' as u32) << 8) | 11) as libc::c_int;
    let ioctl_reap_ndelay = ((1u32 << 30)
        | ((size_of::<*mut c_void>() as u32) << 16)
        | ((b'U' as u32) << 8)
        | 13) as libc::c_int;

    struct UrbSlot {
        urb: Box<IsoUrb>,
        data: Vec<u8>,
        in_flight: bool,
    }

    let packets_per_urb = cfg.packets_per_urb.clamp(1, MAX_PACKETS_PER_URB);
    let max_urb_bytes = cfg.max_packet_size * packets_per_urb;
    let mut slots: Vec<UrbSlot> = (0..NUM_URBS)
        .map(|idx| {
            let mut data = vec![0u8; max_urb_bytes];
            let data_ptr = data.as_mut_ptr() as *mut c_void;
            let urb = Box::new(IsoUrb {
                header: UsbdevfsUrbHeader {
                    urb_type: USBDEVFS_URB_TYPE_ISO,
                    endpoint: cfg.endpoint_address,
                    status: 0,
                    flags: USBDEVFS_URB_ISO_ASAP,
                    buffer: data_ptr,
                    buffer_length: 0,
                    actual_length: 0,
                    start_frame: 0,
                    number_of_packets: packets_per_urb as libc::c_int,
                    error_count: 0,
                    signr: 0,
                    usercontext: idx as *mut c_void,
                },
                iso_frame_desc: [UsbdevfsIsoPacketDesc {
                    length: 0,
                    actual_length: 0,
                    status: 0,
                }; MAX_PACKETS_PER_URB],
            });
            UrbSlot {
                urb,
                data,
                in_flight: false,
            }
        })
        .collect();

    // Brief pre-buffer (~24 ms, capped at 40 ms wait) so initial URBs start with real PCM
    let prebuffer_bytes = ((cfg.sample_rate as usize * cfg.bytes_per_frame) / 40)
        .max(cfg.bytes_per_frame * 256);
    {
        let deadline = Instant::now() + Duration::from_millis(40);
        let mut guard = shared.ring.lock().unwrap();
        while guard.running && !guard.paused && guard.buf.len() < prebuffer_bytes {
            let rem = deadline.saturating_duration_since(Instant::now());
            if rem.is_zero() {
                break;
            }
            let (next_g, _) = shared.space_available.wait_timeout(guard, rem).unwrap();
            guard = next_g;
        }
    }

    let mut sizer = PacketSizer::new(&cfg);

    let fill_and_submit = |slot: &mut UrbSlot, sizer: &mut PacketSizer| -> Result<(), String> {
        let mut total_bytes = 0usize;
        for pkt in &mut slot.urb.iso_frame_desc[..packets_per_urb] {
            let len = sizer.next_packet_bytes();
            pkt.length = len as libc::c_uint;
            pkt.actual_length = 0;
            pkt.status = 0;
            total_bytes += len;
        }
        slot.urb.header.buffer_length = total_bytes as libc::c_int;
        slot.urb.header.actual_length = 0;
        slot.urb.header.status = 0;
        slot.urb.header.error_count = 0;

        {
            let mut guard = shared.ring.lock().unwrap();
            if guard.paused || guard.buf.is_empty() {
                slot.data[..total_bytes].fill(0);
            } else {
                let avail = drain_ring_into_slice(&mut guard.buf, &mut slot.data[..total_bytes]);
                if avail < total_bytes {
                    slot.data[avail..total_bytes].fill(0);
                }
                shared.space_available.notify_all();
            }
        }

        let urb_ptr: *mut IsoUrb = &mut *slot.urb;
        let rc = unsafe { libc::ioctl(cfg.fd, ioctl_submit as _, urb_ptr) };
        if rc < 0 {
            let err = std::io::Error::last_os_error();
            return Err(format!("USBDEVFS_SUBMITURB failed: {err}"));
        }
        slot.in_flight = true;
        Ok(())
    };

    // Prime all URBs
    let mut fatal_err: Option<String> = None;
    for slot in &mut slots {
        if let Err(e) = fill_and_submit(slot, &mut sizer) {
            fatal_err = Some(e);
            break;
        }
    }

    if fatal_err.is_none() {
        loop {
            {
                let guard = shared.ring.lock().unwrap();
                if !guard.running {
                    break;
                }
            }

            let mut pfd = libc::pollfd {
                fd: cfg.fd,
                events: libc::POLLOUT,
                revents: 0,
            };
            let poll_rc = unsafe { libc::poll(&mut pfd, 1, 10) };
            if poll_rc < 0 {
                let err = std::io::Error::last_os_error();
                if err.raw_os_error() == Some(libc::EINTR) {
                    continue;
                }
                fatal_err = Some(format!("USB poll failed: {err}"));
                break;
            }
            if (pfd.revents & (libc::POLLERR | libc::POLLHUP | libc::POLLNVAL)) != 0 {
                fatal_err = Some("USB audio device disconnected".to_string());
                break;
            }

            loop {
                let mut reaped: *mut c_void = std::ptr::null_mut();
                let rc = unsafe { libc::ioctl(cfg.fd, ioctl_reap_ndelay as _, &mut reaped) };
                if rc < 0 {
                    let err = std::io::Error::last_os_error();
                    let raw = err.raw_os_error().unwrap_or(0);
                    if raw == libc::EAGAIN || raw == libc::EINTR {
                        break;
                    }
                    fatal_err = Some(format!("USBDEVFS_REAPURBNDELAY failed: {err}"));
                    break;
                }
                if reaped.is_null() {
                    break;
                }
                let urb_ref = unsafe { &*(reaped as *const UsbdevfsUrbHeader) };
                if urb_ref.status == -libc::ENODEV || urb_ref.status == -libc::ESHUTDOWN {
                    fatal_err = Some("USB audio device disconnected".to_string());
                    break;
                }
                let idx = urb_ref.usercontext as usize;
                if idx < slots.len() {
                    slots[idx].in_flight = false;
                    let still_running = shared.ring.lock().unwrap().running;
                    if still_running {
                        if let Err(e) = fill_and_submit(&mut slots[idx], &mut sizer) {
                            fatal_err = Some(e);
                            break;
                        }
                    }
                }
            }

            if fatal_err.is_some() {
                break;
            }
        }
    }

    // Discard & reap all remaining in-flight URBs before freeing slots
    for slot in &mut slots {
        if slot.in_flight {
            let urb_ptr: *mut IsoUrb = &mut *slot.urb;
            unsafe {
                libc::ioctl(cfg.fd, ioctl_discard as _, urb_ptr);
            }
        }
    }
    for _ in 0..NUM_URBS {
        let mut reaped: *mut c_void = std::ptr::null_mut();
        let rc = unsafe { libc::ioctl(cfg.fd, ioctl_reap_ndelay as _, &mut reaped) };
        if rc < 0 || reaped.is_null() {
            break;
        }
    }

    if let Some(err) = fatal_err {
        let mut guard = shared.ring.lock().unwrap();
        guard.error = Some(err);
        guard.running = false;
        shared.space_available.notify_all();
    }
}

#[cfg(not(unix))]
fn run_iso_loop(_cfg: StreamConfig, shared: Arc<SharedState>) {
    let mut guard = shared.ring.lock().unwrap();
    guard.error = Some("usbdevfs is only supported on Android/Linux".to_string());
    guard.running = false;
    shared.space_available.notify_all();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn packet_sizer_44100_1ms_accumulates_exactly() {
        let packets_per_sec = compute_packets_per_sec(1, false);
        let cfg = StreamConfig {
            fd: 1,
            endpoint_address: 0x01,
            max_packet_size: 512,
            packets_per_sec,
            packets_per_urb: compute_packets_per_urb(packets_per_sec),
            sample_rate: 44_100,
            bytes_per_frame: 6, // 24-bit stereo
        };
        assert_eq!(cfg.packets_per_sec, 1_000);
        assert_eq!(cfg.packets_per_urb, 8);
        let mut sizer = PacketSizer::new(&cfg);
        let total: usize = (0..1_000).map(|_| sizer.next_packet_bytes()).sum();
        assert_eq!(total, 44_100 * 6);
    }

    #[test]
    fn packet_sizer_uac2_microframe_accumulates_exactly() {
        let packets_per_sec = compute_packets_per_sec(1, true);
        let cfg = StreamConfig {
            fd: 1,
            endpoint_address: 0x01,
            max_packet_size: 1024,
            packets_per_sec, // 8000 microframes/s
            packets_per_urb: compute_packets_per_urb(packets_per_sec),
            sample_rate: 176_400,
            bytes_per_frame: 8, // 32-bit stereo
        };
        assert_eq!(cfg.packets_per_sec, 8_000);
        assert_eq!(cfg.packets_per_urb, 32);
        let mut sizer = PacketSizer::new(&cfg);
        let total: usize = (0..8_000).map(|_| sizer.next_packet_bytes()).sum();
        assert_eq!(total, 176_400 * 8);
    }

    #[test]
    fn write_pcm_returns_error_when_sink_stalls() {
        let shared = Arc::new(SharedState {
            ring: Mutex::new(RingState {
                buf: VecDeque::from(vec![0u8; 16]),
                capacity: 16,
                paused: false,
                running: true,
                error: None,
            }),
            space_available: Condvar::new(),
        });
        let sink = UsbDirectAudioSink {
            shared,
            worker: Mutex::new(None),
        };
        let res = sink.write_pcm_slice_with_stall_timeout(&[1u8; 32], Duration::from_millis(60));
        assert!(res.is_err());
        assert!(!sink.is_healthy());
    }

    #[test]
    fn packets_per_urb_scales_with_uac_interval() {
        assert_eq!(compute_packets_per_urb(compute_packets_per_sec(1, true)), 32);
        assert_eq!(compute_packets_per_urb(compute_packets_per_sec(2, true)), 16);
        assert_eq!(compute_packets_per_urb(compute_packets_per_sec(4, true)), 8);
        assert_eq!(compute_packets_per_urb(compute_packets_per_sec(1, false)), 8);
    }

    #[test]
    fn drain_ring_into_slice_handles_wrapped_vecdeque() {
        let mut ring = VecDeque::with_capacity(8);
        ring.extend([1u8, 2, 3, 4, 5, 6]);
        ring.drain(..4); // advance head
        ring.extend([7u8, 8, 9, 10]); // wraps around internal buffer

        let mut dst = [0u8; 4];
        let copied = drain_ring_into_slice(&mut ring, &mut dst);
        assert_eq!(copied, 4);
        assert_eq!(dst, [5, 6, 7, 8]);
        assert_eq!(ring.len(), 2);
        assert_eq!(ring.pop_front(), Some(9));
        assert_eq!(ring.pop_front(), Some(10));
    }

    #[test]
    fn volume_ramp_unity_is_bit_exact() {
        let orig16 = [0x34u8, 0x12, 0xCD, 0xAB];
        let mut buf16 = orig16;
        assert_eq!(apply_volume_ramp_pcm(&mut buf16, 16, 2, 1.0, 1.0), 1.0);
        assert_eq!(buf16, orig16);

        let orig24 = [0x01u8, 0x02, 0x7F, 0xFF, 0xFF, 0x80];
        let mut buf24 = orig24;
        assert_eq!(apply_volume_ramp_pcm(&mut buf24, 24, 2, 1.0, 1.0), 1.0);
        assert_eq!(buf24, orig24);

        let orig32 = [0x11u8, 0x22, 0x33, 0x44, 0xAA, 0xBB, 0xCC, 0xDD];
        let mut buf32 = orig32;
        assert_eq!(apply_volume_ramp_pcm(&mut buf32, 32, 2, 1.0, 1.0), 1.0);
        assert_eq!(buf32, orig32);
    }

    #[test]
    fn volume_ramp_24bit_stereo_attenuates_smoothly() {
        // 4 stereo frames of +1_000_000 (0x0F4240)
        let sample = 1_000_000i32.to_le_bytes();
        let mut buf = Vec::new();
        for _ in 0..8 {
            buf.extend_from_slice(&sample[0..3]);
        }

        let end = apply_volume_ramp_pcm(&mut buf, 24, 2, 1.0, 0.5);
        assert!((end - 0.5).abs() < 1e-6);

        let read24 = |idx: usize| -> i32 {
            let off = idx * 3;
            let sign = if (buf[off + 2] & 0x80) != 0 { -1i32 << 24 } else { 0 };
            (buf[off] as i32) | ((buf[off + 1] as i32) << 8) | ((buf[off + 2] as i32) << 16) | sign
        };

        // Frame 0: gain = 0.875 -> ~875_000, L == R
        assert_eq!(read24(0), read24(1));
        assert!((read24(0) - 875_000).abs() <= 1);
        // Frame 3: gain = 0.5 -> ~500_000, L == R
        assert_eq!(read24(6), read24(7));
        assert!((read24(6) - 500_000).abs() <= 1);
        // Strictly decreasing across frames
        assert!(read24(0) > read24(2) && read24(2) > read24(4) && read24(4) > read24(6));
    }

    #[test]
    fn volume_ramp_zero_mutes_samples() {
        let mut buf = vec![0x00u8, 0x40, 0x00, 0xC0]; // +16384, -16384 in 16-bit
        assert_eq!(apply_volume_ramp_pcm(&mut buf, 16, 2, 0.0, 0.0), 0.0);
        assert!(buf.iter().all(|&b| b == 0));
    }
}
