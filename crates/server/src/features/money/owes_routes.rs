use crate::error::AppError;
use crate::features::money::owes_dto::{OwesQuery, PutOweBody};
use crate::features::money::owes_service;
use crate::features::money::routes::parse_json;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/money/owes", get(list_owes))
        .route("/money/owes/{id}", put(put_owe).delete(delete_owe))
}

async fn list_owes(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<OwesQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let owes = owes_service::list_owes(&state, query.contact_id.as_deref()).await?;
    Ok(Json(json!({ "owes": owes })))
}

async fn put_owe(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutOweBody = parse_json(&body)?;
    let owe = owes_service::put_owe(&state, &id, payload).await?;
    Ok(Json(json!({ "owe": owe })))
}

async fn delete_owe(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    owes_service::delete_owe(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
