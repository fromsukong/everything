use crate::error::AppError;
use crate::features::places::dto::PlaceResident;
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::{HashMap, HashSet};

pub(super) fn load_residents_map(
    conn: &Connection,
) -> Result<HashMap<String, Vec<PlaceResident>>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT pr.place_id, pr.contact_id, c.display_name
         FROM place_residents pr
         INNER JOIN contacts c ON c.id = pr.contact_id AND c.deleted_at IS NULL
         WHERE pr.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, pr.contact_id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            PlaceResident {
                contact_id: r.get(1)?,
                name: r.get(2)?,
            },
        ))
    })?;
    let mut map: HashMap<String, Vec<PlaceResident>> = HashMap::new();
    for row in rows {
        let (place_id, resident) = row?;
        map.entry(place_id).or_default().push(resident);
    }
    Ok(map)
}

pub(super) fn load_place_residents(
    conn: &Connection,
    place_id: &str,
) -> Result<Vec<PlaceResident>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT pr.contact_id, c.display_name
         FROM place_residents pr
         INNER JOIN contacts c ON c.id = pr.contact_id AND c.deleted_at IS NULL
         WHERE pr.place_id = ?1 AND pr.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, pr.contact_id ASC",
    )?;
    let rows = stmt.query_map(params![place_id], |r| {
        Ok(PlaceResident {
            contact_id: r.get(0)?,
            name: r.get(1)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

fn ensure_contacts_exist(conn: &Connection, contact_ids: &[String]) -> Result<(), AppError> {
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

pub(super) fn replace_residents(
    conn: &Connection,
    place_id: &str,
    desired: &[String],
    now_iso: &str,
) -> Result<Vec<PlaceResident>, AppError> {
    ensure_contacts_exist(conn, desired)?;
    let mut stmt = conn.prepare_cached(
        "SELECT contact_id FROM place_residents WHERE place_id = ?1 AND deleted_at IS NULL",
    )?;
    let current = stmt
        .query_map(params![place_id], |r| r.get::<_, String>(0))?
        .collect::<Result<Vec<_>, _>>()?;
    drop(stmt);
    let wanted: HashSet<&str> = desired.iter().map(String::as_str).collect();
    for cid in current {
        if !wanted.contains(cid.as_str()) {
            conn.execute(
                "UPDATE place_residents SET deleted_at = ?1, updated_at = ?1
                 WHERE place_id = ?2 AND contact_id = ?3 AND deleted_at IS NULL",
                params![now_iso, place_id, cid],
            )?;
        }
    }
    let mut upsert = conn.prepare_cached(
        "INSERT INTO place_residents (place_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?3, NULL)
         ON CONFLICT (place_id, contact_id) DO UPDATE SET
           updated_at = excluded.updated_at,
           deleted_at = NULL",
    )?;
    for cid in desired {
        upsert.execute(params![place_id, cid, now_iso])?;
    }
    drop(upsert);
    load_place_residents(conn, place_id)
}
