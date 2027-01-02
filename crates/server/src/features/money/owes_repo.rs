use crate::error::AppError;
use everything_domain::{MoneyOwe, OweKind};
use rusqlite::{Connection, params};

pub fn list_active_owes(
    conn: &Connection,
    contact_id: Option<&str>,
) -> Result<Vec<MoneyOwe>, AppError> {
    let map_row = |r: &rusqlite::Row<'_>| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, i64>(3)?,
            r.get::<_, Option<String>>(4)?,
            r.get::<_, String>(5)?,
            r.get::<_, Option<String>>(6)?,
            r.get::<_, Option<String>>(7)?,
        ))
    };
    let raw = if let Some(cid) = contact_id {
        let mut stmt = conn.prepare_cached(
            "SELECT id, contact_id, kind, amount_satang, tx_id, occurred_on, note, space
             FROM money_owes
             WHERE deleted_at IS NULL AND contact_id = ?1
             ORDER BY occurred_on DESC, created_at DESC, id ASC",
        )?;
        stmt.query_map(params![cid], map_row)?
            .collect::<Result<Vec<_>, _>>()?
    } else {
        let mut stmt = conn.prepare_cached(
            "SELECT id, contact_id, kind, amount_satang, tx_id, occurred_on, note, space
             FROM money_owes
             WHERE deleted_at IS NULL
             ORDER BY occurred_on DESC, created_at DESC, id ASC",
        )?;
        stmt.query_map([], map_row)?
            .collect::<Result<Vec<_>, _>>()?
    };
    let mut out = Vec::with_capacity(raw.len());
    for (id, contact_id, kind_raw, amount_satang, tx_id, occurred_on, note, space) in raw {
        if let Some(kind) = OweKind::parse(&kind_raw) {
            out.push(MoneyOwe {
                id,
                contact_id,
                kind,
                amount_satang,
                tx_id,
                occurred_on,
                note,
                space,
            });
        }
    }
    Ok(out)
}

pub fn upsert_owe(conn: &Connection, owe: &MoneyOwe, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO money_owes (
           id, contact_id, kind, amount_satang, tx_id, occurred_on, note, space,
           created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?9, NULL)
         ON CONFLICT (id) DO UPDATE SET
           contact_id = excluded.contact_id,
           kind = excluded.kind,
           amount_satang = excluded.amount_satang,
           tx_id = excluded.tx_id,
           occurred_on = excluded.occurred_on,
           note = excluded.note,
           space = excluded.space,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![
            owe.id,
            owe.contact_id,
            owe.kind.as_str(),
            owe.amount_satang,
            owe.tx_id,
            owe.occurred_on,
            owe.note,
            owe.space,
            now_iso
        ],
    )?;
    Ok(())
}

pub fn soft_delete_owe(conn: &Connection, id: &str, now_iso: &str) -> Result<bool, AppError> {
    let changed = conn.execute(
        "UPDATE money_owes SET deleted_at = ?2, updated_at = ?2
         WHERE id = ?1 AND deleted_at IS NULL",
        params![id, now_iso],
    )?;
    Ok(changed > 0)
}
