use crate::error::AppError;
use crate::features::tasks::service::{self, CreateTaskInput, CreateTaskOptions, PatchTaskInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, patch, post};
use axum::{Json, Router};
use everything_domain::{ExternalTaskUpsert, TaskStatus, TokenScope};
use serde::{Deserialize, Deserializer};
use serde_json::{Value, json};

fn double_option<'de, T, D>(deserializer: D) -> Result<Option<Option<T>>, D::Error>
where
    T: Deserialize<'de>,
    D: Deserializer<'de>,
{
    Option::<T>::deserialize(deserializer).map(Some)
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct ListQuery {
    status: Option<TaskStatus>,
    para_item_id: Option<String>,
    limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct CreateBody {
    title: String,
    notes: Option<String>,
    status: Option<TaskStatus>,
    priority: Option<i64>,
    estimate_minutes: Option<i64>,
    para_item_id: Option<String>,
    due_date: Option<String>,
    external_source: Option<String>,
    external_id: Option<String>,
    external_url: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct PatchBody {
    expected_rev: i64,
    title: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    notes: Option<Option<String>>,
    status: Option<TaskStatus>,
    priority: Option<i64>,
    #[serde(default, deserialize_with = "double_option")]
    estimate_minutes: Option<Option<i64>>,
    #[serde(default, deserialize_with = "double_option")]
    para_item_id: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    due_date: Option<Option<String>>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct RevBody {
    expected_rev: i64,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SyncExternalBody {
    tasks: Vec<ExternalTaskUpsert>,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/tasks", get(list).post(create))
        .route("/tasks/sync-external", post(sync_external))
        .route("/tasks/{id}", patch(patch_one))
        .route("/tasks/{id}/complete", post(complete))
        .route("/tasks/{id}/reopen", post(reopen))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<ListQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadTasks, "read:tasks")?;
    let tasks = service::list_tasks_filtered(
        &state,
        query.status,
        query.para_item_id,
        query.limit.unwrap_or(50),
    )
    .await?;
    Ok(Json(json!({ "tasks": tasks })))
}

async fn create(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<CreateBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task = service::create_task_with_options(
        &state,
        CreateTaskInput {
            title: body.title,
            notes: body.notes,
            priority: body.priority.unwrap_or(3),
            estimate_minutes: body.estimate_minutes,
            para_item_id: body.para_item_id,
            due_date: body.due_date,
        },
        CreateTaskOptions {
            status: body.status,
            external_source: body.external_source,
            external_id: body.external_id,
            external_url: body.external_url,
        },
    )
    .await?;
    Ok((StatusCode::CREATED, Json(json!({ "task": task }))))
}

async fn patch_one(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<PatchBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let task = service::patch_task(
        &state,
        &id,
        PatchTaskInput {
            expected_rev: body.expected_rev,
            title: body.title,
            notes: body.notes,
            status: body.status,
            priority: body.priority,
            estimate_minutes: body.estimate_minutes,
            para_item_id: body.para_item_id,
            due_date: body.due_date,
        },
    )
    .await?;
    Ok(Json(json!({ "task": task })))
}

async fn complete(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<RevBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let next_rev = service::complete_task(&state, &id, body.expected_rev).await?;
    Ok(Json(json!({ "id": id, "status": "done", "rev": next_rev })))
}

async fn reopen(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<RevBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let next_rev = service::reopen_task(&state, &id, body.expected_rev).await?;
    Ok(Json(json!({ "id": id, "status": "todo", "rev": next_rev })))
}

async fn sync_external(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<SyncExternalBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let res = service::sync_external(&state, body.tasks).await?;
    Ok(Json(json!({
        "accepted": res.accepted,
        "updated": res.updated,
        "tasks": res.tasks,
    })))
}
