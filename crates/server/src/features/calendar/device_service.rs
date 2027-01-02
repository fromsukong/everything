use crate::error::AppError;
use crate::features::calendar::device_dto::{
    DeviceCalendarDto, DeviceCalendarEventDto, DeviceSyncBody, DeviceSyncResult,
};
use crate::features::calendar::device_events_validate::validate_events;
use crate::features::calendar::device_query_repo;
use crate::features::calendar::device_repo;
use crate::features::calendar::device_validate::{
    bkk_offset, parse_window, validate_calendars, validate_device_id,
};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, SecondsFormat, Utc};
use everything_domain::TokenScope;

pub async fn sync_device_calendar(
    state: &AppState,
    token: &VerifiedToken,
    body: DeviceSyncBody,
) -> Result<DeviceSyncResult, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    let device_id = validate_device_id(&body.device_id)?;
    token.require_bound_device(&device_id)?;
    let window = parse_window(&body.from, &body.to)?;
    let (calendars, known_cal_ids) = validate_calendars(body.calendars)?;
    let events = validate_events(body.events, &known_cal_ids)?;
    let now_iso = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    state
        .write(move |conn| {
            device_repo::replace_snapshot(conn, &device_id, &window, &calendars, &events, &now_iso)
        })
        .await
}

pub async fn list_device_calendar_events(
    state: &AppState,
    from: &str,
    to: &str,
) -> Result<(Vec<DeviceCalendarDto>, Vec<DeviceCalendarEventDto>), AppError> {
    let window = parse_window(from, to)?;
    state
        .read(move |conn| {
            let calendars = device_query_repo::list_device_calendars(conn)?;
            let events = device_query_repo::list_device_events(conn, &window)?;
            Ok((calendars, events))
        })
        .await
}

/// When the phone last sent its calendars, in Asia/Bangkok.
pub async fn last_device_sync(state: &AppState) -> Result<Option<String>, AppError> {
    let stored = state.read(device_query_repo::last_device_sync).await?;
    let bkk = bkk_offset()?;
    Ok(stored
        .and_then(|raw| DateTime::parse_from_rfc3339(&raw).ok())
        .map(|at| {
            at.with_timezone(&bkk)
                .to_rfc3339_opts(SecondsFormat::Secs, false)
        }))
}
