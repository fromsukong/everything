use crate::error::AppError;
use crate::features::tasks::patch_repo::{self, PatchOutcome, TaskPatch};
use crate::features::tasks::sync_repo;
use crate::features::tasks::validate::{validate_date_opt, validate_time_opt};
use crate::state::AppState;
use chrono::Utc;
use everything_domain::{ExternalTaskUpsert, RepeatRule, Task, TaskStatus};

const MAX_SYNC_BATCH: usize = 200;

#[derive(Debug)]
pub struct PatchTaskInput {
    pub expected_rev: i64,
    pub title: Option<String>,
    pub notes: Option<Option<String>>,
    pub status: Option<TaskStatus>,
    pub priority: Option<i64>,
    pub estimate_minutes: Option<Option<i64>>,
    pub para_item_id: Option<Option<String>>,
    pub due_date: Option<Option<String>>,
    pub planned_date: Option<Option<String>>,
    pub planned_time: Option<Option<String>>,
    pub notify: Option<bool>,
    pub repeat: Option<Option<RepeatRule>>,
}

#[derive(Debug)]
pub struct SyncExternalResult {
    pub accepted: usize,
    pub updated: usize,
    pub tasks: Vec<Task>,
}

pub async fn patch_task(
    state: &AppState,
    id: &str,
    input: PatchTaskInput,
) -> Result<Task, AppError> {
    if input.expected_rev < 0 {
        return Err(AppError::BadRequest(
            "expectedRev must be non-negative".to_string(),
        ));
    }
    let title = input.title.map(|raw| validate_title(&raw)).transpose()?;
    if input.priority.is_some_and(|p| !(1..=4).contains(&p)) {
        return Err(AppError::BadRequest(
            "priority must be between 1 and 4".to_string(),
        ));
    }
    if matches!(input.estimate_minutes, Some(Some(e)) if e <= 0) {
        return Err(AppError::BadRequest(
            "estimateMinutes must be positive".to_string(),
        ));
    }
    let para_item_id = input
        .para_item_id
        .map(|inner| validate_non_empty(inner, "paraItemId"))
        .transpose()?;
    let due_date = input
        .due_date
        .map(|inner| validate_date_opt(inner, "dueDate"))
        .transpose()?;
    let planned_date = input
        .planned_date
        .map(|inner| validate_date_opt(inner, "plannedDate"))
        .transpose()?;
    let planned_time = input.planned_time.map(validate_time_opt).transpose()?;
    let patch = TaskPatch {
        title,
        notes: input.notes,
        status: input.status,
        priority: input.priority,
        estimate_minutes: input.estimate_minutes,
        para_item_id,
        due_date,
        planned_date,
        planned_time,
        notify: input.notify,
        repeat: input.repeat,
    };
    let id = id.to_string();
    let expected_rev = input.expected_rev;
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let id = id.clone();
            move |conn| patch_repo::patch(conn, &id, expected_rev, &patch, &now_iso)
        })
        .await?;
    match outcome {
        PatchOutcome::Updated(task) => Ok(*task),
        PatchOutcome::NotFound => Err(AppError::NotFound(format!("task not found: {id}"))),
        PatchOutcome::RevisionMismatch(actual) => Err(AppError::Conflict(format!(
            "revision mismatch for task {id}: expected {expected_rev}, current {actual}"
        ))),
        PatchOutcome::BadRequest(msg) => Err(AppError::BadRequest(msg)),
    }
}

pub async fn sync_external(
    state: &AppState,
    items: Vec<ExternalTaskUpsert>,
) -> Result<SyncExternalResult, AppError> {
    if items.is_empty() || items.len() > MAX_SYNC_BATCH {
        return Err(AppError::BadRequest(format!(
            "tasks must contain 1..={MAX_SYNC_BATCH} items"
        )));
    }
    let mut normalized = Vec::with_capacity(items.len());
    for item in items {
        let external_source = validate_short_id(&item.external_source, "externalSource", 64)?;
        let external_id = validate_short_id(&item.external_id, "externalId", 200)?;
        let external_url = validate_http_url(&item.external_url)?;
        let title = validate_title(&item.title)?;
        let priority = item.priority.unwrap_or(3);
        if !(1..=4).contains(&priority) {
            return Err(AppError::BadRequest(
                "priority must be between 1 and 4".to_string(),
            ));
        }
        let para_item_id = validate_non_empty(item.para_item_id, "paraItemId")?;
        normalized.push(ExternalTaskUpsert {
            external_source,
            external_id,
            external_url,
            title,
            notes: item.notes,
            status: item.status,
            priority: Some(priority),
            para_item_id,
        });
    }
    let now_iso = Utc::now().to_rfc3339();
    let (accepted, updated, tasks) = state
        .write(move |conn| sync_repo::sync_external(conn, &normalized, &now_iso))
        .await?;
    Ok(SyncExternalResult {
        accepted,
        updated,
        tasks,
    })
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

fn validate_short_id(raw: &str, field: &str, max_len: usize) -> Result<String, AppError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.len() > max_len || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={max_len} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}
