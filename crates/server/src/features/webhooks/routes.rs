use crate::error::AppError;
use crate::features::webhooks::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, State};
use axum::http::StatusCode;
use axum::routing::post;
use axum::{Json, Router};
use everything_domain::{TokenScope, WebhookEnvelope};
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new().route("/hooks/{provider}", post(ingest_hook))
}

async fn ingest_hook(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(provider): Path<String>,
    Json(envelope): Json<WebhookEnvelope>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::IngestWebhook, "ingest:webhook")?;
    let receipt = service::accept_delivery(&state, &provider, envelope).await?;
    let status = if receipt.duplicate {
        StatusCode::OK
    } else {
        StatusCode::ACCEPTED
    };
    Ok((
        status,
        Json(json!({
            "provider": receipt.provider,
            "deliveryId": receipt.delivery_id,
            "duplicate": receipt.duplicate,
        })),
    ))
}
