use crate::error::AppError;
use crate::features::images::{MAX_IMAGE_BYTES, image_response};
use crate::features::profile::{photo_service, service};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{DefaultBodyLimit, Extension, State};
use axum::http::StatusCode;
use axum::response::Response;
use axum::routing::{get, put};
use axum::{Json, Router};
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    let put_route = put(put_photo).layer(DefaultBodyLimit::max(MAX_IMAGE_BYTES));
    Router::new().route(
        "/profile/photo",
        get(get_photo).merge(put_route).delete(delete_photo),
    )
}

async fn put_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    service::require_write_scope(&token)?;
    let (mime, updated_at) = photo_service::put_photo(&state, body.to_vec()).await?;
    Ok(Json(json!({
        "photo": { "mime": mime, "updatedAt": updated_at }
    })))
}

async fn get_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Response, AppError> {
    service::require_read_scope(&token)?;
    let image = photo_service::get_photo(&state).await?;
    image_response(image)
}

async fn delete_photo(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<StatusCode, AppError> {
    service::require_write_scope(&token)?;
    photo_service::delete_photo(&state).await?;
    Ok(StatusCode::NO_CONTENT)
}
