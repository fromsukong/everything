use crate::error::AppError;
use crate::features::career::service;
use crate::features::career::validate::{parse_pay_body, parse_role_body};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, State};
use axum::http::StatusCode;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::CareerView;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/career", get(get_career))
        .route("/career/roles/{id}", put(put_role).delete(delete_role))
        .route(
            "/career/roles/{roleId}/pay/{id}",
            put(put_pay).delete(delete_pay),
        )
}

async fn get_career(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<CareerView>, AppError> {
    Ok(Json(service::get_career(&state, &token).await?))
}

async fn put_role(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<(StatusCode, Json<Value>), AppError> {
    // Check scope before parsing so errors never echo company names, titles, or amounts.
    service::require_write_scope(&token)?;
    let input = parse_role_body(&id, &body)?;
    let (role, created) = service::put_role(&state, &token, input).await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "role": role }))))
}

async fn delete_role(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    service::delete_role(&state, &token, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn put_pay(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((role_id, id)): Path<(String, String)>,
    body: Bytes,
) -> Result<(StatusCode, Json<Value>), AppError> {
    service::require_write_scope(&token)?;
    let input = parse_pay_body(&role_id, &id, &body)?;
    let (pay, created) = service::put_pay(&state, &token, input).await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "pay": pay }))))
}

async fn delete_pay(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((role_id, id)): Path<(String, String)>,
) -> Result<StatusCode, AppError> {
    service::delete_pay(&state, &token, &role_id, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
