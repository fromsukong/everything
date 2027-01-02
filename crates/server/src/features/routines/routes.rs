use crate::error::AppError;
use crate::features::routines::dto::PutRoutineBody;
use crate::features::routines::service;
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
        .route("/routines", get(list_routines))
        .route("/routines/{id}", put(put_routine).delete(delete_routine))
}

async fn list_routines(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let routines = service::list_routines(&state).await?;
    Ok(Json(json!({ "routines": routines })))
}

async fn put_routine(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let payload: PutRoutineBody = serde_json::from_slice(&body)
        .map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))?;
    let routine = service::put_routine(&state, &id, payload).await?;
    Ok(Json(json!({ "routine": routine })))
}

async fn delete_routine(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    service::delete_routine(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
