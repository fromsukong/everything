pub const SCHEMA_V17: &str = r#"
CREATE TABLE IF NOT EXISTS calendar_event_people (
  calendar_key TEXT NOT NULL,
  event_id INTEGER NOT NULL,
  begin_ms INTEGER NOT NULL,
  contact_id TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  PRIMARY KEY (calendar_key, event_id, begin_ms, contact_id)
);

CREATE INDEX IF NOT EXISTS idx_cal_event_people_event
  ON calendar_event_people (calendar_key, event_id)
  WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS calendar_event_requests (
  id TEXT PRIMARY KEY,
  calendar_key TEXT NOT NULL,
  title TEXT NOT NULL,
  date TEXT NOT NULL,
  start_time TEXT NOT NULL,
  duration_minutes INTEGER NOT NULL,
  repeat TEXT,
  contact_ids TEXT NOT NULL DEFAULT '[]',
  status TEXT NOT NULL CHECK (status IN ('pending', 'created', 'failed', 'cancelled')),
  event_id INTEGER,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_cal_event_requests_status
  ON calendar_event_requests (status, date, start_time)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 17 {
        super::schema_v4::apply_step(conn, SCHEMA_V17, 17)?;
    }
    Ok(())
}
