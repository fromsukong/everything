use crate::error::AppError;
use crate::features::goals::service;
use crate::features::goals::validate::parse_put_body;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, State};
use axum::http::StatusCode;
use axum::routing::{get, post, put};
use axum::{Json, Router};
use everything_domain::GoalStatus;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/goals", get(list))
        .route("/goals/{id}", put(upsert).delete(remove))
        .route("/goals/{id}/complete", post(complete))
        .route("/goals/{id}/drop", post(drop_goal))
        .route("/goals/{id}/reopen", post(reopen))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    let goals = service::list_goals(&state, &token).await?;
    Ok(Json(json!({ "goals": goals })))
}

async fn upsert(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<(StatusCode, Json<Value>), AppError> {
    // Check scope before parsing body; parse manually so errors never echo titles or amounts.
    service::require_write_scope(&token)?;
    let today = service::today_bkk()?.to_string();
    let input = parse_put_body(&id, &body, &today)?;
    let (goal, created) = service::put_goal(&state, &token, input).await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "goal": goal }))))
}

async fn complete(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    let goal = service::change_status(&state, &token, &id, GoalStatus::Done).await?;
    Ok(Json(json!({ "goal": goal })))
}

async fn drop_goal(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    let goal = service::change_status(&state, &token, &id, GoalStatus::Dropped).await?;
    Ok(Json(json!({ "goal": goal })))
}

async fn reopen(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    let goal = service::change_status(&state, &token, &id, GoalStatus::Active).await?;
    Ok(Json(json!({ "goal": goal })))
}

async fn remove(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    service::delete_goal(&state, &token, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
