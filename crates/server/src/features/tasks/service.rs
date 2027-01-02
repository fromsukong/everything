use crate::error::AppError;
use crate::features::tasks::filter::parse_status_filter;
use crate::features::tasks::repeat_repo::{self, CompleteOutcome};
use crate::features::tasks::repo::{self, RevOutcome};
pub use crate::features::tasks::sync_service::{
    PatchTaskInput, SyncExternalResult, patch_task, sync_external,
};
use crate::features::tasks::sync_service::{validate_http_url, validate_non_empty, validate_title};
pub use crate::features::tasks::validate::NewItemInput;
use crate::features::tasks::validate::{
    validate_date_opt, validate_new_items, validate_time_opt, validate_uuid,
};
use crate::state::AppState;
use chrono::{Datelike, Utc};
use everything_domain::{RepeatRule, Task, TaskStatus, parse_iso_date};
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
    pub id: Option<String>,
    pub status: Option<TaskStatus>,
    pub planned_date: Option<String>,
    pub planned_time: Option<String>,
    pub notify: Option<bool>,
    pub repeat: Option<RepeatRule>,
    pub items: Vec<NewItemInput>,
    pub external_source: Option<String>,
    pub external_id: Option<String>,
    pub external_url: Option<String>,
}

pub async fn list_tasks(state: &AppState, limit: i64) -> Result<Vec<Task>, AppError> {
    list_tasks_filtered(state, None, None, limit).await
}

pub async fn list_tasks_filtered(
    state: &AppState,
    status: Option<&str>,
    para_item_id: Option<String>,
    limit: i64,
) -> Result<Vec<Task>, AppError> {
    let parsed_filter = parse_status_filter(status)?;
    let clamped = limit.clamp(1, 200);
    let para_filter = para_item_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    state
        .read(move |conn| repo::list(conn, parsed_filter, para_filter.as_deref(), clamped))
        .await
}

pub async fn get_task(state: &AppState, id: &str) -> Result<Task, AppError> {
    let id = id.to_string();
    let task = state
        .read({
            let id = id.clone();
            move |conn| repo::get_by_id(conn, &id)
        })
        .await?;
    task.ok_or_else(|| AppError::NotFound(format!("task not found: {id}")))
}

pub async fn open_summary(state: &AppState) -> Result<(Vec<Task>, i64, i64), AppError> {
    state.read(repo::open_summary).await
}

pub async fn create_task(state: &AppState, input: CreateTaskInput) -> Result<Task, AppError> {
    let (task, _) = create_task_with_options(state, input, CreateTaskOptions::default()).await?;
    Ok(task)
}

pub async fn create_task_with_options(
    state: &AppState,
    input: CreateTaskInput,
    opts: CreateTaskOptions,
) -> Result<(Task, bool), AppError> {
    let title = validate_title(&input.title)?;
    if !(1..=4).contains(&input.priority) {
        return Err(AppError::BadRequest(
            "priority must be between 1 and 4".to_string(),
        ));
    }
    if input.estimate_minutes.is_some_and(|e| e <= 0) {
        return Err(AppError::BadRequest(
            "estimateMinutes must be positive".to_string(),
        ));
    }
    let due_date = validate_date_opt(input.due_date, "dueDate")?;
    let planned_date = validate_date_opt(opts.planned_date, "plannedDate")?;
    let planned_time = validate_time_opt(opts.planned_time)?;
    if opts.repeat.is_some() && planned_date.is_none() {
        return Err(AppError::BadRequest(
            "repeat requires plannedDate".to_string(),
        ));
    }
    let repeat_anchor_day = (opts.repeat == Some(RepeatRule::Monthly))
        .then(|| planned_date.as_deref().and_then(|d| parse_iso_date(d).ok()))
        .flatten()
        .map(|d| i64::from(d.day()));
    let items = validate_new_items(opts.items)?;
    let client_supplied_id = opts.id.is_some();
    let id = match opts.id {
        Some(raw) => validate_uuid(&raw, "id")?,
        None => Uuid::new_v4().to_string(),
    };
    let status = opts.status.unwrap_or(TaskStatus::Inbox);
    let now_iso = Utc::now().to_rfc3339();
    let task = Task {
        id,
        title,
        notes: input.notes,
        status,
        priority: input.priority,
        estimate_minutes: input.estimate_minutes,
        para_item_id: validate_non_empty(input.para_item_id, "paraItemId")?,
        due_date,
        planned_date,
        planned_time,
        notify: opts.notify.unwrap_or(true),
        repeat: opts.repeat,
        items: Vec::new(),
        rev: 0,
        created_at: Some(now_iso.clone()),
        completed_at: (status == TaskStatus::Done).then(|| now_iso.clone()),
        external_source: validate_non_empty(opts.external_source, "externalSource")?,
        external_id: validate_non_empty(opts.external_id, "externalId")?,
        external_url: opts
            .external_url
            .map(|u| validate_http_url(&u))
            .transpose()?,
        updated_at: now_iso,
    };
    state
        .write(move |conn| {
            repo::insert_or_get(conn, &task, repeat_anchor_day, &items, client_supplied_id)
        })
        .await
}

pub async fn complete_task(state: &AppState, id: &str) -> Result<i64, AppError> {
    let (rev, _) = complete_task_with_next(state, id).await?;
    Ok(rev)
}

pub async fn complete_task_with_next(
    state: &AppState,
    id: &str,
) -> Result<(i64, Option<String>), AppError> {
    let id = id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let id = id.clone();
            move |conn| repeat_repo::complete_idempotent(conn, &id, &now_iso)
        })
        .await?;
    match outcome {
        CompleteOutcome::Done { rev, next_task_id } => Ok((rev, next_task_id)),
        CompleteOutcome::NotFound => Err(AppError::NotFound(format!("task not found: {id}"))),
        CompleteOutcome::Archived => Err(AppError::Conflict(format!(
            "cannot complete archived task: {id}"
        ))),
    }
}

pub async fn reopen_task(state: &AppState, id: &str, expected_rev: i64) -> Result<i64, AppError> {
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
            move |conn| {
                repo::set_status_with_rev(conn, &id, expected_rev, TaskStatus::Todo, &now_iso)
            }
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
