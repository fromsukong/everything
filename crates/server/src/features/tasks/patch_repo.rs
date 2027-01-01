use crate::error::AppError;
use crate::features::tasks::repo::{
    TASK_COLS, map_task_constraint, map_task_row, parse_status, status_str,
};
use everything_domain::{Task, TaskStatus};
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};

#[derive(Debug)]
pub struct TaskPatch {
    pub title: Option<String>,
    pub notes: Option<Option<String>>,
    pub status: Option<TaskStatus>,
    pub priority: Option<i64>,
    pub estimate_minutes: Option<Option<i64>>,
    pub para_item_id: Option<Option<String>>,
    pub due_date: Option<Option<String>>,
}

#[derive(Debug)]
pub enum PatchOutcome {
    Updated(Box<Task>),
    NotFound,
    RevisionMismatch(i64),
}

#[derive(Debug)]
pub enum CompleteOutcome {
    Rev(i64),
    NotFound,
    Archived,
}

pub(super) fn next_completed_at<'a>(
    prev_status: TaskStatus,
    prev_completed: Option<&'a str>,
    new_status: TaskStatus,
    now_iso: &'a str,
) -> Option<&'a str> {
    match (prev_status, new_status) {
        (TaskStatus::Done, TaskStatus::Done) => prev_completed.or(Some(now_iso)),
        (_, TaskStatus::Done) => Some(now_iso),
        (TaskStatus::Done, _) => None,
        _ => prev_completed,
    }
}

pub fn complete_idempotent(
    conn: &mut Connection,
    id: &str,
    now_iso: &str,
) -> Result<CompleteOutcome, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let row: Option<(String, i64)> = tx
        .query_row(
            "SELECT status, rev FROM tasks WHERE id = ?1 AND deleted_at IS NULL",
            params![id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let Some((status_raw, rev)) = row else {
        tx.commit()?;
        return Ok(CompleteOutcome::NotFound);
    };
    let status = parse_status(&status_raw, 0)?;
    match status {
        TaskStatus::Archived => {
            tx.commit()?;
            Ok(CompleteOutcome::Archived)
        }
        TaskStatus::Done => {
            tx.commit()?;
            Ok(CompleteOutcome::Rev(rev))
        }
        TaskStatus::Inbox | TaskStatus::Todo | TaskStatus::Doing => {
            tx.execute(
                "UPDATE tasks
                 SET status = 'done', rev = rev + 1, completed_at = ?1, updated_at = ?1
                 WHERE id = ?2 AND deleted_at IS NULL",
                params![now_iso, id],
            )?;
            tx.commit()?;
            Ok(CompleteOutcome::Rev(rev + 1))
        }
    }
}

pub fn patch(
    conn: &mut Connection,
    id: &str,
    expected_rev: i64,
    fields: &TaskPatch,
    now_iso: &str,
) -> Result<PatchOutcome, AppError> {
    let tx = conn.transaction()?;
    let existing = tx
        .query_row(
            &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1 AND deleted_at IS NULL"),
            params![id],
            map_task_row,
        )
        .optional()?;
    let Some(current) = existing else {
        tx.commit()?;
        return Ok(PatchOutcome::NotFound);
    };
    if current.rev != expected_rev {
        tx.commit()?;
        return Ok(PatchOutcome::RevisionMismatch(current.rev));
    }
    let title = fields.title.as_deref().unwrap_or(&current.title);
    let notes = match &fields.notes {
        Some(v) => v.as_deref(),
        None => current.notes.as_deref(),
    };
    let status = fields.status.unwrap_or(current.status);
    let priority = fields.priority.unwrap_or(current.priority);
    let estimate_minutes = fields.estimate_minutes.unwrap_or(current.estimate_minutes);
    let para_item_id = match &fields.para_item_id {
        Some(v) => v.as_deref(),
        None => current.para_item_id.as_deref(),
    };
    let due_date = match &fields.due_date {
        Some(v) => v.as_deref(),
        None => current.due_date.as_deref(),
    };
    let completed_at = next_completed_at(
        current.status,
        current.completed_at.as_deref(),
        status,
        now_iso,
    );
    let changed = tx
        .execute(
            "UPDATE tasks
             SET title = ?1, notes = ?2, status = ?3, priority = ?4,
                 estimate_minutes = ?5, para_item_id = ?6, due_date = ?7,
                 completed_at = ?8, rev = rev + 1, updated_at = ?9
             WHERE id = ?10 AND rev = ?11 AND deleted_at IS NULL",
            params![
                title,
                notes,
                status_str(status),
                priority,
                estimate_minutes,
                para_item_id,
                due_date,
                completed_at,
                now_iso,
                id,
                expected_rev,
            ],
        )
        .map_err(map_task_constraint)?;
    if changed == 0 {
        tx.commit()?;
        return Ok(PatchOutcome::RevisionMismatch(current.rev));
    }
    let saved = tx.query_row(
        &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1"),
        params![id],
        map_task_row,
    )?;
    tx.commit()?;
    Ok(PatchOutcome::Updated(Box::new(saved)))
}
