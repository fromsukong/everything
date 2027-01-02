use crate::error::AppError;
use crate::features::images::{MAX_IMAGE_BYTES, image_response};
use crate::features::para::image_service;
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
    let put_route = put(put_image).layer(DefaultBodyLimit::max(MAX_IMAGE_BYTES));
    Router::new().route(
        "/para/{id}/image",
        get(get_image).merge(put_route).delete(delete_image),
    )
}

async fn put_image(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePara, "write:para")?;
    let (mime, updated_at) = image_service::put_image(&state, &id, body.to_vec()).await?;
    Ok(Json(json!({
        "image": { "mime": mime, "updatedAt": updated_at }
    })))
}

async fn get_image(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Response, AppError> {
    token.require_scope(TokenScope::ReadPara, "read:para")?;
    let image = image_service::get_image(&state, &id).await?;
    image_response(image)
}

async fn delete_image(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WritePara, "write:para")?;
    image_service::delete_image(&state, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
