use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

const WAIT_SLICE: Duration = Duration::from_millis(50);
const STALL_TIMEOUT: Duration = Duration::from_secs(30);

struct ProgressiveState {
    bytes_written: u64,
    content_length: Option<u64>,
    complete: bool,
    failed: bool,
    cancelled: bool,
}

#[derive(uniffi::Object)]
pub struct ProgressiveStreamControl {
    state: Mutex<ProgressiveState>,
    changed: Condvar,
}

#[uniffi::export]
impl ProgressiveStreamControl {
    #[uniffi::constructor]
    pub fn new(content_length: Option<u64>) -> Arc<Self> {
        Arc::new(Self {
            state: Mutex::new(ProgressiveState {
                bytes_written: 0,
                content_length,
                complete: false,
                failed: false,
                cancelled: false,
            }),
            changed: Condvar::new(),
        })
    }

    pub fn notify_progress(&self, bytes_written: u64) {
        let mut g = self.state.lock().unwrap();
        if bytes_written > g.bytes_written {
            g.bytes_written = bytes_written;
            self.changed.notify_all();
        }
    }

    pub fn mark_complete(&self, total_bytes: u64) {
        let mut g = self.state.lock().unwrap();
        g.bytes_written = g.bytes_written.max(total_bytes);
        if g.content_length.is_none() {
            g.content_length = Some(g.bytes_written);
        }
        g.complete = true;
        self.changed.notify_all();
    }

    pub fn mark_failed(&self) {
        let mut g = self.state.lock().unwrap();
        g.failed = true;
        self.changed.notify_all();
    }

    pub fn cancel(&self) {
        let mut g = self.state.lock().unwrap();
        g.cancelled = true;
        self.changed.notify_all();
    }
}

impl ProgressiveStreamControl {
    pub(crate) fn content_length(&self) -> Option<u64> {
        self.state.lock().unwrap().content_length
    }
}

/// A `Read + Seek + Send + Sync` wrapper around a growing cache file that blocks
/// cleanly until `ProgressiveStreamControl` reports more bytes, completion, or cancellation.
pub(crate) struct ProgressiveFile {
    file: File,
    pos: u64,
    control: Arc<ProgressiveStreamControl>,
}

impl ProgressiveFile {
    pub(crate) fn new(file: File, control: Arc<ProgressiveStreamControl>) -> Self {
        Self {
            file,
            pos: 0,
            control,
        }
    }

    fn wait_for_bytes_or_eof(&self, target_pos: u64) -> io::Result<Option<u64>> {
        let mut g = self.control.state.lock().unwrap();
        let mut last_bytes = g.bytes_written;
        let mut last_progress = Instant::now();

        loop {
            if g.cancelled {
                return Err(io::Error::new(
                    io::ErrorKind::BrokenPipe,
                    "progressive stream cancelled",
                ));
            }
            if g.failed {
                return Err(io::Error::new(
                    io::ErrorKind::BrokenPipe,
                    "progressive stream failed",
                ));
            }
            if g.bytes_written > target_pos {
                return Ok(Some(g.bytes_written));
            }
            if g.complete {
                return Ok(None);
            }
            if g.bytes_written != last_bytes {
                last_bytes = g.bytes_written;
                last_progress = Instant::now();
            } else if last_progress.elapsed() >= STALL_TIMEOUT {
                return Err(io::Error::new(
                    io::ErrorKind::TimedOut,
                    "progressive stream stalled waiting for data",
                ));
            }

            let (next_g, _) = self.control.changed.wait_timeout(g, WAIT_SLICE).unwrap();
            g = next_g;
        }
    }

    fn resolve_end_len(&self) -> io::Result<u64> {
        let mut g = self.control.state.lock().unwrap();
        let mut last_bytes = g.bytes_written;
        let mut last_progress = Instant::now();

        loop {
            if g.cancelled {
                return Err(io::Error::new(
                    io::ErrorKind::BrokenPipe,
                    "progressive stream cancelled",
                ));
            }
            if g.failed {
                return Err(io::Error::new(
                    io::ErrorKind::BrokenPipe,
                    "progressive stream failed",
                ));
            }
            if let Some(len) = g.content_length {
                return Ok(len);
            }
            if g.complete {
                return Ok(g.bytes_written);
            }
            if g.bytes_written != last_bytes {
                last_bytes = g.bytes_written;
                last_progress = Instant::now();
            } else if last_progress.elapsed() >= STALL_TIMEOUT {
                return Err(io::Error::new(
                    io::ErrorKind::TimedOut,
                    "progressive stream stalled resolving length",
                ));
            }

            let (next_g, _) = self.control.changed.wait_timeout(g, WAIT_SLICE).unwrap();
            g = next_g;
        }
    }
}

