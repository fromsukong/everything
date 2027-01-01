use crate::error::AppError;
use crate::features::today::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, State};
use axum::routing::get;
use axum::{Json, Router};
use serde_json::Value;

pub fn router() -> Router<AppState> {
    Router::new().route("/today", get(get_today))
}

async fn get_today(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    let summary = service::build_today(&state, &token).await?;
    let payload = serde_json::to_value(summary)
        .map_err(|err| AppError::Internal(format!("serialize today summary failed: {err}")))?;
    Ok(Json(payload))
}
