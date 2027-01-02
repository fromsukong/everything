//! Rebuilds `body_metrics` without its table-wide UNIQUE (device, metric, time).
//! That rule also covered soft-deleted rows, so a Health Connect edit (new record
//! id, same timestamp) was refused. Synced rows are identified by
//! (device_id, external_id); the timestamp only identifies live rows without one.

pub const SCHEMA_V13: &str = r#"
CREATE TABLE IF NOT EXISTS body_metrics (
  id TEXT PRIMARY KEY, device_id TEXT NOT NULL, metric TEXT NOT NULL,
  value_num REAL NOT NULL, unit TEXT NOT NULL, measured_at TEXT NOT NULL,
  source TEXT NOT NULL, external_id TEXT, deleted_at TEXT
);

CREATE TABLE body_metrics_v13 (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  metric TEXT NOT NULL,
  value_num REAL NOT NULL,
  unit TEXT NOT NULL,
  measured_at TEXT NOT NULL,
  source TEXT NOT NULL,
  external_id TEXT,
  deleted_at TEXT
);

INSERT INTO body_metrics_v13 (
  id, device_id, metric, value_num, unit, measured_at, source, external_id, deleted_at
)
SELECT id, device_id, metric, value_num, unit, measured_at, source, external_id, deleted_at
FROM body_metrics
ORDER BY rowid;

DROP TABLE body_metrics;
ALTER TABLE body_metrics_v13 RENAME TO body_metrics;

CREATE INDEX IF NOT EXISTS idx_body_metrics_metric_time ON body_metrics (metric, measured_at);
CREATE UNIQUE INDEX IF NOT EXISTS idx_body_metrics_device_external
  ON body_metrics (device_id, external_id)
  WHERE external_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS idx_body_metrics_device_time
  ON body_metrics (device_id, metric, measured_at)
  WHERE external_id IS NULL AND deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 13 {
        super::schema_v4::apply_step(conn, SCHEMA_V13, 13)?;
    }
    Ok(())
}
