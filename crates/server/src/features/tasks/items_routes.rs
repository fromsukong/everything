use crate::error::AppError;
use crate::features::tasks::dto::{AddItemBody, PatchItemBody, RescheduleBody, SuggestionsQuery};
use crate::features::tasks::items_service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, patch, post};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub(super) fn router() -> Router<AppState> {
    Router::new()
        .route("/tasks/item-suggestions", get(item_suggestions))
        .route("/tasks/{id}/reschedule", post(reschedule))
        .route("/tasks/{id}/items", post(add_item))
        .route("/tasks/{id}/items/{item_id}", patch(patch_item))
        .route("/tasks/{id}/items/{item_id}/remove", post(remove_item))
}

async fn item_suggestions(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<SuggestionsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadTasks, "read:tasks")?;
    let suggestions = items_service::item_suggestions(&state, query.limit.unwrap_or(30)).await?;
    Ok(Json(json!({ "suggestions": suggestions })))
}

async fn reschedule(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<RescheduleBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task =
        items_service::reschedule_task(&state, &id, body.planned_date, body.planned_time).await?;
    Ok(Json(json!({ "task": task })))
}

async fn add_item(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<AddItemBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let (task, created) = items_service::add_item(&state, &id, body.id, body.title).await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "task": task }))))
}

async fn patch_item(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((id, item_id)): Path<(String, String)>,
    Json(body): Json<PatchItemBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task = items_service::patch_item(&state, &id, &item_id, body.title, body.done).await?;
    Ok(Json(json!({ "task": task })))
}

async fn remove_item(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((id, item_id)): Path<(String, String)>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task = items_service::remove_item(&state, &id, &item_id).await?;
    Ok(Json(json!({ "task": task })))
}
