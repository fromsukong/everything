pub const SCHEMA_V7: &str = r#"
ALTER TABLE plan_blocks ADD COLUMN repeat_rule TEXT CHECK (repeat_rule IS NULL OR repeat_rule IN ('daily', 'weekdays', 'weekly'));

CREATE TABLE IF NOT EXISTS plan_block_skips (
  block_id TEXT NOT NULL REFERENCES plan_blocks(id),
  date TEXT NOT NULL,
  created_at TEXT NOT NULL,
  PRIMARY KEY (block_id, date)
);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 7 {
        super::schema_v4::apply_step(conn, SCHEMA_V7, 7)?;
    }
    Ok(())
}
