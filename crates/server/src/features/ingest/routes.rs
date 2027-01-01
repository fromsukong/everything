use crate::error::AppError;
use crate::features::ingest::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, State};
use axum::routing::post;
use axum::{Json, Router};
use everything_domain::{IngestBatchRequest, IngestBatchResponse, TokenScope};

pub fn router() -> Router<AppState> {
    Router::new().route("/ingest/events", post(ingest))
}

async fn ingest(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<IngestBatchRequest>,
) -> Result<Json<IngestBatchResponse>, AppError> {
    token.require_scope(TokenScope::IngestDevice, "ingest:device")?;
    let res = service::ingest_batch(&state, &token, &body).await?;
    Ok(Json(res))
}
