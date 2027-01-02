use crate::error::AppError;
use rusqlite::{Connection, OptionalExtension, params};

pub fn get_birth_date(conn: &Connection) -> Result<Option<String>, AppError> {
    let row: Option<Option<String>> = conn
        .query_row("SELECT birth_date FROM profile WHERE id = 1", [], |r| {
            r.get(0)
        })
        .optional()?;
    Ok(row.flatten())
}

pub fn upsert_birth_date(
    conn: &mut Connection,
    birth_date: Option<&str>,
    now_iso: &str,
) -> Result<(), AppError> {
    let tx = conn.transaction()?;
    tx.execute(
        "INSERT INTO profile (id, birth_date, updated_at)
         VALUES (1, ?1, ?2)
         ON CONFLICT(id) DO UPDATE SET
           birth_date = excluded.birth_date,
           updated_at = excluded.updated_at",
        params![birth_date, now_iso],
    )?;
    tx.commit()?;
    Ok(())
}
