use std::collections::VecDeque;
use std::sync::{Arc, Condvar, Mutex};
use std::thread::{self, JoinHandle};
use std::time::Duration;

use crate::CoreError;

const PACKETS_PER_URB: usize = 8;
const NUM_URBS: usize = 6;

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
        // ~150 ms ring buffer capacity, aligned to frame size
        let raw_cap = ((sample_rate as usize * bytes_per_frame) / 7).max(bytes_per_frame * 256);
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
            sample_rate,
            bytes_per_frame,
        };

        let shared_clone = Arc::clone(&shared);
        let handle = thread::Builder::new()
            .name("sonder-usb-iso".to_string())
            .spawn(move || {
                run_iso_loop(cfg, shared_clone);
            })
            .map_err(|e| CoreError::Io(format!("Failed to spawn USB audio thread: {e}")))?;

        Ok(Arc::new(Self {
            shared,
            worker: Mutex::new(Some(handle)),
        }))
    }

    pub fn write_pcm(&self, data: Vec<u8>) -> Result<(), CoreError> {
        self.write_pcm_with_stall_timeout(data, Duration::from_secs(2))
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
    fn write_pcm_with_stall_timeout(
        &self,
        data: Vec<u8>,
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
}

impl Drop for UsbDirectAudioSink {
    fn drop(&mut self) {
        self.close_sink();
    }
}

#[derive(Clone, Copy)]
struct StreamConfig {
    fd: i32,
    endpoint_address: u8,
    max_packet_size: usize,
    packets_per_sec: u32,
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
        iso_frame_desc: [UsbdevfsIsoPacketDesc; PACKETS_PER_URB],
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

    let max_urb_bytes = cfg.max_packet_size * PACKETS_PER_URB;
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
                    number_of_packets: PACKETS_PER_URB as libc::c_int,
                    error_count: 0,
                    signr: 0,
                    usercontext: idx as *mut c_void,
                },
                iso_frame_desc: [UsbdevfsIsoPacketDesc {
                    length: 0,
                    actual_length: 0,
                    status: 0,
                }; PACKETS_PER_URB],
            });
            UrbSlot {
                urb,
                data,
                in_flight: false,
            }
        })
        .collect();

    let mut sizer = PacketSizer::new(&cfg);

    let fill_and_submit = |slot: &mut UrbSlot, sizer: &mut PacketSizer| -> Result<(), String> {
        let mut total_bytes = 0usize;
        for pkt in &mut slot.urb.iso_frame_desc {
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
                let avail = guard.buf.len().min(total_bytes);
                for b in &mut slot.data[..avail] {
                    *b = guard.buf.pop_front().unwrap_or(0);
                }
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
            let poll_rc = unsafe { libc::poll(&mut pfd, 1, 25) };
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
        let cfg = StreamConfig {
            fd: 1,
            endpoint_address: 0x01,
            max_packet_size: 512,
            packets_per_sec: compute_packets_per_sec(1, false),
            sample_rate: 44_100,
            bytes_per_frame: 6, // 24-bit stereo
        };
        assert_eq!(cfg.packets_per_sec, 1_000);
        let mut sizer = PacketSizer::new(&cfg);
        let total: usize = (0..1_000).map(|_| sizer.next_packet_bytes()).sum();
        assert_eq!(total, 44_100 * 6);
    }

    #[test]
    fn packet_sizer_uac2_microframe_accumulates_exactly() {
        let cfg = StreamConfig {
            fd: 1,
            endpoint_address: 0x01,
            max_packet_size: 1024,
            packets_per_sec: compute_packets_per_sec(1, true), // 8000 microframes/s
            sample_rate: 176_400,
            bytes_per_frame: 8, // 32-bit stereo
        };
        assert_eq!(cfg.packets_per_sec, 8_000);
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
        let res = sink.write_pcm_with_stall_timeout(vec![1u8; 32], Duration::from_millis(60));
        assert!(res.is_err());
        assert!(!sink.is_healthy());
    }
}
