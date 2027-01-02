use crate::error::AppError;
use crate::features::places::dto::PutPlaceBody;
use crate::features::places::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, State};
use axum::http::StatusCode;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/places", get(list_places))
        .route("/places/{id}", put(put_place).delete(delete_place))
}

async fn list_places(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let places = service::list_places(&state).await?;
    Ok(Json(json!({ "places": places })))
}

async fn put_place(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let payload: PutPlaceBody = serde_json::from_slice(&body)
        .map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))?;
    let place = service::put_place(&state, &id, payload).await?;
    Ok(Json(json!({ "place": place })))
}

async fn delete_place(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    service::delete_place(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
