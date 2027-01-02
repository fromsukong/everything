use crate::error::AppError;
use crate::features::tasks::dto::{
    CompleteBody, CreateBody, ListQuery, PatchBody, RevBody, SyncExternalBody,
};
use crate::features::tasks::items_routes;
use crate::features::tasks::service::{
    self, CreateTaskInput, CreateTaskOptions, NewItemInput, PatchTaskInput,
};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/tasks", get(list).post(create))
        .route("/tasks/sync-external", post(sync_external))
        .merge(items_routes::router())
        .route("/tasks/{id}", get(get_one).patch(patch_one))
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
        query.status.as_deref(),
        query.para_item_id,
        query.limit.unwrap_or(50),
    )
    .await?;
    Ok(Json(json!({ "tasks": tasks })))
}

async fn get_one(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadTasks, "read:tasks")?;
    let task = service::get_task(&state, &id).await?;
    Ok(Json(json!({ "task": task })))
}

async fn create(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<CreateBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    let (task, created) = service::create_task_with_options(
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
            id: body.id,
            status: body.status,
            planned_date: body.planned_date,
            planned_time: body.planned_time,
            notify: body.notify,
            repeat: body.repeat,
            items: body
                .items
                .into_iter()
                .map(|i| NewItemInput {
                    id: i.id,
                    title: i.title,
                })
                .collect(),
            external_source: body.external_source,
            external_id: body.external_id,
            external_url: body.external_url,
        },
    )
    .await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "task": task }))))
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
            planned_date: body.planned_date,
            planned_time: body.planned_time,
            notify: body.notify,
            repeat: body.repeat,
        },
    )
    .await?;
    Ok(Json(json!({ "task": task })))
}

async fn complete(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteTasks, "write:tasks")?;
    if !body.is_empty() && !body.iter().all(u8::is_ascii_whitespace) {
        let _: CompleteBody = serde_json::from_slice(&body)
            .map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))?;
    }
    let (rev, next_task_id) = service::complete_task_with_next(&state, &id).await?;
    let mut payload = json!({ "id": id, "status": "done", "rev": rev });
    if let (Some(next_id), Some(obj)) = (next_task_id, payload.as_object_mut()) {
        obj.insert("nextTaskId".to_string(), json!(next_id));
    }
    Ok(Json(payload))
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
