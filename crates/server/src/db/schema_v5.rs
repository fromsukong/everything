pub const SCHEMA_V5: &str = r#"
CREATE TABLE IF NOT EXISTS money_notifications (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  external_id TEXT NOT NULL,
  package TEXT NOT NULL,
  posted_at TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  received_at TEXT NOT NULL,
  deleted_at TEXT,
  UNIQUE (device_id, external_id)
);

CREATE INDEX IF NOT EXISTS idx_money_notifications_posted
  ON money_notifications (posted_at, id)
  WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS money_statements (
  id TEXT PRIMARY KEY,
  sha256 TEXT NOT NULL UNIQUE,
  filename TEXT NOT NULL,
  source_package TEXT,
  page_count INTEGER NOT NULL CHECK (page_count >= 1),
  text TEXT NOT NULL,
  received_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_money_statements_received
  ON money_statements (received_at, id)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 5 {
        super::schema_v4::apply_step(conn, SCHEMA_V5, 5)?;
    }
    Ok(())
}
