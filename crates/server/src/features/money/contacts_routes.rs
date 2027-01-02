use crate::error::AppError;
use crate::features::money::contacts_dto::{OwesQuery, PutContactBody, PutOweBody};
use crate::features::money::contacts_service;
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
        .route("/contacts", get(list_contacts))
        .route("/contacts/{id}", put(put_contact).delete(delete_contact))
        .route("/money/owes", get(list_owes))
        .route("/money/owes/{id}", put(put_owe).delete(delete_owe))
}

async fn list_contacts(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let contacts = contacts_service::list_contacts(&state).await?;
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
    let contact = contacts_service::put_contact(&state, &id, payload).await?;
    Ok(Json(json!({ "contact": contact })))
}

async fn delete_contact(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    contacts_service::delete_contact(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn list_owes(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<OwesQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let owes = contacts_service::list_owes(&state, query.contact_id.as_deref()).await?;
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
    let owe = contacts_service::put_owe(&state, &id, payload).await?;
    Ok(Json(json!({ "owe": owe })))
}

async fn delete_owe(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    contacts_service::delete_owe(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
