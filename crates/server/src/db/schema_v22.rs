use rusqlite::Connection;

const PROFILE_COLUMNS: [(&str, &str); 4] = [
    ("name", "TEXT"),
    ("phone", "TEXT"),
    ("email", "TEXT"),
    ("location", "TEXT"),
];

const PLACE_TABLES: &str = r#"
CREATE TABLE IF NOT EXISTS places (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  maps_url TEXT,
  lat REAL,
  lng REAL,
  note TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE TABLE IF NOT EXISTS place_residents (
  place_id TEXT NOT NULL REFERENCES places(id),
  contact_id TEXT NOT NULL REFERENCES contacts(id),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  PRIMARY KEY (place_id, contact_id)
);

CREATE INDEX IF NOT EXISTS idx_place_residents_contact
  ON place_residents (contact_id)
  WHERE deleted_at IS NULL;
"#;

const ROUTINES_TABLE: &str = r#"
CREATE TABLE IF NOT EXISTS routines (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  color TEXT NOT NULL CHECK (length(color) = 7),
  days_json TEXT NOT NULL,
  start_time TEXT NOT NULL,
  end_time TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_routines_active
  ON routines (start_time, id)
  WHERE deleted_at IS NULL;
"#;

const IMAGE_TABLES: &str = r#"
CREATE TABLE IF NOT EXISTS para_images (
  para_item_id TEXT PRIMARY KEY REFERENCES para_items(id),
  mime TEXT NOT NULL CHECK (mime IN ('image/jpeg', 'image/png', 'image/webp')),
  bytes BLOB NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE TABLE IF NOT EXISTS profile_photo (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  mime TEXT NOT NULL CHECK (mime IN ('image/jpeg', 'image/png', 'image/webp')),
  bytes BLOB NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);
"#;

fn table_columns(conn: &Connection, table: &str) -> Result<Vec<String>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!("PRAGMA table_info({table});"))?;
    let rows = stmt.query_map([], |r| r.get::<_, String>(1))?;
    rows.collect()
}

fn add_column_if_missing(
    conn: &Connection,
    table: &str,
    cols: &[String],
    name: &str,
    definition: &str,
) -> Result<(), rusqlite::Error> {
    if !cols.iter().any(|c| c == name) {
        conn.execute_batch(&format!(
            "ALTER TABLE {table} ADD COLUMN {name} {definition};"
        ))?;
    }
    Ok(())
}

fn apply_plan_blocks(conn: &Connection) -> Result<(), rusqlite::Error> {
    let cols = table_columns(conn, "plan_blocks")?;
    if cols.is_empty() {
        return Ok(());
    }
    add_column_if_missing(conn, "plan_blocks", &cols, "repeat_until", "TEXT")?;
    add_column_if_missing(
        conn,
        "plan_blocks",
        &cols,
        "place_id",
        "TEXT REFERENCES places(id)",
    )?;
    Ok(())
}

fn apply_para_items(conn: &Connection) -> Result<(), rusqlite::Error> {
    let cols = table_columns(conn, "para_items")?;
    if cols.is_empty() {
        return Ok(());
    }
    add_column_if_missing(conn, "para_items", &cols, "color", "TEXT")?;
    Ok(())
}

fn apply_profile(conn: &Connection) -> Result<(), rusqlite::Error> {
    let cols = table_columns(conn, "profile")?;
    if cols.is_empty() {
        return Ok(());
    }
    for (name, definition) in PROFILE_COLUMNS {
        add_column_if_missing(conn, "profile", &cols, name, definition)?;
    }
    Ok(())
}

pub fn apply_if_needed(conn: &Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 22 {
        let tx = conn.unchecked_transaction()?;
        tx.execute_batch(ROUTINES_TABLE)?;
        tx.execute_batch(PLACE_TABLES)?;
        apply_plan_blocks(&tx)?;
        apply_para_items(&tx)?;
        apply_profile(&tx)?;
        tx.execute_batch(IMAGE_TABLES)?;
        tx.execute_batch("PRAGMA user_version = 22;")?;
        tx.commit()?;
    }
    Ok(())
}
