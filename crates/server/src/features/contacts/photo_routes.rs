use crate::error::AppError;
use crate::features::contacts::photo_service;
use crate::features::images::{MAX_IMAGE_BYTES, image_response};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{DefaultBodyLimit, Extension, Path, State};
use axum::http::StatusCode;
use axum::response::Response;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    let put_route = put(put_photo).layer(DefaultBodyLimit::max(MAX_IMAGE_BYTES));
    Router::new().route(
        "/contacts/{id}/photo",
        get(get_photo).merge(put_route).delete(delete_photo),
    )
}

async fn put_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let (mime, updated_at) = photo_service::put_photo(&state, &id, body.to_vec()).await?;
    Ok(Json(json!({
        "photo": { "mime": mime, "updatedAt": updated_at }
    })))
}

async fn get_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Response, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let photo = photo_service::get_photo(&state, &id).await?;
    image_response(photo)
}

async fn delete_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    photo_service::delete_photo(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
