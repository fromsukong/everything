use crate::error::AppError;
use crate::features::calendar::device_dto::{
    DeviceCalendarDto, DeviceCalendarEventDto, WindowBounds,
};
use crate::features::calendar::people_attach_repo;
use rusqlite::{Connection, params};

pub fn list_device_calendars(conn: &Connection) -> Result<Vec<DeviceCalendarDto>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT device_id || ':' || calendar_id AS cal_key, name, color_hex,
                access_level, space_id, is_key, owner_key
         FROM device_calendars
         WHERE deleted_at IS NULL
         ORDER BY name ASC, cal_key ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(DeviceCalendarDto {
            key: r.get(0)?,
            name: r.get(1)?,
            color: r.get(2)?,
            access_level: r.get(3)?,
            space_id: r.get(4)?,
            is_key: r.get::<_, i64>(5)? != 0,
            owner_key: r.get(6)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

/// The newest time any live calendar was sent, as stored (UTC RFC3339).
pub fn last_device_sync(conn: &Connection) -> Result<Option<String>, AppError> {
    conn.query_row(
        "SELECT MAX(updated_at) FROM device_calendars WHERE deleted_at IS NULL",
        [],
        |r| r.get(0),
    )
    .map_err(AppError::from)
}

pub fn list_device_events(
    conn: &Connection,
    window: &WindowBounds,
) -> Result<Vec<DeviceCalendarEventDto>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT e.device_id || ':' || e.calendar_id AS cal_key, e.event_id, e.title,
                e.start_iso, e.end_iso, e.all_day, e.start_date, e.end_date, e.begin_ms
         FROM device_calendar_events e
         INNER JOIN device_calendars c
           ON c.device_id = e.device_id AND c.calendar_id = e.calendar_id
         WHERE e.deleted_at IS NULL
           AND c.deleted_at IS NULL
           AND (
             (e.all_day = 0 AND e.end_ms > ?1 AND e.begin_ms < ?2)
             OR (e.all_day = 1 AND e.end_date > ?3 AND e.start_date <= ?4)
           )
         ORDER BY e.start_iso ASC, cal_key ASC, e.event_id ASC",
    )?;
    let mut rows = stmt
        .query_map(
            params![
                window.bkk_start_ms,
                window.bkk_end_ms,
                window.from,
                window.to,
            ],
            |r| {
                Ok((
                    DeviceCalendarEventDto {
                        calendar_key: r.get(0)?,
                        event_id: r.get(1)?,
                        title: r.get(2)?,
                        start_iso: r.get(3)?,
                        end_iso: r.get(4)?,
                        all_day: r.get::<_, i64>(5)? != 0,
                        start_date: r.get(6)?,
                        end_date: r.get(7)?,
                        people: Vec::new(),
                    },
                    r.get::<_, i64>(8)?,
                ))
            },
        )?
        .collect::<Result<Vec<_>, _>>()?;
    people_attach_repo::attach_people_to_events(conn, &mut rows)?;
    Ok(rows.into_iter().map(|(ev, _)| ev).collect())
}
