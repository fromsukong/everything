pub const SCHEMA_V19: &str = r#"
CREATE TABLE IF NOT EXISTS profile (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  birth_date TEXT,
  updated_at TEXT NOT NULL
);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 19 {
        super::schema_v4::apply_step(conn, SCHEMA_V19, 19)?;
    }
    Ok(())
}
