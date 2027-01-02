use crate::error::AppError;
use crate::features::profile::photo_routes;
use crate::features::profile::service;
use crate::features::profile::validate::parse_put_body;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, State};
use axum::routing::get;
use axum::{Json, Router};
use everything_domain::ProfileView;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/profile", get(get_profile).put(put_profile))
        .merge(photo_routes::router())
}

async fn get_profile(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<ProfileView>, AppError> {
    Ok(Json(service::get_profile(&state, &token).await?))
}

async fn put_profile(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<ProfileView>, AppError> {
    // Check scope before parsing body so unauthorized callers get 403 and errors never echo fields.
    service::require_write_scope(&token)?;
    let today = service::today_bkk()?;
    let input = parse_put_body(&body, today)?;
    Ok(Json(service::put_profile(&state, &token, input).await?))
}
