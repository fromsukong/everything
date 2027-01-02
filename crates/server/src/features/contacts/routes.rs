use crate::error::AppError;
use crate::features::contacts::dto::{HistoryQuery, PutContactBody};
use crate::features::contacts::history_service;
use crate::features::contacts::{meeting_routes, photo_routes, service};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

pub(super) fn parse_json<T: DeserializeOwned>(body: &Bytes) -> Result<T, AppError> {
    serde_json::from_slice(body).map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/contacts", get(list_contacts))
        .route("/contacts/{id}", put(put_contact).delete(delete_contact))
        .route("/contacts/{id}/history", get(get_history))
        .merge(photo_routes::router())
        .merge(meeting_routes::router())
}

async fn list_contacts(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let contacts = service::list_contacts(&state).await?;
    Ok(Json(json!({ "contacts": contacts })))
}

async fn put_contact(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutContactBody = parse_json(&body)?;
    let contact = service::put_contact(&state, &id, payload).await?;
    Ok(Json(json!({ "contact": contact })))
}

async fn delete_contact(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    service::delete_contact(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn get_history(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Query(query): Query<HistoryQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let entries = history_service::get_history(&state, &id, query.limit).await?;
    Ok(Json(json!({ "entries": entries })))
}
