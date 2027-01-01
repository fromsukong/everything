use crate::error::AppError;
use everything_domain::{CalendarEvent, CalendarLayer, CalendarSource, CalendarView};
use rusqlite::types::Type;
use rusqlite::{Connection, Row, params};

fn invalid_enum(col: usize, label: &str, raw: String) -> rusqlite::Error {
    let msg = format!("invalid {label}: {raw}");
    rusqlite::Error::FromSqlConversionFailure(
        col,
        Type::Text,
        Box::new(std::io::Error::new(std::io::ErrorKind::InvalidData, msg)),
    )
}

fn parse_view(raw: &str, col: usize) -> Result<CalendarView, rusqlite::Error> {
    match raw {
        "macro" => Ok(CalendarView::Macro),
        "micro" => Ok(CalendarView::Micro),
        other => Err(invalid_enum(col, "calendar layer", other.to_string())),
    }
}

fn parse_source(raw: &str, col: usize) -> Result<CalendarSource, rusqlite::Error> {
    match raw {
        "google" => Ok(CalendarSource::Google),
        "plan" => Ok(CalendarSource::Plan),
        "actual_linux" => Ok(CalendarSource::ActualLinux),
        "actual_android" => Ok(CalendarSource::ActualAndroid),
        "actual_health" => Ok(CalendarSource::ActualHealth),
        other => Err(invalid_enum(col, "calendar source", other.to_string())),
    }
}

fn map_event_row(r: &Row<'_>) -> Result<CalendarEvent, rusqlite::Error> {
    Ok(CalendarEvent {
        id: r.get(0)?,
        calendar_id: r.get(1)?,
        calendar_summary: r.get(2)?,
        layer: parse_view(&r.get::<_, String>(3)?, 3)?,
        title: r.get(4)?,
        start_iso: r.get(5)?,
        end_iso: r.get(6)?,
        all_day: r.get::<_, i64>(7)? != 0,
        source: parse_source(&r.get::<_, String>(8)?, 8)?,
        para_item_id: r.get(9)?,
    })
}

pub fn list_layers(conn: &Connection) -> Result<Vec<CalendarLayer>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT calendar_id, summary, layer, collapsible_banner, push_enabled
         FROM calendar_layers
         ORDER BY summary",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(CalendarLayer {
            calendar_id: r.get(0)?,
            summary: r.get(1)?,
            layer: parse_view(&r.get::<_, String>(2)?, 2)?,
            collapsible_banner: r.get::<_, i64>(3)? != 0,
            push_enabled: r.get::<_, i64>(4)? != 0,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn list_events(
    conn: &Connection,
    view: CalendarView,
    from_iso: Option<&str>,
    to_iso: Option<&str>,
    limit: i64,
) -> Result<Vec<CalendarEvent>, AppError> {
    let sql = match view {
        CalendarView::Macro => {
            "SELECT e.id, e.calendar_id, l.summary, l.layer, e.title, e.start_iso, e.end_iso,
                    e.all_day, e.source, e.para_item_id
             FROM calendar_events e
             INNER JOIN calendar_layers l ON l.calendar_id = e.calendar_id
             WHERE e.deleted_at IS NULL
               AND l.layer = 'macro'
               AND (?1 IS NULL OR e.end_iso > ?1)
               AND (?2 IS NULL OR e.start_iso < ?2)
             ORDER BY e.start_iso ASC
             LIMIT ?3"
        }
        CalendarView::Micro => {
            "SELECT e.id, e.calendar_id, l.summary, l.layer, e.title, e.start_iso, e.end_iso,
                    e.all_day, e.source, e.para_item_id
             FROM calendar_events e
             INNER JOIN calendar_layers l ON l.calendar_id = e.calendar_id
             WHERE e.deleted_at IS NULL
               AND (?1 IS NULL OR e.end_iso > ?1)
               AND (?2 IS NULL OR e.start_iso < ?2)
             ORDER BY e.start_iso ASC
             LIMIT ?3"
        }
    };
    let mut stmt = conn.prepare_cached(sql)?;
    let rows = stmt.query_map(params![from_iso, to_iso, limit], map_event_row)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
