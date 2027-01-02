use crate::error::AppError;
use crate::features::calendar::people_dto::{EventPersonDto, ValidatedEventKey};
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::HashSet;

pub fn resolve_begin_ms(
    conn: &Connection,
    key: &ValidatedEventKey,
    event_id: i64,
    start_iso: &str,
    fallback_ms: i64,
) -> Result<i64, AppError> {
    let found: Option<i64> = conn
        .query_row(
            "SELECT begin_ms FROM device_calendar_events
             WHERE device_id = ?1 AND calendar_id = ?2 AND event_id = ?3
               AND start_iso = ?4 AND deleted_at IS NULL
             ORDER BY begin_ms ASC LIMIT 1",
            params![key.device_id, key.calendar_id, event_id, start_iso],
            |r| r.get(0),
        )
        .optional()?;
    Ok(found.unwrap_or(fallback_ms))
}

pub fn ensure_contacts_exist(conn: &Connection, contact_ids: &[String]) -> Result<(), AppError> {
    let mut stmt =
        conn.prepare_cached("SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1")?;
    for cid in contact_ids {
        if stmt
            .query_row(params![cid], |r| r.get::<_, i64>(0))
            .optional()?
            .is_none()
        {
            return Err(AppError::BadRequest("unknown contactId".to_string()));
        }
    }
    Ok(())
}

pub fn filter_active_contacts(
    conn: &Connection,
    contact_ids: &[String],
) -> Result<Vec<String>, AppError> {
    let mut stmt =
        conn.prepare_cached("SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1")?;
    let mut kept = Vec::new();
    for cid in contact_ids {
        if stmt
            .query_row(params![cid], |r| r.get::<_, i64>(0))
            .optional()?
            .is_some()
        {
            kept.push(cid.clone());
        }
    }
    Ok(kept)
}

pub fn replace_event_people(
    conn: &mut Connection,
    key: &ValidatedEventKey,
    event_id: i64,
    begin_ms: i64,
    contact_ids: &[String],
    now_iso: &str,
) -> Result<Vec<EventPersonDto>, AppError> {
    let tx = conn.transaction()?;
    ensure_contacts_exist(&tx, contact_ids)?;

    let live_instances: i64 = tx.query_row(
        "SELECT COUNT(DISTINCT begin_ms) FROM device_calendar_events
         WHERE device_id = ?1 AND calendar_id = ?2 AND event_id = ?3 AND deleted_at IS NULL",
        params![key.device_id, key.calendar_id, event_id],
        |r| r.get(0),
    )?;
    if live_instances == 1 {
        tx.execute(
            "UPDATE calendar_event_people SET deleted_at = ?1, updated_at = ?1
             WHERE calendar_key = ?2 AND event_id = ?3 AND begin_ms != ?4 AND deleted_at IS NULL",
            params![now_iso, key.calendar_key, event_id, begin_ms],
        )?;
    }

    let wanted: HashSet<&str> = contact_ids.iter().map(String::as_str).collect();
    let existing: Vec<String> = {
        let mut stmt = tx.prepare(
            "SELECT contact_id FROM calendar_event_people
             WHERE calendar_key = ?1 AND event_id = ?2 AND begin_ms = ?3 AND deleted_at IS NULL",
        )?;
        let rows = stmt.query_map(params![key.calendar_key, event_id, begin_ms], |r| r.get(0))?;
        rows.collect::<Result<Vec<_>, _>>()?
    };
    let mut del = tx.prepare_cached(
        "UPDATE calendar_event_people SET deleted_at = ?1, updated_at = ?1
         WHERE calendar_key = ?2 AND event_id = ?3 AND begin_ms = ?4 AND contact_id = ?5 AND deleted_at IS NULL",
    )?;
    for cid in existing {
        if !wanted.contains(cid.as_str()) {
            del.execute(params![now_iso, key.calendar_key, event_id, begin_ms, cid])?;
        }
    }
    insert_people_tx(
        &tx,
        &key.calendar_key,
        event_id,
        begin_ms,
        contact_ids,
        now_iso,
    )?;
    let out = load_people_for_instance(&tx, &key.calendar_key, event_id, begin_ms)?;
    drop(del);
    tx.commit()?;
    Ok(out)
}

pub fn insert_people_tx(
    conn: &Connection,
    calendar_key: &str,
    event_id: i64,
    begin_ms: i64,
    contact_ids: &[String],
    now_iso: &str,
) -> Result<(), AppError> {
    let mut upsert = conn.prepare_cached(
        "INSERT INTO calendar_event_people (
           calendar_key, event_id, begin_ms, contact_id, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?5, NULL)
         ON CONFLICT (calendar_key, event_id, begin_ms, contact_id) DO UPDATE SET
           updated_at = excluded.updated_at,
           deleted_at = NULL",
    )?;
    for cid in contact_ids {
        upsert.execute(params![calendar_key, event_id, begin_ms, cid, now_iso])?;
    }
    Ok(())
}

pub fn load_people_for_instance(
    conn: &Connection,
    calendar_key: &str,
    event_id: i64,
    begin_ms: i64,
) -> Result<Vec<EventPersonDto>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT p.contact_id, c.display_name FROM calendar_event_people p
         INNER JOIN contacts c ON c.id = p.contact_id AND c.deleted_at IS NULL
         WHERE p.calendar_key = ?1 AND p.event_id = ?2 AND p.begin_ms = ?3 AND p.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, p.contact_id ASC",
    )?;
    let rows = stmt.query_map(params![calendar_key, event_id, begin_ms], |r| {
        Ok(EventPersonDto {
            contact_id: r.get(0)?,
            name: r.get(1)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
