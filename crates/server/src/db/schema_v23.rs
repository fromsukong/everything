use rusqlite::Connection;

fn table_columns(conn: &Connection, table: &str) -> Result<Vec<String>, rusqlite::Error> {
    let mut stmt = conn.prepare(&format!("PRAGMA table_info({table});"))?;
    let rows = stmt.query_map([], |r| r.get::<_, String>(1))?;
    rows.collect()
}

pub fn apply_if_needed(conn: &Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 23 {
        let tx = conn.unchecked_transaction()?;
        let cols = table_columns(&tx, "profile")?;
        if !cols.is_empty() && !cols.iter().any(|c| c == "purpose") {
            tx.execute_batch("ALTER TABLE profile ADD COLUMN purpose TEXT;")?;
        }
        tx.execute_batch("PRAGMA user_version = 23;")?;
        tx.commit()?;
    }
    Ok(())
}
