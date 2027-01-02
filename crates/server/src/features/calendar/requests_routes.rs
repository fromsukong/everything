use crate::error::AppError;
use crate::features::calendar::people_dto::{
    EventRequestResultBody, EventRequestsQuery, PutEventPeopleBody, PutEventRequestBody,
};
use crate::features::calendar::requests_service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::routing::{get, post, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/calendar/event-people", put(put_event_people))
        .route("/calendar/event-requests", get(list_event_requests))
        .route(
            "/calendar/event-requests/{id}",
            put(put_event_request).delete(cancel_event_request),
        )
        .route(
            "/calendar/event-requests/{id}/result",
            post(record_event_request_result),
        )
}

fn parse_json<T: DeserializeOwned>(body: &[u8]) -> Result<T, AppError> {
    // Avoid axum::Json errors that could echo titles, names, or IDs.
    serde_json::from_slice(body).map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))
}

async fn put_event_people(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    let payload: PutEventPeopleBody = parse_json(&body)?;
    let people = requests_service::put_event_people(&state, payload).await?;
    Ok(Json(json!({ "people": people })))
}

async fn put_event_request(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    let payload: PutEventRequestBody = parse_json(&body)?;
    let request = requests_service::put_event_request(&state, &id, payload).await?;
    Ok(Json(json!({ "request": request })))
}

async fn list_event_requests(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<EventRequestsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let requests = requests_service::list_event_requests(&state, &token, query).await?;
    Ok(Json(json!({ "requests": requests })))
}

async fn cancel_event_request(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    let request = requests_service::cancel_event_request(&state, &id).await?;
    Ok(Json(json!({ "request": request })))
}

async fn record_event_request_result(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteCalendar, "write:calendar")?;
    let payload: EventRequestResultBody = parse_json(&body)?;
    let request =
        requests_service::record_event_request_result(&state, &token, &id, payload).await?;
    Ok(Json(json!({ "request": request })))
}
