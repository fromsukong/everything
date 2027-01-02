use crate::error::AppError;
use crate::features::tasks::items_repo::load_task_with_items;
use crate::features::tasks::repeat_repo::maybe_create_next_occurrence;
use crate::features::tasks::repo::{
    TASK_COL_COUNT, TASK_COLS, map_task_constraint, map_task_row, status_str,
};
use chrono::Datelike;
use everything_domain::{RepeatRule, Task, TaskStatus, parse_iso_date};
use rusqlite::{Connection, OptionalExtension, params};

#[derive(Debug)]
pub struct TaskPatch {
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
pub enum PatchOutcome {
    Updated(Box<Task>),
    NotFound,
    RevisionMismatch(i64),
    BadRequest(String),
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

pub fn patch(
    conn: &mut Connection,
    id: &str,
    expected_rev: i64,
    fields: &TaskPatch,
    now_iso: &str,
) -> Result<PatchOutcome, AppError> {
    let tx = conn.transaction()?;
    let existing: Option<(Task, Option<i64>)> = tx
        .query_row(
            &format!(
                "SELECT {TASK_COLS}, repeat_anchor_day FROM tasks
                 WHERE id = ?1 AND deleted_at IS NULL"
            ),
            params![id],
            |r| Ok((map_task_row(r)?, r.get(TASK_COL_COUNT)?)),
        )
        .optional()?;
    let Some((current, cur_anchor)) = existing else {
        tx.commit()?;
        return Ok(PatchOutcome::NotFound);
    };
    if current.rev != expected_rev {
        tx.commit()?;
        return Ok(PatchOutcome::RevisionMismatch(current.rev));
    }
    let title = fields.title.as_deref().unwrap_or(&current.title);
    let notes = fields
        .notes
        .as_ref()
        .map_or(current.notes.as_deref(), Option::as_deref);
    let status = fields.status.unwrap_or(current.status);
    let priority = fields.priority.unwrap_or(current.priority);
    let estimate_minutes = fields.estimate_minutes.unwrap_or(current.estimate_minutes);
    let para_item_id = fields
        .para_item_id
        .as_ref()
        .map_or(current.para_item_id.as_deref(), Option::as_deref);
    let due_date = fields
        .due_date
        .as_ref()
        .map_or(current.due_date.as_deref(), Option::as_deref);
    let planned_date = fields
        .planned_date
        .as_ref()
        .map_or(current.planned_date.as_deref(), Option::as_deref);
    let planned_time = fields
        .planned_time
        .as_ref()
        .map_or(current.planned_time.as_deref(), Option::as_deref);
    let notify = fields.notify.unwrap_or(current.notify);
    let repeat = fields.repeat.unwrap_or(current.repeat);
    if repeat.is_some() && planned_date.is_none() {
        tx.commit()?;
        return Ok(PatchOutcome::BadRequest(
            "repeat requires plannedDate".to_string(),
        ));
    }
    let anchor_day = next_anchor_day(
        repeat,
        current.repeat,
        fields.planned_date.is_some(),
        planned_date,
        cur_anchor,
    );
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
                 completed_at = ?8, planned_date = ?9, planned_time = ?10,
                 notify = ?11, repeat_rule = ?12, repeat_anchor_day = ?13,
                 rev = rev + 1, updated_at = ?14
             WHERE id = ?15 AND rev = ?16 AND deleted_at IS NULL",
            params![
                title,
                notes,
                status_str(status),
                priority,
                estimate_minutes,
                para_item_id,
                due_date,
                completed_at,
                planned_date,
                planned_time,
                i64::from(notify),
                repeat.map(RepeatRule::as_str),
                anchor_day,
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
    // Marking done through an edit must continue a repeating task, like `complete` does.
    if status == TaskStatus::Done && current.status != TaskStatus::Done {
        maybe_create_next_occurrence(&tx, id, now_iso)?;
    }
    let saved = load_task_with_items(&tx, id)?;
    tx.commit()?;
    Ok(PatchOutcome::Updated(Box::new(saved)))
}

fn next_anchor_day(
    repeat: Option<RepeatRule>,
    prev_repeat: Option<RepeatRule>,
    planned_date_changed: bool,
    planned_date: Option<&str>,
    prev_anchor: Option<i64>,
) -> Option<i64> {
    if repeat != Some(RepeatRule::Monthly) {
        return None;
    }
    if planned_date_changed || prev_repeat != Some(RepeatRule::Monthly) || prev_anchor.is_none() {
        return planned_date
            .and_then(|d| parse_iso_date(d).ok())
            .map(|d| i64::from(d.day()));
    }
    prev_anchor
}
