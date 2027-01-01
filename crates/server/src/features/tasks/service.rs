use crate::error::AppError;
use crate::features::tasks::repo::{self, RevOutcome};
pub use crate::features::tasks::sync_service::{
    PatchTaskInput, SyncExternalResult, patch_task, sync_external,
};
use crate::state::AppState;
use chrono::Utc;
use everything_domain::{Task, TaskStatus};
use uuid::Uuid;

#[derive(Debug)]
pub struct CreateTaskInput {
    pub title: String,
    pub notes: Option<String>,
    pub priority: i64,
    pub estimate_minutes: Option<i64>,
    pub para_item_id: Option<String>,
    pub due_date: Option<String>,
}

#[derive(Debug, Default)]
pub struct CreateTaskOptions {
    pub status: Option<TaskStatus>,
    pub external_source: Option<String>,
    pub external_id: Option<String>,
    pub external_url: Option<String>,
}

pub(super) fn validate_title(raw: &str) -> Result<String, AppError> {
    let title = raw.trim().to_string();
    let len = title.chars().count();
    if len == 0 || len > 300 {
        return Err(AppError::BadRequest(
            "title must be 1..=300 characters".to_string(),
        ));
    }
    Ok(title)
}

pub(super) fn validate_non_empty(
    raw: Option<String>,
    field: &str,
) -> Result<Option<String>, AppError> {
    match raw {
        Some(value) => {
            let trimmed = value.trim().to_string();
            if trimmed.is_empty() || trimmed.chars().any(char::is_control) {
                return Err(AppError::BadRequest(format!(
                    "{field} cannot be empty or contain control characters"
                )));
            }
            Ok(Some(trimmed))
        }
        None => Ok(None),
    }
}

pub(super) fn validate_http_url(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let valid_scheme = trimmed.starts_with("https://") || trimmed.starts_with("http://");
    if !valid_scheme
        || trimmed.len() > 1000
        || trimmed.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest(
            "externalUrl must be an http:// or https:// URL".to_string(),
        ));
    }
    Ok(trimmed.to_string())
}

pub async fn list_tasks(state: &AppState, limit: i64) -> Result<Vec<Task>, AppError> {
    list_tasks_filtered(state, None, None, limit).await
}

pub async fn list_tasks_filtered(
    state: &AppState,
    status: Option<TaskStatus>,
    para_item_id: Option<String>,
    limit: i64,
) -> Result<Vec<Task>, AppError> {
    let clamped = limit.clamp(1, 200);
    let para_filter = para_item_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    state
        .read(move |conn| repo::list(conn, status, para_filter.as_deref(), clamped))
        .await
}

pub async fn open_summary(state: &AppState) -> Result<(Vec<Task>, i64, i64), AppError> {
    state.read(repo::open_summary).await
}

pub async fn create_task(state: &AppState, input: CreateTaskInput) -> Result<Task, AppError> {
    create_task_with_options(state, input, CreateTaskOptions::default()).await
}

pub async fn create_task_with_options(
    state: &AppState,
    input: CreateTaskInput,
    opts: CreateTaskOptions,
) -> Result<Task, AppError> {
    let title = validate_title(&input.title)?;
    if !(1..=4).contains(&input.priority) {
        return Err(AppError::BadRequest(
            "priority must be between 1 and 4".to_string(),
        ));
    }
    if let Some(estimate) = input.estimate_minutes
        && estimate <= 0
    {
        return Err(AppError::BadRequest(
            "estimateMinutes must be positive".to_string(),
        ));
    }
    let due_date = validate_non_empty(input.due_date, "dueDate")?;
    let para_item_id = validate_non_empty(input.para_item_id, "paraItemId")?;
    let external_source = validate_non_empty(opts.external_source, "externalSource")?;
    let external_id = validate_non_empty(opts.external_id, "externalId")?;
    let external_url = match opts.external_url {
        Some(url) => Some(validate_http_url(&url)?),
        None => None,
    };
    let status = opts.status.unwrap_or(TaskStatus::Inbox);
    let now_iso = Utc::now().to_rfc3339();
    let completed_at = (status == TaskStatus::Done).then(|| now_iso.clone());
    let task = Task {
        id: Uuid::new_v4().to_string(),
        title,
        notes: input.notes,
        status,
        priority: input.priority,
        estimate_minutes: input.estimate_minutes,
        para_item_id,
        due_date,
        rev: 0,
        created_at: Some(now_iso.clone()),
        completed_at,
        external_source,
        external_id,
        external_url,
        updated_at: now_iso,
    };
    let created = task.clone();
    state
        .write(move |conn| repo::insert(conn, &created))
        .await?;
    Ok(task)
}

pub async fn complete_task(state: &AppState, id: &str, expected_rev: i64) -> Result<i64, AppError> {
    transition_status(state, id, expected_rev, TaskStatus::Done).await
}

pub async fn reopen_task(state: &AppState, id: &str, expected_rev: i64) -> Result<i64, AppError> {
    transition_status(state, id, expected_rev, TaskStatus::Todo).await
}

async fn transition_status(
    state: &AppState,
    id: &str,
    expected_rev: i64,
    next_status: TaskStatus,
) -> Result<i64, AppError> {
    if expected_rev < 0 {
        return Err(AppError::BadRequest(
            "expectedRev must be non-negative".to_string(),
        ));
    }
    let id = id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let id = id.clone();
            move |conn| repo::set_status_with_rev(conn, &id, expected_rev, next_status, &now_iso)
        })
        .await?;
    match outcome {
        RevOutcome::Updated(next_rev) => Ok(next_rev),
        RevOutcome::NotFound => Err(AppError::NotFound(format!("task not found: {id}"))),
        RevOutcome::RevisionMismatch(actual) => Err(AppError::Conflict(format!(
            "revision mismatch for task {id}: expected {expected_rev}, current {actual}"
        ))),
    }
}
