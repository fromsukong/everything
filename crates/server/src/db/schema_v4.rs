pub const SCHEMA_V4: &str = r#"
CREATE TABLE IF NOT EXISTS sleep_sessions (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  external_id TEXT NOT NULL,
  start_iso TEXT NOT NULL,
  end_iso TEXT NOT NULL,
  awake_minutes INTEGER NOT NULL DEFAULT 0 CHECK (awake_minutes >= 0),
  deep_minutes INTEGER CHECK (deep_minutes IS NULL OR deep_minutes >= 0),
  rem_minutes INTEGER CHECK (rem_minutes IS NULL OR rem_minutes >= 0),
  source TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  CHECK (end_iso > start_iso),
  UNIQUE (device_id, external_id)
);

INSERT OR IGNORE INTO sleep_sessions (
  id, device_id, external_id, start_iso, end_iso,
  awake_minutes, deep_minutes, rem_minutes, source, updated_at, deleted_at
)
SELECT
  id, device_id, 'legacy:' || id, start_iso, end_iso,
  0, deep_minutes, rem_minutes, source, updated_at, NULL
FROM sleep_nights;

CREATE INDEX IF NOT EXISTS idx_sleep_sessions_end ON sleep_sessions (end_iso) WHERE deleted_at IS NULL;

ALTER TABLE body_metrics ADD COLUMN external_id TEXT;
ALTER TABLE body_metrics ADD COLUMN deleted_at TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_body_metrics_device_external
  ON body_metrics (device_id, external_id)
  WHERE external_id IS NOT NULL;

ALTER TABLE tasks ADD COLUMN external_snapshot TEXT;
"#;

pub(super) fn apply_step(
    conn: &rusqlite::Connection,
    sql: &str,
    version: i64,
) -> Result<(), rusqlite::Error> {
    let tx = conn.unchecked_transaction()?;
    tx.execute_batch(sql)?;
    tx.execute_batch(&format!("PRAGMA user_version = {version};"))?;
    tx.commit()
}

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 4 {
        apply_step(conn, SCHEMA_V4, 4)?;
    }
    Ok(())
}
