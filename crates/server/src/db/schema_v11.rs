pub const SCHEMA_V11: &str = r#"
CREATE TABLE IF NOT EXISTS activity_events (
  device_id TEXT NOT NULL,
  id TEXT NOT NULL,
  kind TEXT NOT NULL,
  occurred_at TEXT NOT NULL,
  occurred_ms INTEGER NOT NULL,
  data_json TEXT NOT NULL,
  received_at TEXT NOT NULL,
  PRIMARY KEY (device_id, id)
);

CREATE INDEX IF NOT EXISTS idx_activity_events_kind_ms
  ON activity_events (kind, occurred_ms);

CREATE INDEX IF NOT EXISTS idx_activity_events_ms
  ON activity_events (occurred_ms);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 11 {
        super::schema_v4::apply_step(conn, SCHEMA_V11, 11)?;
    }
    Ok(())
}
