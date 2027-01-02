use rusqlite::Connection;

fn table_columns(conn: &Connection, table: &str) -> Result<Vec<String>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!("PRAGMA table_info({table});"))?;
    let rows = stmt.query_map([], |r| r.get::<_, String>(1))?;
    rows.collect()
}

pub fn apply_if_needed(conn: &Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 20 {
        let tx = conn.unchecked_transaction()?;
        let cols = table_columns(&tx, "para_items")?;
        if !cols.is_empty() {
            if !cols.iter().any(|c| c == "start_date") {
                tx.execute_batch("ALTER TABLE para_items ADD COLUMN start_date TEXT;")?;
            }
            if !cols.iter().any(|c| c == "target_date") {
                tx.execute_batch("ALTER TABLE para_items ADD COLUMN target_date TEXT;")?;
            }
        }
        tx.execute_batch("PRAGMA user_version = 20;")?;
        tx.commit()?;
    }
    Ok(())
}
