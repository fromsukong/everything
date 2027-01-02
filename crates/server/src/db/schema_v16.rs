pub const SCHEMA_V16: &str = r#"
CREATE TABLE IF NOT EXISTS goals (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  note TEXT,
  area_id TEXT,
  start_date TEXT NOT NULL,
  target_date TEXT,
  measure_kind TEXT NOT NULL CHECK (measure_kind IN ('none', 'weight', 'save', 'spend', 'habit')),
  measure_params TEXT NOT NULL,
  steps TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('active', 'done', 'dropped')),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_goals_active
  ON goals (status, created_at, id)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 16 {
        super::schema_v4::apply_step(conn, SCHEMA_V16, 16)?;
    }
    Ok(())
}
