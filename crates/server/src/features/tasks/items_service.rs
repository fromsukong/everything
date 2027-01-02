use crate::error::AppError;
use crate::features::tasks::items_mutations_repo::{self, ItemSuggestion};
use crate::features::tasks::items_repo::{self, ItemOutcome, MAX_LIVE_ITEMS};
use crate::features::tasks::validate::{validate_item_title, validate_time_opt, validate_uuid};
use crate::state::AppState;
use chrono::{Datelike, Utc};
use everything_domain::{Task, parse_iso_date};

pub async fn reschedule_task(
    state: &AppState,
    id: &str,
    planned_date: String,
    planned_time: Option<Option<String>>,
) -> Result<Task, AppError> {
    let date = parse_iso_date(&planned_date)
        .map_err(|msg| AppError::BadRequest(format!("plannedDate: {msg}")))?;
    let date_str = date.format("%Y-%m-%d").to_string();
    let anchor_day = i64::from(date.day());
    let time = planned_time.map(validate_time_opt).transpose()?;
    let id = id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let saved = state
        .write({
            let id = id.clone();
            move |conn| {
                let pt_ref = time.as_ref().map(Option::as_deref);
                items_mutations_repo::reschedule(conn, &id, &date_str, pt_ref, anchor_day, &now_iso)
            }
        })
        .await?;
    saved.ok_or_else(|| AppError::NotFound(format!("task not found: {id}")))
}

pub async fn add_item(
    state: &AppState,
    task_id: &str,
    item_id: String,
    title: String,
) -> Result<(Task, bool), AppError> {
    let item_id = validate_uuid(&item_id, "id")?;
    let title = validate_item_title(&title)?;
    let task_id = task_id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let task_id = task_id.clone();
            move |conn| items_repo::add_item(conn, &task_id, &item_id, &title, &now_iso)
        })
        .await?;
    unwrap_item_outcome(outcome, &task_id, "")
}

pub async fn patch_item(
    state: &AppState,
    task_id: &str,
    item_id: &str,
    title: Option<String>,
    done: Option<bool>,
) -> Result<Task, AppError> {
    let title = title.map(|raw| validate_item_title(&raw)).transpose()?;
    let task_id = task_id.to_string();
    let item_id = item_id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let task_id = task_id.clone();
            let item_id = item_id.clone();
            move |conn| {
                items_mutations_repo::patch_item(
                    conn,
                    &task_id,
                    &item_id,
                    title.as_deref(),
                    done,
                    &now_iso,
                )
            }
        })
        .await?;
    let (task, _) = unwrap_item_outcome(outcome, &task_id, &item_id)?;
    Ok(task)
}

pub async fn remove_item(state: &AppState, task_id: &str, item_id: &str) -> Result<Task, AppError> {
    let task_id = task_id.to_string();
    let item_id = item_id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let task_id = task_id.clone();
            let item_id = item_id.clone();
            move |conn| items_mutations_repo::remove_item(conn, &task_id, &item_id, &now_iso)
        })
        .await?;
    let (task, _) = unwrap_item_outcome(outcome, &task_id, &item_id)?;
    Ok(task)
}

pub async fn item_suggestions(
    state: &AppState,
    limit: i64,
) -> Result<Vec<ItemSuggestion>, AppError> {
    let clamped = limit.clamp(1, 200);
    state
        .read(move |conn| items_mutations_repo::item_suggestions(conn, clamped))
        .await
}

fn unwrap_item_outcome(
    outcome: ItemOutcome,
    task_id: &str,
    item_id: &str,
) -> Result<(Task, bool), AppError> {
    match outcome {
        ItemOutcome::Ok { task, created } => Ok((*task, created)),
        ItemOutcome::TaskNotFound => Err(AppError::NotFound(format!("task not found: {task_id}"))),
        ItemOutcome::ItemNotFound => Err(AppError::NotFound(format!(
            "task item not found: {item_id}"
        ))),
        ItemOutcome::LimitExceeded => Err(AppError::BadRequest(format!(
            "at most {MAX_LIVE_ITEMS} live items allowed per task"
        ))),
        ItemOutcome::Conflict(msg) => Err(AppError::Conflict(msg.to_string())),
    }
}
