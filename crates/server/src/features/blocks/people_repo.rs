use crate::error::AppError;
use everything_domain::BlockPerson;
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::{HashMap, HashSet};

pub(super) fn ensure_contacts_exist(
    conn: &Connection,
    contact_ids: &[String],
) -> Result<(), AppError> {
    let mut stmt =
        conn.prepare_cached("SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1")?;
    for cid in contact_ids {
        if stmt
            .query_row(params![cid], |r| r.get::<_, i64>(0))
            .optional()?
            .is_none()
        {
            return Err(AppError::BadRequest("contactId does not exist".to_string()));
        }
    }
    Ok(())
}

pub(super) fn load_people_map(
    conn: &Connection,
) -> Result<HashMap<String, Vec<BlockPerson>>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT bp.block_id, bp.contact_id, c.display_name
         FROM plan_block_people bp
         INNER JOIN contacts c ON c.id = bp.contact_id AND c.deleted_at IS NULL
         WHERE bp.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, bp.contact_id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            BlockPerson {
                contact_id: r.get(1)?,
                name: r.get(2)?,
            },
        ))
    })?;
    let mut map: HashMap<String, Vec<BlockPerson>> = HashMap::new();
    for row in rows {
        let (block_id, person) = row?;
        map.entry(block_id).or_default().push(person);
    }
    Ok(map)
}

pub(super) fn load_block_people(
    conn: &Connection,
    block_id: &str,
) -> Result<Vec<BlockPerson>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT bp.contact_id, c.display_name
         FROM plan_block_people bp
         INNER JOIN contacts c ON c.id = bp.contact_id AND c.deleted_at IS NULL
         WHERE bp.block_id = ?1 AND bp.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, bp.contact_id ASC",
    )?;
    let rows = stmt.query_map(params![block_id], |r| {
        Ok(BlockPerson {
            contact_id: r.get(0)?,
            name: r.get(1)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub(super) fn load_block_contact_ids(
    conn: &Connection,
    block_id: &str,
) -> Result<Vec<String>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT contact_id FROM plan_block_people
         WHERE block_id = ?1 AND deleted_at IS NULL ORDER BY contact_id ASC",
    )?;
    let rows = stmt.query_map(params![block_id], |r| r.get::<_, String>(0))?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub(super) fn replace_block_people(
    conn: &Connection,
    block_id: &str,
    desired: &[String],
    now_iso: &str,
) -> Result<Vec<BlockPerson>, AppError> {
    ensure_contacts_exist(conn, desired)?;
    let current = load_block_contact_ids(conn, block_id)?;
    let wanted: HashSet<&str> = desired.iter().map(String::as_str).collect();
    for cid in current {
        if !wanted.contains(cid.as_str()) {
            conn.execute(
                "UPDATE plan_block_people SET deleted_at = ?1, updated_at = ?1
                 WHERE block_id = ?2 AND contact_id = ?3 AND deleted_at IS NULL",
                params![now_iso, block_id, cid],
            )?;
        }
    }
    let mut upsert = conn.prepare_cached(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?3, NULL)
         ON CONFLICT (block_id, contact_id) DO UPDATE SET
           updated_at = excluded.updated_at,
           deleted_at = NULL",
    )?;
    for cid in desired {
        upsert.execute(params![block_id, cid, now_iso])?;
    }
    drop(upsert);
    load_block_people(conn, block_id)
}
