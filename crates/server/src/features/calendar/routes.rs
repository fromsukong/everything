use crate::error::AppError;
use crate::features::calendar::device_dto::{DeviceEventsQuery, DeviceSyncBody};
use crate::features::calendar::{device_service, requests_routes, service};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{DefaultBodyLimit, Extension, Query, State};
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::{CalendarView, TokenScope};
use serde::Deserialize;
use serde_json::{Value, json};

const DEVICE_SYNC_MAX_BODY_BYTES: usize = 8 * 1024 * 1024;

#[derive(Debug, Deserialize)]
struct EventsQuery {
    view: Option<CalendarView>,
    from: Option<String>,
    to: Option<String>,
    limit: Option<i64>,
}

pub fn router() -> Router<AppState> {
    let device_sync_route =
        post(device_sync).layer(DefaultBodyLimit::max(DEVICE_SYNC_MAX_BODY_BYTES));
    Router::new()
        .route("/calendar/layers", get(layers))
        .route("/calendar/events", get(events))
        .route("/calendar/device-sync", device_sync_route)
        .route("/calendar/device-events", get(device_events))
        .merge(requests_routes::router())
}

async fn layers(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let rows = service::get_layers(&state).await?;
    Ok(Json(json!({ "layers": rows })))
}

async fn events(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<EventsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let view = query.view.unwrap_or(CalendarView::Macro);
    let rows = service::get_events(
        &state,
        view,
        query.from,
        query.to,
        query.limit.unwrap_or(200),
    )
    .await?;
    Ok(Json(json!({ "view": view, "events": rows })))
}

async fn device_sync(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    // Avoid axum::Json errors that could echo titles, calendar names, or account names.
    let payload: DeviceSyncBody = serde_json::from_slice(&body)
        .map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))?;
    let result = device_service::sync_device_calendar(&state, &token, payload).await?;
    let out = serde_json::to_value(result)
        .map_err(|err| AppError::Internal(format!("serialize device sync failed: {err}")))?;
    Ok(Json(out))
}

async fn device_events(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<DeviceEventsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    // Read first, so a sync landing in between cannot make older events look newer.
    let last_synced_at = device_service::last_device_sync(&state).await?;
    let (calendars, events) =
        device_service::list_device_calendar_events(&state, &query.from, &query.to).await?;
    Ok(Json(json!({
        "calendars": calendars,
        "events": events,
        "lastSyncedAt": last_synced_at,
    })))
}
