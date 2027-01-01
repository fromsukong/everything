use crate::error::AppError;
use crate::features::tasks::repo::{self, CompleteOutcome};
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

pub async fn list_tasks(state: &AppState, limit: i64) -> Result<Vec<Task>, AppError> {
    let clamped = limit.clamp(1, 200);
    state.read(move |conn| repo::list(conn, clamped)).await
}

pub async fn create_task(state: &AppState, input: CreateTaskInput) -> Result<Task, AppError> {
    let title = input.title.trim().to_string();
    let title_len = title.chars().count();
    if title_len == 0 || title_len > 300 {
        return Err(AppError::BadRequest(
            "title must be 1..=300 characters".to_string(),
        ));
    }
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
    let due_date = match input.due_date {
        Some(raw) => {
            let trimmed = raw.trim().to_string();
            if trimmed.is_empty() {
                return Err(AppError::BadRequest("dueDate cannot be empty".to_string()));
            }
            Some(trimmed)
        }
        None => None,
    };
    let now_iso = Utc::now().to_rfc3339();
    let task = Task {
        id: Uuid::new_v4().to_string(),
        title,
        notes: input.notes,
        status: TaskStatus::Inbox,
        priority: input.priority,
        estimate_minutes: input.estimate_minutes,
        para_item_id: input.para_item_id,
        due_date,
        rev: 0,
        created_at: Some(now_iso.clone()),
        completed_at: None,
        updated_at: now_iso,
    };
    let created = task.clone();
    state
        .write(move |conn| repo::insert(conn, &created))
        .await?;
    Ok(task)
}

pub async fn complete_task(state: &AppState, id: &str, expected_rev: i64) -> Result<i64, AppError> {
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
            move |conn| repo::complete(conn, &id, expected_rev, &now_iso)
        })
        .await?;
    match outcome {
        CompleteOutcome::Completed(next_rev) => Ok(next_rev),
        CompleteOutcome::NotFound => Err(AppError::NotFound(format!("task not found: {id}"))),
        CompleteOutcome::RevisionMismatch(actual) => Err(AppError::Conflict(format!(
            "revision mismatch for task {id}: expected {expected_rev}, current {actual}"
        ))),
    }
}
