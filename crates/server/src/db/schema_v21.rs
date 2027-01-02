use rusqlite::Connection;

const CONTACT_COLUMNS: [(&str, &str); 4] = [
    ("relationship", "TEXT"),
    ("how_met", "TEXT"),
    ("first_met_on", "TEXT"),
    ("birthday", "TEXT"),
];

const GOALS_NEW_TABLE: &str = r#"
CREATE TABLE goals_v21 (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  note TEXT,
  area_id TEXT,
  start_date TEXT NOT NULL,
  target_date TEXT,
  measure_kind TEXT NOT NULL CHECK (measure_kind IN ('none', 'weight', 'save', 'spend', 'habit', 'career')),
  measure_params TEXT NOT NULL,
  steps TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('active', 'done', 'dropped')),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);
"#;

const GOALS_COLS: &str = "id, title, note, area_id, start_date, target_date, measure_kind, \
    measure_params, steps, status, created_at, updated_at, deleted_at";

fn table_columns(conn: &Connection, table: &str) -> Result<Vec<String>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!("PRAGMA table_info({table});"))?;
    let rows = stmt.query_map([], |r| r.get::<_, String>(1))?;
    rows.collect()
}

fn apply_contacts(conn: &Connection) -> Result<(), rusqlite::Error> {
    let cols = table_columns(conn, "contacts")?;
    if cols.is_empty() {
        return Ok(());
    }
    for (name, definition) in CONTACT_COLUMNS {
        if !cols.iter().any(|c| c == name) {
            conn.execute_batch(&format!(
                "ALTER TABLE contacts ADD COLUMN {name} {definition};"
            ))?;
        }
    }
    Ok(())
}

fn apply_goals(conn: &Connection) -> Result<(), rusqlite::Error> {
    let cols = table_columns(conn, "goals")?;
    if cols.is_empty() {
        return Ok(());
    }
    conn.execute_batch(&format!(
        "DROP INDEX IF EXISTS idx_goals_active;
         DROP TABLE IF EXISTS goals_v21;
         {GOALS_NEW_TABLE}
         INSERT INTO goals_v21 ({GOALS_COLS})
           SELECT {GOALS_COLS} FROM goals;
         DROP TABLE goals;
         ALTER TABLE goals_v21 RENAME TO goals;
         CREATE INDEX IF NOT EXISTS idx_goals_active
           ON goals (status, created_at, id)
           WHERE deleted_at IS NULL;"
    ))
}

pub fn apply_if_needed(conn: &Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 21 {
        let tx = conn.unchecked_transaction()?;
        apply_contacts(&tx)?;
        tx.execute_batch(
            "CREATE TABLE IF NOT EXISTS contact_photos (
               contact_id TEXT PRIMARY KEY REFERENCES contacts(id),
               mime TEXT NOT NULL CHECK (mime IN ('image/jpeg', 'image/png', 'image/webp')),
               bytes BLOB NOT NULL,
               updated_at TEXT NOT NULL,
               deleted_at TEXT
             );

             CREATE TABLE IF NOT EXISTS plan_block_people (
               block_id TEXT NOT NULL REFERENCES plan_blocks(id),
               contact_id TEXT NOT NULL REFERENCES contacts(id),
               created_at TEXT NOT NULL,
               updated_at TEXT NOT NULL,
               deleted_at TEXT,
               PRIMARY KEY (block_id, contact_id)
             );

             CREATE INDEX IF NOT EXISTS idx_plan_block_people_contact
               ON plan_block_people (contact_id)
               WHERE deleted_at IS NULL;",
        )?;
        apply_goals(&tx)?;
        tx.execute_batch("PRAGMA user_version = 21;")?;
        tx.commit()?;
    }
    Ok(())
}
