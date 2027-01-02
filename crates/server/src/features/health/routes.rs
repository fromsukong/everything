use crate::error::AppError;
use crate::features::health::service::{self, LogSleepInput, LogWeightInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Query, State};
use axum::http::StatusCode;
use axum::routing::get;
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Debug, Deserialize)]
struct SleepQuery {
    days: Option<i64>,
}

#[derive(Debug, Deserialize)]
struct WeightQuery {
    limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct DeleteHealthQuery {
    device_id: String,
    external_id: String,
}

/// Entries logged without an `externalId` are deleted by their `id`.
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct DeleteWeightQuery {
    device_id: String,
    external_id: Option<String>,
    id: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SleepBody {
    device_id: Option<String>,
    external_id: Option<String>,
    start_iso: String,
    end_iso: String,
    awake_minutes: Option<i64>,
    deep_minutes: Option<i64>,
    rem_minutes: Option<i64>,
    source: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct WeightBody {
    device_id: Option<String>,
    external_id: Option<String>,
    #[serde(alias = "weightKg")]
    value_num: f64,
    unit: Option<String>,
    measured_at: Option<String>,
    source: Option<String>,
}

pub fn router() -> Router<AppState> {
    Router::new().route("/health", get(health))
}

pub fn v1_router() -> Router<AppState> {
    Router::new()
        .route("/health/summary", get(summary))
        .route(
            "/health/sleep",
            get(get_sleep).post(post_sleep).delete(delete_sleep),
        )
        .route(
            "/health/weight",
            get(get_weight).post(post_weight).delete(delete_weight),
        )
}

async fn health() -> Json<Value> {
    Json(json!({ "ok": true, "service": "everything-server", "runtime": "rust-axum-sqlite" }))
}

async fn summary(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")?;
    let data = service::get_summary(&state).await?;
    let payload = serde_json::to_value(data)
        .map_err(|err| AppError::Internal(format!("serialize health summary failed: {err}")))?;
    Ok(Json(payload))
}

async fn get_sleep(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<SleepQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")?;
    let sleep_nights = service::list_sleep(&state, query.days.unwrap_or(14)).await?;
    Ok(Json(json!({ "sleepNights": sleep_nights })))
}

async fn post_sleep(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<SleepBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    let (sleep_night, created) = service::log_sleep(
        &state,
        &token,
        LogSleepInput {
            device_id: body.device_id,
            external_id: body.external_id,
            start_iso: body.start_iso,
            end_iso: body.end_iso,
            awake_minutes: body.awake_minutes,
            deep_minutes: body.deep_minutes,
            rem_minutes: body.rem_minutes,
            source: body.source,
        },
    )
    .await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "sleepNight": sleep_night }))))
}

async fn delete_sleep(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<DeleteHealthQuery>,
) -> Result<StatusCode, AppError> {
    service::delete_sleep(&state, &token, &query.device_id, &query.external_id).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn get_weight(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<WeightQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")?;
    let weight_history = service::list_weight(&state, query.limit.unwrap_or(30)).await?;
    Ok(Json(json!({ "weightHistory": weight_history })))
}

async fn post_weight(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<WeightBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    let (metric, created) = service::log_weight(
        &state,
        &token,
        LogWeightInput {
            device_id: body.device_id,
            external_id: body.external_id,
            value_num: body.value_num,
            unit: body.unit,
            measured_at: body.measured_at,
            source: body.source,
        },
    )
    .await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "metric": metric }))))
}

async fn delete_weight(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<DeleteWeightQuery>,
) -> Result<StatusCode, AppError> {
    service::delete_weight(
        &state,
        &token,
        &query.device_id,
        query.external_id.as_deref(),
        query.id.as_deref(),
    )
    .await?;
    Ok(StatusCode::NO_CONTENT)
}
