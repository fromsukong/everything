use everything_client::{DaemonStatus, IPC_IO_TIMEOUT, MAX_IPC_LINE_BYTES, default_socket_path};
use std::fs;
use std::io::{BufRead, BufReader, Read, Write};
use std::os::unix::fs::{FileTypeExt, PermissionsExt};
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::Path;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::thread;

const MAX_CONCURRENT_CLIENTS: usize = 32;

struct ClientGuard(Arc<AtomicUsize>);

impl Drop for ClientGuard {
    fn drop(&mut self) {
        self.0.fetch_sub(1, Ordering::AcqRel);
    }
}

fn handle_client(mut stream: UnixStream, status: &DaemonStatus) -> std::io::Result<()> {
    stream.set_read_timeout(Some(IPC_IO_TIMEOUT))?;
    stream.set_write_timeout(Some(IPC_IO_TIMEOUT))?;

    let mut line = String::new();
    let mut reader = BufReader::new(stream.try_clone()?.take(MAX_IPC_LINE_BYTES + 1));
    let bytes = reader.read_line(&mut line)?;
    if bytes == 0 {
        return Ok(());
    }
    if u64::try_from(bytes).unwrap_or(u64::MAX) > MAX_IPC_LINE_BYTES {
        stream.write_all(b"{\"error\":\"request too large\"}\n")?;
        return Ok(());
    }

    match line.trim() {
        "status" | "ping" => {
            let payload = serde_json::to_string(status)
                .map_err(|err| std::io::Error::new(std::io::ErrorKind::InvalidData, err))?;
            stream.write_all(payload.as_bytes())?;
            stream.write_all(b"\n")?;
        }
        _ => {
            stream.write_all(b"{\"error\":\"unknown command\"}\n")?;
        }
    }
    Ok(())
}

fn bind_socket(path: &Path) -> std::io::Result<UnixListener> {
    if let Some(parent) = path.parent().filter(|p| !p.as_os_str().is_empty()) {
        fs::create_dir_all(parent)?;
        fs::set_permissions(parent, fs::Permissions::from_mode(0o700))?;
    }
    match fs::symlink_metadata(path) {
        Ok(meta) => {
            if !meta.file_type().is_socket() {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::AlreadyExists,
                    format!("refusing to remove non-socket path {}", path.display()),
                ));
            }
            match UnixStream::connect(path) {
                Ok(_) => {
                    return Err(std::io::Error::new(
                        std::io::ErrorKind::AddrInUse,
                        format!("daemon already running on {}", path.display()),
                    ));
                }
                Err(err) if err.kind() == std::io::ErrorKind::ConnectionRefused => {
                    match fs::remove_file(path) {
                        Ok(()) => {}
                        Err(rm_err) if rm_err.kind() == std::io::ErrorKind::NotFound => {}
                        Err(rm_err) => return Err(rm_err),
                    }
                }
                Err(err) if err.kind() == std::io::ErrorKind::NotFound => {}
                Err(err) => return Err(err),
            }
        }
        Err(err) if err.kind() == std::io::ErrorKind::NotFound => {}
        Err(err) => return Err(err),
    }
    let listener = UnixListener::bind(path)?;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))?;
    Ok(listener)
}

fn main() -> std::io::Result<()> {
    let socket_path = default_socket_path().map_err(std::io::Error::other)?;
    let listener = bind_socket(&socket_path)?;
    eprintln!(
        "everythingd listening on {} (no local read cache; always connects to server)",
        socket_path.display()
    );

    let status = Arc::new(DaemonStatus::idle());
    let active_clients = Arc::new(AtomicUsize::new(0));
    for incoming in listener.incoming() {
        match incoming {
            Ok(stream) => {
                if active_clients
                    .fetch_update(Ordering::AcqRel, Ordering::Acquire, |count| {
                        (count < MAX_CONCURRENT_CLIENTS).then_some(count + 1)
                    })
                    .is_err()
                {
                    eprintln!(
                        "everythingd client rejected: max concurrent clients ({MAX_CONCURRENT_CLIENTS}) reached"
                    );
                    drop(stream);
                    continue;
                }
                let status = Arc::clone(&status);
                let active = Arc::clone(&active_clients);
                let spawn_res = thread::Builder::new()
                    .name("everythingd-client".into())
                    .spawn(move || {
                        let _guard = ClientGuard(active);
                        if let Err(err) = handle_client(stream, &status) {
                            eprintln!("everythingd client error: {err}");
                        }
                    });
                if let Err(err) = spawn_res {
                    active_clients.fetch_sub(1, Ordering::AcqRel);
                    eprintln!("everythingd thread spawn error: {err}");
                }
            }
            Err(err) => eprintln!("everythingd accept error: {err}"),
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use everything_client::query_daemon_status;
    use std::path::PathBuf;
    use std::sync::atomic::AtomicU64;
    use std::time::{SystemTime, UNIX_EPOCH};

    static TEST_NONCE: AtomicU64 = AtomicU64::new(0);

    fn unique_test_dir(label: &str) -> PathBuf {
        let nonce = TEST_NONCE.fetch_add(1, Ordering::Relaxed);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_or(0, |d| d.as_nanos());
        std::env::temp_dir().join(format!(
            "everythingd-test-{label}-{}-{nanos}-{nonce}",
            std::process::id()
        ))
    }

    #[test]
    fn socket_serves_status_json() -> Result<(), Box<dyn std::error::Error>> {
        let dir = unique_test_dir("status");
        let sock = dir.join("daemon.sock");
        let listener = bind_socket(&sock)?;
        assert_eq!(fs::metadata(&dir)?.permissions().mode() & 0o777, 0o700);
        assert_eq!(fs::metadata(&sock)?.permissions().mode() & 0o777, 0o600);

        let expected = DaemonStatus {
            online: true,
            last_synced_at: None,
            pending_outbox: 1,
            active_block: Some("Everything".into()),
            active_block_minutes: Some(15),
            sleep_last_night_minutes: Some(480),
            due_tasks_count: 2,
        };
        let server_status = expected.clone();

        let server = thread::spawn(move || -> Result<(), std::io::Error> {
            let (stream, _) = listener.accept()?;
            handle_client(stream, &server_status)
        });

        let actual = query_daemon_status(&sock)?;
        server
            .join()
            .map_err(|_| std::io::Error::other("server thread panicked"))??;
        let _ = fs::remove_dir_all(&dir);

        assert_eq!(actual, expected);
        Ok(())
    }

    #[test]
    fn bind_socket_refuses_live_listener() -> Result<(), Box<dyn std::error::Error>> {
        let dir = unique_test_dir("live-guard");
        let sock = dir.join("daemon.sock");
        let listener = bind_socket(&sock)?;

        let err = match bind_socket(&sock) {
            Ok(_) => {
                let _ = fs::remove_dir_all(&dir);
                return Err("expected second bind_socket to fail on live listener".into());
            }
            Err(err) => err,
        };
        assert_eq!(err.kind(), std::io::ErrorKind::AddrInUse);

        // Original listener must still be intact; drain the probe connection from bind_socket.
        let status = DaemonStatus::idle();
        let server = thread::spawn(move || -> Result<(), std::io::Error> {
            let (probe, _) = listener.accept()?;
            handle_client(probe, &status)?;
            let (stream, _) = listener.accept()?;
            handle_client(stream, &status)
        });
        let actual = query_daemon_status(&sock)?;
        server
            .join()
            .map_err(|_| std::io::Error::other("server thread panicked"))??;
        let _ = fs::remove_dir_all(&dir);

        assert_eq!(actual, DaemonStatus::idle());
        Ok(())
    }
}
