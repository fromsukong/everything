use crate::error::AppError;
use crate::features::calendar::people_dto::{CalendarEventRequestDto, ValidatedEventRequest};
use crate::features::calendar::people_repo::{
    ensure_contacts_exist, filter_active_contacts, insert_people_tx,
};
use crate::features::calendar::people_validate::{WRITABLE_ACCESS_LEVEL, bkk_local_begin_ms};
use rusqlite::{Connection, OptionalExtension, Row, params};

fn row_to_dto(r: &Row<'_>) -> Result<CalendarEventRequestDto, rusqlite::Error> {
    let contact_ids_json: String = r.get(7)?;
    let contact_ids: Vec<String> = serde_json::from_str(&contact_ids_json).unwrap_or_default();
    Ok(CalendarEventRequestDto {
        id: r.get(0)?,
        calendar_key: r.get(1)?,
        title: r.get(2)?,
        date: r.get(3)?,
        start_time: r.get(4)?,
        duration_minutes: r.get(5)?,
        repeat: r.get(6)?,
        contact_ids,
        status: r.get(8)?,
        event_id: r.get(9)?,
        created_at: r.get(10)?,
        updated_at: r.get(11)?,
    })
}

const SELECT_COLS: &str = "id, calendar_key, title, date, start_time, duration_minutes, \
    repeat, contact_ids, status, event_id, created_at, updated_at";

pub fn get_request(
    conn: &Connection,
    id: &str,
) -> Result<Option<CalendarEventRequestDto>, AppError> {
    let sql = format!(
        "SELECT {SELECT_COLS} FROM calendar_event_requests WHERE id = ?1 AND deleted_at IS NULL"
    );
    conn.query_row(&sql, params![id], row_to_dto)
        .optional()
        .map_err(AppError::from)
}

pub fn put_request(
    conn: &mut Connection,
    req: &ValidatedEventRequest,
    now_iso: &str,
) -> Result<CalendarEventRequestDto, AppError> {
    let tx = conn.transaction()?;
    let any_sql = format!("SELECT {SELECT_COLS} FROM calendar_event_requests WHERE id = ?1");
    if let Some(found) = tx
        .query_row(&any_sql, params![req.id], row_to_dto)
        .optional()?
    {
        // Idempotent on client id: never reopen a non-pending (or deleted) request.
        tx.commit()?;
        return Ok(found);
    }

    let access_level: Option<i64> = tx
        .query_row(
            "SELECT access_level FROM device_calendars
             WHERE device_id = ?1 AND calendar_id = ?2 AND deleted_at IS NULL",
            params![req.device_id, req.calendar_id],
            |r| r.get(0),
        )
        .optional()?;
    match access_level {
        None => return Err(AppError::BadRequest("unknown calendar".to_string())),
        Some(level) if level < WRITABLE_ACCESS_LEVEL => {
            return Err(AppError::BadRequest("calendar is not writable".to_string()));
        }
        Some(_) => {}
    }

    ensure_contacts_exist(&tx, &req.contact_ids)?;
    let contact_ids_json = serde_json::to_string(&req.contact_ids)
        .map_err(|err| AppError::Internal(format!("serialize contactIds failed: {err}")))?;
    tx.execute(
        "INSERT INTO calendar_event_requests (
           id, calendar_key, title, date, start_time, duration_minutes,
           repeat, contact_ids, status, event_id, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 'pending', NULL, ?9, ?9, NULL)",
        params![
            req.id,
            req.calendar_key,
            req.title,
            req.date,
            req.start_time,
            req.duration_minutes,
            req.repeat,
            contact_ids_json,
            now_iso
        ],
    )?;
    let created = get_request(&tx, &req.id)?
        .ok_or_else(|| AppError::Internal("inserted event request missing".to_string()))?;
    tx.commit()?;
    Ok(created)
}

pub fn list_requests(
    conn: &Connection,
    status: Option<&str>,
    device_id: Option<&str>,
    from: Option<&str>,
    to: Option<&str>,
) -> Result<Vec<CalendarEventRequestDto>, AppError> {
    let device_prefix = device_id.map(|d| format!("{d}:"));
    let sql = format!(
        "SELECT {SELECT_COLS} FROM calendar_event_requests
         WHERE deleted_at IS NULL
           AND (?1 IS NULL OR status = ?1)
           AND (?2 IS NULL OR substr(calendar_key, 1, length(?2)) = ?2)
           AND (?3 IS NULL OR date >= ?3)
           AND (?4 IS NULL OR date <= ?4)
         ORDER BY date ASC, start_time ASC, created_at ASC, id ASC"
    );
    let mut stmt = conn.prepare_cached(&sql)?;
    let rows = stmt.query_map(params![status, device_prefix, from, to], row_to_dto)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn cancel_request(
    conn: &mut Connection,
    id: &str,
    now_iso: &str,
) -> Result<CalendarEventRequestDto, AppError> {
    let tx = conn.transaction()?;
    let existing = get_request(&tx, id)?
        .ok_or_else(|| AppError::NotFound("event request not found".to_string()))?;
    if existing.status == "cancelled" {
        tx.commit()?;
        return Ok(existing);
    }
    if existing.status != "pending" {
        return Err(AppError::Conflict(
            "event request is no longer pending".to_string(),
        ));
    }
    tx.execute(
        "UPDATE calendar_event_requests SET status = 'cancelled', updated_at = ?2
         WHERE id = ?1 AND status = 'pending' AND deleted_at IS NULL",
        params![id, now_iso],
    )?;
    let updated = get_request(&tx, id)?
        .ok_or_else(|| AppError::Internal("cancelled event request missing".to_string()))?;
    tx.commit()?;
    Ok(updated)
}

pub fn record_request_result(
    conn: &mut Connection,
    id: &str,
    status: &str,
    event_id: Option<i64>,
    bound_device: Option<&str>,
    now_iso: &str,
) -> Result<CalendarEventRequestDto, AppError> {
    let tx = conn.transaction()?;
    let existing = get_request(&tx, id)?
        .ok_or_else(|| AppError::NotFound("event request not found".to_string()))?;
    if let Some(bound) = bound_device
        && !existing.calendar_key.starts_with(&format!("{bound}:"))
    {
        return Err(AppError::Forbidden("device binding mismatch"));
    }
    if existing.status == status && existing.event_id == event_id {
        tx.commit()?;
        return Ok(existing);
    }
    if existing.status != "pending" {
        return Err(AppError::Conflict(
            "event request is no longer pending".to_string(),
        ));
    }
    tx.execute(
        "UPDATE calendar_event_requests SET status = ?2, event_id = ?3, updated_at = ?4
         WHERE id = ?1 AND status = 'pending' AND deleted_at IS NULL",
        params![id, status, event_id, now_iso],
    )?;
    if status == "created"
        && let Some(ev_id) = event_id
        && !existing.contact_ids.is_empty()
    {
        let begin_ms = bkk_local_begin_ms(&existing.date, &existing.start_time)?;
        let active_ids = filter_active_contacts(&tx, &existing.contact_ids)?;
        insert_people_tx(
            &tx,
            &existing.calendar_key,
            ev_id,
            begin_ms,
            &active_ids,
            now_iso,
        )?;
    }
    let updated = get_request(&tx, id)?
        .ok_or_else(|| AppError::Internal("updated event request missing".to_string()))?;
    tx.commit()?;
    Ok(updated)
}
