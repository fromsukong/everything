use crate::error::AppError;
use everything_domain::Holding;
use rusqlite::{Connection, OptionalExtension, params};

pub fn list_active(conn: &Connection) -> Result<Vec<Holding>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, asset, quantity, place, as_of FROM holdings
         WHERE deleted_at IS NULL
         ORDER BY asset ASC, place ASC, id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(Holding {
            id: r.get(0)?,
            asset: r.get(1)?,
            quantity: r.get(2)?,
            place: r.get(3)?,
            as_of: r.get(4)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

/// Inserts or replaces by client id, and brings a removed id back. Sending the same
/// holding again changes nothing, `updated_at` included.
pub fn upsert(conn: &Connection, holding: &Holding, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO holdings (id, asset, quantity, place, as_of, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, NULL)
         ON CONFLICT (id) DO UPDATE SET
           asset = excluded.asset,
           quantity = excluded.quantity,
           place = excluded.place,
           as_of = excluded.as_of,
           updated_at = excluded.updated_at,
           deleted_at = NULL
         WHERE holdings.deleted_at IS NOT NULL
            OR holdings.asset IS NOT excluded.asset
            OR holdings.quantity IS NOT excluded.quantity
            OR holdings.place IS NOT excluded.place
            OR holdings.as_of IS NOT excluded.as_of",
        params![
            holding.id,
            holding.asset,
            holding.quantity,
            holding.place,
            holding.as_of,
            now_iso
        ],
    )?;
    Ok(())
}

/// Soft-deletes. Returns `false` only when the id was never stored.
pub fn soft_remove(conn: &mut Connection, id: &str, now_iso: &str) -> Result<bool, AppError> {
    let tx = conn.transaction()?;
    let found: Option<i64> = tx
        .query_row("SELECT 1 FROM holdings WHERE id = ?1", params![id], |r| {
            r.get(0)
        })
        .optional()?;
    tx.execute(
        "UPDATE holdings SET deleted_at = ?1, updated_at = ?1
         WHERE id = ?2 AND deleted_at IS NULL",
        params![now_iso, id],
    )?;
    tx.commit()?;
    Ok(found.is_some())
}
