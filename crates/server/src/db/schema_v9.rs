pub const SCHEMA_V9: &str = r#"
CREATE TABLE IF NOT EXISTS device_calendars (
  device_id TEXT NOT NULL,
  calendar_id INTEGER NOT NULL,
  name TEXT NOT NULL,
  color_hex TEXT NOT NULL,
  access_level INTEGER NOT NULL,
  owner_key TEXT NOT NULL,
  account_type TEXT NOT NULL,
  space_id TEXT,
  is_key INTEGER NOT NULL DEFAULT 0 CHECK (is_key IN (0, 1)),
  window_from TEXT NOT NULL,
  window_to TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  PRIMARY KEY (device_id, calendar_id)
);

CREATE TABLE IF NOT EXISTS device_calendar_events (
  device_id TEXT NOT NULL,
  calendar_id INTEGER NOT NULL,
  event_id INTEGER NOT NULL,
  begin_ms INTEGER NOT NULL,
  end_ms INTEGER NOT NULL,
  title TEXT NOT NULL,
  all_day INTEGER NOT NULL DEFAULT 0 CHECK (all_day IN (0, 1)),
  start_iso TEXT NOT NULL,
  end_iso TEXT NOT NULL,
  start_date TEXT,
  end_date TEXT,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  CHECK (end_ms > begin_ms),
  PRIMARY KEY (device_id, calendar_id, event_id, begin_ms, end_ms)
);

CREATE INDEX IF NOT EXISTS idx_device_cal_events_window
  ON device_calendar_events (begin_ms, end_ms)
  WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_device_cal_events_device
  ON device_calendar_events (device_id, begin_ms, end_ms);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 9 {
        super::schema_v4::apply_step(conn, SCHEMA_V9, 9)?;
    }
    Ok(())
}
