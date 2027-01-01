pub mod api;
pub mod config;

pub use api::{ApiError, EverythingClient};
pub use config::{
    ClientConfig, ConfigError, PartialConfig, default_config_path, load_config, load_config_from,
    load_partial_config, load_partial_config_from, redact_token, save_config_token,
    save_config_token_to, save_config_url, save_config_url_to, validate_base_url, validate_token,
};
pub use everything_domain::{ActivitySpan, DaemonStatus, SpanAggregator};
use std::io::{BufRead, BufReader, Read, Write};
use std::os::unix::net::UnixStream;
use std::path::{Path, PathBuf};
use std::time::Duration;

pub const MAX_IPC_LINE_BYTES: u64 = 64 * 1024;
pub const IPC_IO_TIMEOUT: Duration = Duration::from_secs(5);

#[derive(Debug, thiserror::Error)]
pub enum ClientError {
    #[error("neither XDG_RUNTIME_DIR, XDG_DATA_HOME, nor HOME is set")]
    NoRuntimeDir,
    #[error("daemon response exceeded {limit} bytes")]
    ResponseTooLarge { limit: u64 },
    #[error("daemon socket error at {path}: {source}")]
    SocketIo {
        path: PathBuf,
        #[source]
        source: std::io::Error,
    },
    #[error("invalid daemon JSON response: {0}")]
    Json(#[from] serde_json::Error),
}

fn non_empty_env_path(key: &str) -> Option<PathBuf> {
    std::env::var_os(key)
        .filter(|val| !val.is_empty())
        .map(PathBuf::from)
}

pub fn default_data_dir() -> Result<PathBuf, ClientError> {
    if let Some(data_home) = non_empty_env_path("XDG_DATA_HOME") {
        return Ok(data_home.join("everything"));
    }
    if let Some(home) = non_empty_env_path("HOME") {
        return Ok(home.join(".local/share/everything"));
    }
    Err(ClientError::NoRuntimeDir)
}

pub fn default_socket_path() -> Result<PathBuf, ClientError> {
    if let Some(custom) = non_empty_env_path("EVERYTHING_SOCKET") {
        return Ok(custom);
    }
    if let Some(runtime_dir) = non_empty_env_path("XDG_RUNTIME_DIR") {
        return Ok(runtime_dir.join("everything/daemon.sock"));
    }
    Ok(default_data_dir()?.join("daemon.sock"))
}

pub fn query_daemon_raw(socket_path: &Path, command: &str) -> Result<String, ClientError> {
    let map_io = |source| ClientError::SocketIo {
        path: socket_path.to_path_buf(),
        source,
    };
    let mut stream = UnixStream::connect(socket_path).map_err(map_io)?;
    stream
        .set_read_timeout(Some(IPC_IO_TIMEOUT))
        .map_err(map_io)?;
    stream
        .set_write_timeout(Some(IPC_IO_TIMEOUT))
        .map_err(map_io)?;
    stream
        .write_all(format!("{command}\n").as_bytes())
        .map_err(map_io)?;
    let mut line = String::new();
    let mut reader = BufReader::new(stream.take(MAX_IPC_LINE_BYTES + 1));
    let bytes = reader.read_line(&mut line).map_err(map_io)?;
    if u64::try_from(bytes).unwrap_or(u64::MAX) > MAX_IPC_LINE_BYTES {
        return Err(ClientError::ResponseTooLarge {
            limit: MAX_IPC_LINE_BYTES,
        });
    }
    Ok(line.trim().to_string())
}

pub fn query_daemon_status(socket_path: &Path) -> Result<DaemonStatus, ClientError> {
    let line = query_daemon_raw(socket_path, "status")?;
    let status: DaemonStatus = serde_json::from_str(&line)?;
    Ok(status)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn span_aggregator_collapses_consecutive_ticks_and_skips_idle() {
        let mut agg = SpanAggregator::new("workstation", 300);
        agg.record_tick(1000, Some("code"), 10);
        agg.record_tick(1010, Some("code"), 10);
        agg.record_tick(1020, Some("code"), 10);
        agg.record_tick(1030, None, 10);
        agg.record_tick(1040, None, 10);
        agg.record_tick(1050, Some("firefox"), 10);
        agg.close_current(1080);

        let batch = agg.drain_batch(10);
        assert_eq!(batch.len(), 2);
        assert_eq!(batch[0].duration_sec, 30);
        assert_eq!(batch[1].duration_sec, 30);
        assert_ne!(batch[0].idempotency_key, batch[1].idempotency_key);
    }

    #[test]
    fn daemon_status_serializes_camel_case_round_trip() -> Result<(), Box<dyn std::error::Error>> {
        let status = DaemonStatus {
            online: true,
            last_synced_at: Some("2027-01-01T15:00:00Z".into()),
            pending_outbox: 2,
            active_block: Some("twin.band".into()),
            active_block_minutes: Some(42),
            sleep_last_night_minutes: Some(429),
            due_tasks_count: 3,
        };

        let value = serde_json::to_value(&status)?;
        let obj = value
            .as_object()
            .ok_or("expected DaemonStatus to serialize as JSON object")?;
        for key in [
            "online",
            "lastSyncedAt",
            "pendingOutbox",
            "activeBlock",
            "activeBlockMinutes",
            "sleepLastNightMinutes",
            "dueTasksCount",
        ] {
            assert!(obj.contains_key(key), "missing camelCase key: {key}");
        }
        assert!(!obj.contains_key("pending_outbox"));
        assert!(!obj.contains_key("due_tasks_count"));

        let encoded = serde_json::to_string(&status)?;
        let decoded: DaemonStatus = serde_json::from_str(&encoded)?;
        assert_eq!(decoded, status);
        Ok(())
    }
}
