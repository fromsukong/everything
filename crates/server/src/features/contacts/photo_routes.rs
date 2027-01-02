use crate::error::AppError;
use crate::features::contacts::photo_service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::{Body, Bytes};
use axum::extract::{DefaultBodyLimit, Extension, Path, State};
use axum::http::header::{CACHE_CONTROL, CONTENT_TYPE};
use axum::http::{HeaderValue, StatusCode};
use axum::response::Response;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

const MAX_PHOTO_BYTES: usize = 1_048_576;

pub fn router() -> Router<AppState> {
    let put_route = put(put_photo).layer(DefaultBodyLimit::max(MAX_PHOTO_BYTES));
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
    let content_type = HeaderValue::from_str(&photo.mime)
        .map_err(|_| AppError::Internal("invalid stored photo mime".to_string()))?;
    let mut resp = Response::new(Body::from(photo.bytes));
    *resp.status_mut() = StatusCode::OK;
    resp.headers_mut().insert(CONTENT_TYPE, content_type);
    resp.headers_mut()
        .insert(CACHE_CONTROL, HeaderValue::from_static("private, no-store"));
    Ok(resp)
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
