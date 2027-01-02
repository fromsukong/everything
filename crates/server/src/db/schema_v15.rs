pub const SCHEMA_V15: &str = r#"
CREATE TABLE IF NOT EXISTS habits (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('nfc', 'workout', 'sleep', 'steps')),
  params TEXT NOT NULL,
  per_week INTEGER NOT NULL CHECK (per_week BETWEEN 1 AND 7),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_habits_active
  ON habits (created_at, id)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 15 {
        super::schema_v4::apply_step(conn, SCHEMA_V15, 15)?;
    }
    Ok(())
}