impl Read for ProgressiveFile {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }

        loop {
            let Some(avail_end) = self.wait_for_bytes_or_eof(self.pos)? else {
                return Ok(0);
            };
            let max_read = usize::try_from(avail_end - self.pos).unwrap_or(usize::MAX);
            let to_read = buf.len().min(max_read);
            if to_read == 0 {
                continue;
            }
            self.file.seek(SeekFrom::Start(self.pos))?;
            let n = self.file.read(&mut buf[..to_read])?;
            if n == 0 {
                // Writer updated counter just before OS page visibility; yield briefly and retry.
                std::thread::yield_now();
                continue;
            }
            self.pos += n as u64;
            return Ok(n);
        }
    }
}

impl Seek for ProgressiveFile {
    fn seek(&mut self, style: SeekFrom) -> io::Result<u64> {
        let target: u64 = match style {
            SeekFrom::Start(offset) => offset,
            SeekFrom::Current(delta) => {
                let next = i128::from(self.pos) + i128::from(delta);
                if next < 0 {
                    return Err(io::Error::new(
                        io::ErrorKind::InvalidInput,
                        "invalid seek to a negative position",
                    ));
                }
                u64::try_from(next).map_err(|_| {
                    io::Error::new(io::ErrorKind::InvalidInput, "seek position overflow")
                })?
            }
            SeekFrom::End(delta) => {
                let len = self.resolve_end_len()?;
                let next = i128::from(len) + i128::from(delta);
                if next < 0 {
                    return Err(io::Error::new(
                        io::ErrorKind::InvalidInput,
                        "invalid seek to a negative position",
                    ));
                }
                u64::try_from(next).map_err(|_| {
                    io::Error::new(io::ErrorKind::InvalidInput, "seek position overflow")
                })?
            }
        };
        self.file.seek(SeekFrom::Start(target))?;
        self.pos = target;
        Ok(target)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::thread;

    #[test]
    fn progressive_reader_waits_for_chunks_and_reads_to_eof() {
        let tmp_path = std::env::temp_dir().join(format!(
            "sonder_prog_test_{}_{}.bin",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));

        let mut writer = File::create(&tmp_path).unwrap();
        let reader_file = File::open(&tmp_path).unwrap();
        let ctrl = ProgressiveStreamControl::new(Some(1024));
        let ctrl_writer = Arc::clone(&ctrl);

        let handle = thread::spawn(move || {
            let mut pf = ProgressiveFile::new(reader_file, ctrl);
            let mut all = Vec::new();
            pf.read_to_end(&mut all).unwrap();
            all
        });

        let part1 = vec![0xAAu8; 512];
        writer.write_all(&part1).unwrap();
        writer.flush().unwrap();
        ctrl_writer.notify_progress(512);

        thread::sleep(Duration::from_millis(20));

        let part2 = vec![0xBBu8; 512];
        writer.write_all(&part2).unwrap();
        writer.flush().unwrap();
        ctrl_writer.mark_complete(1024);

        let result = handle.join().unwrap();
        let _ = std::fs::remove_file(&tmp_path);

        assert_eq!(result.len(), 1024);
        assert!(result[..512].iter().all(|&b| b == 0xAA));
        assert!(result[512..].iter().all(|&b| b == 0xBB));
    }

    #[test]
    fn progressive_reader_unblocks_on_cancel() {
        let tmp_path = std::env::temp_dir().join(format!(
            "sonder_prog_cancel_{}_{}.bin",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));

        File::create(&tmp_path).unwrap();
        let reader_file = File::open(&tmp_path).unwrap();
        let ctrl = ProgressiveStreamControl::new(Some(4096));
        let ctrl_clone = Arc::clone(&ctrl);

        let handle = thread::spawn(move || {
            let mut pf = ProgressiveFile::new(reader_file, ctrl);
            let mut buf = [0u8; 64];
            pf.read(&mut buf)
        });

        thread::sleep(Duration::from_millis(20));
        ctrl_clone.cancel();

        let res = handle.join().unwrap();
        let _ = std::fs::remove_file(&tmp_path);
        assert!(res.is_err());
        assert_eq!(res.unwrap_err().kind(), io::ErrorKind::BrokenPipe);
    }

    #[test]
    fn progressive_reader_seek_end_uses_content_length() {
        let tmp_path = std::env::temp_dir().join(format!(
            "sonder_prog_seek_{}_{}.bin",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));

        File::create(&tmp_path).unwrap();
        let reader_file = File::open(&tmp_path).unwrap();
        let ctrl = ProgressiveStreamControl::new(Some(8192));
        let mut pf = ProgressiveFile::new(reader_file, ctrl);

        let end_pos = pf.seek(SeekFrom::End(0)).unwrap();
        assert_eq!(end_pos, 8192);
        let back_pos = pf.seek(SeekFrom::End(-128)).unwrap();
        assert_eq!(back_pos, 8064);

        let _ = std::fs::remove_file(&tmp_path);
    }
}
