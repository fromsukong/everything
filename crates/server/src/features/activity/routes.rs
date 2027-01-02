use crate::error::AppError;
use crate::features::activity::dto::{ActivityBatchBody, ActivityEventsQuery};
use crate::features::activity::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{DefaultBodyLimit, Extension, Query, State};
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::Value;

/// Allows up to 500 events x 8 KiB data plus JSON keys, timestamps, and escaping.
const ACTIVITY_BATCH_MAX_BODY_BYTES: usize = 6 * 1024 * 1024;

pub fn router() -> Router<AppState> {
    let batch_route =
        post(ingest_batch).layer(DefaultBodyLimit::max(ACTIVITY_BATCH_MAX_BODY_BYTES));
    Router::new()
        .route("/activity/batch", batch_route)
        .route("/activity/events", get(list_events))
}

async fn ingest_batch(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteActivity, "write:activity")?;
    // Parse manually so axum::Json errors never echo event data, titles, text, or coordinates.
    let payload: ActivityBatchBody = serde_json::from_slice(&body)
        .map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))?;
    let result = service::ingest_batch(&state, &token, payload).await?;
    let out = serde_json::to_value(result)
        .map_err(|err| AppError::Internal(format!("serialize activity batch failed: {err}")))?;
    Ok(Json(out))
}

async fn list_events(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<ActivityEventsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadActivity, "read:activity")?;
    let result = service::list_events(&state, query).await?;
    let out = serde_json::to_value(result)
        .map_err(|err| AppError::Internal(format!("serialize activity events failed: {err}")))?;
    Ok(Json(out))
}
