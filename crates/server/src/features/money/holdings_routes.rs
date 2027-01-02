use crate::error::AppError;
use crate::features::money::holdings_dto::PutHoldingBody;
use crate::features::money::holdings_service;
use crate::features::money::routes::parse_json;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, State};
use axum::routing::{get, post, put};
use axum::{Json, Router};
use everything_domain::{HoldingsView, TokenScope};
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/money/holdings", get(list))
        .route("/money/holdings/{id}", put(upsert))
        .route("/money/holdings/{id}/remove", post(remove))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<HoldingsView>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    Ok(Json(holdings_service::list(&state).await?))
}

async fn upsert(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutHoldingBody = parse_json(&body)?;
    let holding = holdings_service::put(&state, &id, payload).await?;
    Ok(Json(json!({ "holding": holding })))
}

async fn remove(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let id = holdings_service::remove(&state, &id).await?;
    Ok(Json(json!({ "ok": true, "id": id })))
}
