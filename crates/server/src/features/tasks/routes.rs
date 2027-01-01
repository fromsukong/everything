use crate::error::AppError;
use crate::features::tasks::service::{self, CreateTaskInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Debug, Deserialize)]
struct ListQuery {
    limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct CreateBody {
    title: String,
    notes: Option<String>,
    priority: Option<i64>,
    estimate_minutes: Option<i64>,
    para_item_id: Option<String>,
    due_date: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct CompleteBody {
    expected_rev: i64,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/tasks", get(list).post(create))
        .route("/tasks/{id}/complete", post(complete))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<ListQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadTasks, "read:tasks")?;
    let tasks = service::list_tasks(&state, query.limit.unwrap_or(50)).await?;
    Ok(Json(json!({ "tasks": tasks })))
}

async fn create(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<CreateBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task = service::create_task(
        &state,
        CreateTaskInput {
            title: body.title,
            notes: body.notes,
            priority: body.priority.unwrap_or(3),
            estimate_minutes: body.estimate_minutes,
            para_item_id: body.para_item_id,
            due_date: body.due_date,
        },
    )
    .await?;
    Ok((StatusCode::CREATED, Json(json!({ "task": task }))))
}

async fn complete(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<CompleteBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let next_rev = service::complete_task(&state, &id, body.expected_rev).await?;
    Ok(Json(json!({ "id": id, "status": "done", "rev": next_rev })))
}
