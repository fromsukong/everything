use crate::error::AppError;
use crate::features::calendar::device_dto::{
    DeviceSyncResult, ValidatedCalendar, ValidatedEvent, WindowBounds,
};
use rusqlite::{Connection, params};
use std::collections::HashSet;

type EventKey = (i64, i64, i64, i64);

pub fn replace_snapshot(
    conn: &mut Connection,
    device_id: &str,
    window: &WindowBounds,
    calendars: &[ValidatedCalendar],
    events: &[ValidatedEvent],
    now_iso: &str,
) -> Result<DeviceSyncResult, AppError> {
    let tx = conn.transaction()?;

    let existing_cals: HashSet<i64> = {
        let mut stmt = tx.prepare(
            "SELECT calendar_id FROM device_calendars WHERE device_id = ?1 AND deleted_at IS NULL",
        )?;
        let rows = stmt.query_map(params![device_id], |r| r.get::<_, i64>(0))?;
        rows.collect::<Result<HashSet<_>, _>>()?
    };

    let mut incoming_cals = HashSet::with_capacity(calendars.len());
    {
        let mut upsert_cal = tx.prepare(
            "INSERT INTO device_calendars (
               device_id, calendar_id, name, color_hex, access_level, owner_key,
               account_type, space_id, is_key, window_from, window_to, updated_at, deleted_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, NULL)
             ON CONFLICT (device_id, calendar_id) DO UPDATE SET
               name = excluded.name,
               color_hex = excluded.color_hex,
               access_level = excluded.access_level,
               owner_key = excluded.owner_key,
               account_type = excluded.account_type,
               space_id = excluded.space_id,
               is_key = excluded.is_key,
               window_from = excluded.window_from,
               window_to = excluded.window_to,
               updated_at = excluded.updated_at,
               deleted_at = NULL
             WHERE device_calendars.name IS NOT excluded.name
                OR device_calendars.color_hex IS NOT excluded.color_hex
                OR device_calendars.access_level IS NOT excluded.access_level
                OR device_calendars.owner_key IS NOT excluded.owner_key
                OR device_calendars.account_type IS NOT excluded.account_type
                OR device_calendars.space_id IS NOT excluded.space_id
                OR device_calendars.is_key IS NOT excluded.is_key
                OR device_calendars.window_from IS NOT excluded.window_from
                OR device_calendars.window_to IS NOT excluded.window_to
                OR device_calendars.deleted_at IS NOT NULL",
        )?;
        for cal in calendars {
            incoming_cals.insert(cal.calendar_id);
            upsert_cal.execute(params![
                device_id,
                cal.calendar_id,
                cal.name,
                cal.color_hex,
                cal.access_level,
                cal.owner_key,
                cal.account_type,
                cal.space_id,
                if cal.is_key { 1 } else { 0 },
                window.from,
                window.to,
                now_iso,
            ])?;
        }
    }

    let mut deleted_calendars = 0usize;
    {
        let mut del_cal = tx.prepare(
            "UPDATE device_calendars SET deleted_at = ?1, updated_at = ?1
             WHERE device_id = ?2 AND calendar_id = ?3 AND deleted_at IS NULL",
        )?;
        for cal_id in existing_cals.difference(&incoming_cals) {
            deleted_calendars += del_cal.execute(params![now_iso, device_id, cal_id])?;
        }
    }

    let existing_events: HashSet<EventKey> = {
        let mut stmt = tx.prepare(
            "SELECT calendar_id, event_id, begin_ms, end_ms
             FROM device_calendar_events
             WHERE device_id = ?1
               AND deleted_at IS NULL
               AND (
                 (all_day = 0 AND end_ms > ?2 AND begin_ms < ?3)
                 OR (all_day = 1 AND end_ms > ?4 AND begin_ms < ?5)
               )",
        )?;
        let rows = stmt.query_map(
            params![
                device_id,
                window.bkk_start_ms,
                window.bkk_end_ms,
                window.utc_start_ms,
                window.utc_end_ms,
            ],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)),
        )?;
        rows.collect::<Result<HashSet<_>, _>>()?
    };

    let mut incoming_events = HashSet::with_capacity(events.len());
    {
        let mut upsert_ev = tx.prepare(
            "INSERT INTO device_calendar_events (
               device_id, calendar_id, event_id, begin_ms, end_ms, title,
               all_day, start_iso, end_iso, start_date, end_date, updated_at, deleted_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, NULL)
             ON CONFLICT (device_id, calendar_id, event_id, begin_ms, end_ms) DO UPDATE SET
               title = excluded.title,
               all_day = excluded.all_day,
               start_iso = excluded.start_iso,
               end_iso = excluded.end_iso,
               start_date = excluded.start_date,
               end_date = excluded.end_date,
               updated_at = excluded.updated_at,
               deleted_at = NULL
             WHERE device_calendar_events.title IS NOT excluded.title
                OR device_calendar_events.all_day IS NOT excluded.all_day
                OR device_calendar_events.start_iso IS NOT excluded.start_iso
                OR device_calendar_events.end_iso IS NOT excluded.end_iso
                OR device_calendar_events.start_date IS NOT excluded.start_date
                OR device_calendar_events.end_date IS NOT excluded.end_date
                OR device_calendar_events.deleted_at IS NOT NULL",
        )?;
        for ev in events {
            incoming_events.insert((ev.calendar_id, ev.event_id, ev.begin_ms, ev.end_ms));
            upsert_ev.execute(params![
                device_id,
                ev.calendar_id,
                ev.event_id,
                ev.begin_ms,
                ev.end_ms,
                ev.title,
                if ev.all_day { 1 } else { 0 },
                ev.start_iso,
                ev.end_iso,
                ev.start_date,
                ev.end_date,
                now_iso,
            ])?;
        }
    }

    let mut deleted_events = 0usize;
    {
        let mut del_ev = tx.prepare(
            "UPDATE device_calendar_events SET deleted_at = ?1, updated_at = ?1
             WHERE device_id = ?2 AND calendar_id = ?3 AND event_id = ?4
               AND begin_ms = ?5 AND end_ms = ?6 AND deleted_at IS NULL",
        )?;
        for (cal_id, ev_id, begin_ms, end_ms) in existing_events.difference(&incoming_events) {
            deleted_events +=
                del_ev.execute(params![now_iso, device_id, cal_id, ev_id, begin_ms, end_ms])?;
        }
    }

    tx.commit()?;
    Ok(DeviceSyncResult {
        device_id: device_id.to_string(),
        from: window.from.clone(),
        to: window.to.clone(),
        calendars: calendars.len(),
        events: events.len(),
        deleted_calendars,
        deleted_events,
    })
}
