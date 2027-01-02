use crate::error::AppError;
use crate::features::contacts::block_time_repo;
use chrono::NaiveDate;
use everything_domain::{
    ContactEventInstance, ContactEventPersonLink, ContactLog, ContactTimeEntry,
    compute_contact_time_entries,
};
use rusqlite::Connection;

fn load_events(conn: &Connection) -> Result<Vec<ContactEventInstance>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT (device_id || ':' || calendar_id), event_id, begin_ms, end_ms, title, all_day,
                start_iso, start_date
         FROM device_calendar_events
         WHERE deleted_at IS NULL
         ORDER BY begin_ms ASC, device_id ASC, calendar_id ASC, event_id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(ContactEventInstance {
            calendar_key: r.get(0)?,
            event_id: r.get(1)?,
            begin_ms: r.get(2)?,
            end_ms: r.get(3)?,
            title: r.get(4)?,
            all_day: r.get::<_, i64>(5)? != 0,
            start_iso: r.get(6)?,
            start_date: r.get(7)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

fn load_event_links(conn: &Connection) -> Result<Vec<ContactEventPersonLink>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT p.calendar_key, p.event_id, p.begin_ms, p.contact_id, p.updated_at
         FROM calendar_event_people p
         INNER JOIN contacts c ON c.id = p.contact_id AND c.deleted_at IS NULL
         WHERE p.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, p.contact_id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(ContactEventPersonLink {
            calendar_key: r.get(0)?,
            event_id: r.get(1)?,
            begin_ms: r.get(2)?,
            contact_id: r.get(3)?,
            updated_at: r.get(4)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

fn load_logs(conn: &Connection) -> Result<Vec<ContactLog>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT i.id, i.contact_id, i.occurred_at, i.summary
         FROM interactions i
         INNER JOIN contacts c ON c.id = i.contact_id AND c.deleted_at IS NULL
         WHERE i.channel = 'in_person' AND i.direction = 'internal' AND i.deleted_at IS NULL
         ORDER BY i.occurred_at ASC, i.id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(ContactLog {
            id: r.get(0)?,
            contact_id: r.get(1)?,
            date: r.get(2)?,
            title: r.get(3)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn load_contact_entries(
    conn: &Connection,
    today: NaiveDate,
    now_ms: i64,
) -> Result<Vec<ContactTimeEntry>, AppError> {
    let blocks = block_time_repo::load_block_series(conn, today)?;
    let events = load_events(conn)?;
    let links = load_event_links(conn)?;
    let logs = load_logs(conn)?;
    compute_contact_time_entries(&blocks, &events, &links, &logs, today, now_ms)
        .map_err(AppError::Internal)
}
