use crate::error::AppError;
use crate::features::calendar::repo;
use crate::state::AppState;
use chrono::{DateTime, SecondsFormat, Utc};
use everything_domain::{CalendarEvent, CalendarLayer, CalendarView};

pub async fn get_layers(state: &AppState) -> Result<Vec<CalendarLayer>, AppError> {
    state.read(repo::list_layers).await
}

pub async fn get_events(
    state: &AppState,
    view: CalendarView,
    from: Option<String>,
    to: Option<String>,
    limit: i64,
) -> Result<Vec<CalendarEvent>, AppError> {
    let from_dt = parse_bound(from.as_deref(), "from")?;
    let to_dt = parse_bound(to.as_deref(), "to")?;
    if let (Some(f), Some(t)) = (from_dt, to_dt)
        && f >= t
    {
        return Err(AppError::BadRequest(
            "from must be earlier than to".to_string(),
        ));
    }
    let from_iso = from_dt.map(|dt| dt.to_rfc3339_opts(SecondsFormat::Secs, true));
    let to_iso = to_dt.map(|dt| dt.to_rfc3339_opts(SecondsFormat::Secs, true));
    let clamped = limit.clamp(1, 500);
    state
        .read(move |conn| {
            repo::list_events(conn, view, from_iso.as_deref(), to_iso.as_deref(), clamped)
        })
        .await
}

fn parse_bound(raw: Option<&str>, name: &str) -> Result<Option<DateTime<Utc>>, AppError> {
    let Some(value) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    DateTime::parse_from_rfc3339(value)
        .map(|dt| Some(dt.with_timezone(&Utc)))
        .map_err(|_| AppError::BadRequest(format!("{name} must be valid RFC3339")))
}
