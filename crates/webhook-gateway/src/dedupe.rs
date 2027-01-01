use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use std::fs;
use std::path::Path;
use std::sync::{Arc, Mutex};
use thiserror::Error;

const SCHEMA_SQL: &str = "
PRAGMA journal_mode = WAL; PRAGMA synchronous = NORMAL; PRAGMA busy_timeout = 5000;
CREATE TABLE IF NOT EXISTS webhook_dedupe (provider TEXT NOT NULL, delivery_id TEXT NOT NULL, received_at INTEGER NOT NULL, PRIMARY KEY (provider, delivery_id));
CREATE INDEX IF NOT EXISTS idx_webhook_dedupe_received_at ON webhook_dedupe (received_at);
CREATE TABLE IF NOT EXISTS google_msg_seq (channel_id TEXT PRIMARY KEY, last_msg_num INTEGER NOT NULL, updated_at INTEGER NOT NULL);
";

#[derive(Debug, Error)]
pub enum DedupeError {
    #[error("sqlite error: {0}")]
    Sqlite(#[from] rusqlite::Error),
    #[error("io error: {0}")]
    Io(#[from] std::io::Error),
    #[error("dedupe lock poisoned")]
    LockPoisoned,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GoogleSeqOutcome {
    Accepted { previous_msg_num: Option<i64> },
    Stale,
    Duplicate,
}

#[derive(Debug, Clone)]
pub struct DedupeStore {
    conn: Arc<Mutex<Connection>>,
}

impl DedupeStore {
    pub fn open(path: &Path) -> Result<Self, DedupeError> {
        if let Some(parent) = path.parent()
            && !parent.as_os_str().is_empty()
        {
            fs::create_dir_all(parent)?;
        }
        create_private_db_file(path)?;
        let store = Self::from_conn(Connection::open(path)?)?;
        tighten_sqlite_perms(path)?;
        Ok(store)
    }

    pub fn open_in_memory() -> Result<Self, DedupeError> {
        Self::from_conn(Connection::open_in_memory()?)
    }

    fn from_conn(conn: Connection) -> Result<Self, DedupeError> {
        conn.execute_batch(SCHEMA_SQL)?;
        Ok(Self {
            conn: Arc::new(Mutex::new(conn)),
        })
    }

    pub fn record_delivery(
        &self,
        provider: &str,
        delivery_id: &str,
        now_epoch_secs: i64,
    ) -> Result<bool, DedupeError> {
        let conn = self.conn.lock().map_err(|_| DedupeError::LockPoisoned)?;
        let changed = conn.execute(
            "INSERT OR IGNORE INTO webhook_dedupe (provider, delivery_id, received_at) VALUES (?1, ?2, ?3)",
            params![provider, delivery_id, now_epoch_secs],
        )?;
        Ok(changed == 1)
    }

    pub fn remove_delivery(&self, provider: &str, delivery_id: &str) -> Result<(), DedupeError> {
        let conn = self.conn.lock().map_err(|_| DedupeError::LockPoisoned)?;
        conn.execute(
            "DELETE FROM webhook_dedupe WHERE provider = ?1 AND delivery_id = ?2",
            params![provider, delivery_id],
        )?;
        Ok(())
    }

    pub fn record_google_message(
        &self,
        channel_id: &str,
        msg_num: i64,
        delivery_id: &str,
        now_epoch_secs: i64,
    ) -> Result<GoogleSeqOutcome, DedupeError> {
        let mut conn = self.conn.lock().map_err(|_| DedupeError::LockPoisoned)?;
        let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
        let previous: Option<i64> = tx
            .query_row(
                "SELECT last_msg_num FROM google_msg_seq WHERE channel_id = ?1",
                params![channel_id],
                |row| row.get(0),
            )
            .optional()?;
        if previous.is_some_and(|last| msg_num <= last) {
            return Ok(GoogleSeqOutcome::Stale);
        }
        let changed = tx.execute(
            "INSERT OR IGNORE INTO webhook_dedupe (provider, delivery_id, received_at) VALUES ('google-calendar', ?1, ?2)",
            params![delivery_id, now_epoch_secs],
        )?;
        if changed == 0 {
            return Ok(GoogleSeqOutcome::Duplicate);
        }
        tx.execute(
            "INSERT INTO google_msg_seq (channel_id, last_msg_num, updated_at) VALUES (?1, ?2, ?3)
             ON CONFLICT(channel_id) DO UPDATE SET last_msg_num = excluded.last_msg_num, updated_at = excluded.updated_at",
            params![channel_id, msg_num, now_epoch_secs],
        )?;
        tx.commit()?;
        Ok(GoogleSeqOutcome::Accepted {
            previous_msg_num: previous,
        })
    }

    pub fn release_google_message(
        &self,
        channel_id: &str,
        msg_num: i64,
        previous_msg_num: Option<i64>,
        delivery_id: &str,
    ) -> Result<(), DedupeError> {
        let mut conn = self.conn.lock().map_err(|_| DedupeError::LockPoisoned)?;
        let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
        tx.execute(
            "DELETE FROM webhook_dedupe WHERE provider = 'google-calendar' AND delivery_id = ?1",
            params![delivery_id],
        )?;
        match previous_msg_num {
            Some(prev) => tx.execute(
                "UPDATE google_msg_seq SET last_msg_num = ?2 WHERE channel_id = ?1 AND last_msg_num = ?3",
                params![channel_id, prev, msg_num],
            )?,
            None => tx.execute(
                "DELETE FROM google_msg_seq WHERE channel_id = ?1 AND last_msg_num = ?2",
                params![channel_id, msg_num],
            )?,
        };
        tx.commit()?;
        Ok(())
    }

    pub fn cleanup_expired(&self, cutoff_epoch_secs: i64) -> Result<usize, DedupeError> {
        let conn = self.conn.lock().map_err(|_| DedupeError::LockPoisoned)?;
        Ok(conn.execute(
            "DELETE FROM webhook_dedupe WHERE received_at < ?1",
            params![cutoff_epoch_secs],
        )?)
    }
}

#[cfg(unix)]
fn create_private_db_file(path: &Path) -> Result<(), std::io::Error> {
    use std::os::unix::fs::{OpenOptionsExt, PermissionsExt};
    fs::OpenOptions::new()
        .create(true)
        .append(true)
        .mode(0o600)
        .open(path)?;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))
}

#[cfg(unix)]
fn tighten_sqlite_perms(path: &Path) -> Result<(), std::io::Error> {
    use std::os::unix::fs::PermissionsExt;
    for suffix in ["", "-wal", "-shm"] {
        let mut os = path.as_os_str().to_os_string();
        os.push(suffix);
        let p = Path::new(&os);
        if p.exists() {
            fs::set_permissions(p, fs::Permissions::from_mode(0o600))?;
        }
    }
    Ok(())
}

#[cfg(not(unix))]
fn create_private_db_file(_path: &Path) -> Result<(), std::io::Error> {
    Ok(())
}

#[cfg(not(unix))]
fn tighten_sqlite_perms(_path: &Path) -> Result<(), std::io::Error> {
    Ok(())
}
