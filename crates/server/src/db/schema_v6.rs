pub const SCHEMA_V6: &str = r#"
ALTER TABLE tasks ADD COLUMN planned_date TEXT;
ALTER TABLE tasks ADD COLUMN planned_time TEXT;
ALTER TABLE tasks ADD COLUMN notify INTEGER NOT NULL DEFAULT 1 CHECK (notify IN (0, 1));
ALTER TABLE tasks ADD COLUMN repeat_rule TEXT CHECK (repeat_rule IS NULL OR repeat_rule IN ('daily', 'weekly', 'monthly'));
ALTER TABLE tasks ADD COLUMN repeat_anchor_day INTEGER CHECK (repeat_anchor_day IS NULL OR repeat_anchor_day BETWEEN 1 AND 31);

CREATE TABLE IF NOT EXISTS task_items (
  id TEXT PRIMARY KEY,
  task_id TEXT NOT NULL REFERENCES tasks (id),
  title TEXT NOT NULL,
  position INTEGER NOT NULL,
  done_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_task_items_task
  ON task_items (task_id, position, created_at)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 6 {
        super::schema_v4::apply_step(conn, SCHEMA_V6, 6)?;
    }
    Ok(())
}
