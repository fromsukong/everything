use crate::error::AppError;
use crate::features::calendar::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Query, State};
use axum::routing::get;
use axum::{Json, Router};
use everything_domain::{CalendarView, TokenScope};
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Debug, Deserialize)]
struct EventsQuery {
    view: Option<CalendarView>,
    from: Option<String>,
    to: Option<String>,
    limit: Option<i64>,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/calendar/layers", get(layers))
        .route("/calendar/events", get(events))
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
