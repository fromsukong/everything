// v11 (activity events) lands from another branch and must be applied before this step.
pub const SCHEMA_V12: &str = r#"
CREATE TABLE IF NOT EXISTS holdings (
  id TEXT PRIMARY KEY,
  asset TEXT NOT NULL,
  quantity TEXT NOT NULL,
  place TEXT NOT NULL,
  as_of TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 12 {
        super::schema_v4::apply_step(conn, SCHEMA_V12, 12)?;
    }
    Ok(())
}
