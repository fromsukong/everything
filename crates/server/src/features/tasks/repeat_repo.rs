use crate::error::AppError;
use crate::features::tasks::mapper::parse_repeat_rule;
use crate::features::tasks::repo::parse_status;
use everything_domain::{RepeatRule, TaskStatus, local_day_bkk, next_occurrence, parse_iso_date};
use rusqlite::{Connection, OptionalExtension, Transaction, TransactionBehavior, params};
use uuid::Uuid;

// Fixed UUID v5 namespaces for deterministic repeating tasks and copied checklist items.
const REPEAT_TASK_NS: Uuid = Uuid::from_bytes([
    0x6a, 0x3b, 0x91, 0x4e, 0x2c, 0x77, 0x4f, 0x0a, 0x9b, 0x1d, 0x3e, 0x5f, 0x80, 0xc2, 0x11, 0x04,
]);
const REPEAT_ITEM_NS: Uuid = Uuid::from_bytes([
    0x9d, 0x42, 0x18, 0x7a, 0x55, 0x0b, 0x4c, 0x83, 0xa1, 0x6e, 0x0f, 0x2d, 0x74, 0x9c, 0x38, 0x19,
]);

#[derive(Debug)]
pub enum CompleteOutcome {
    Done {
        rev: i64,
        next_task_id: Option<String>,
    },
    NotFound,
    Archived,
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
    match parse_status(&status_raw, 0)? {
        TaskStatus::Archived => {
            tx.commit()?;
            Ok(CompleteOutcome::Archived)
        }
        TaskStatus::Done => {
            tx.commit()?;
            Ok(CompleteOutcome::Done {
                rev,
                next_task_id: None,
            })
        }
        TaskStatus::Inbox | TaskStatus::Todo | TaskStatus::Doing => {
            tx.execute(
                "UPDATE tasks SET status = 'done', rev = rev + 1, completed_at = ?1, updated_at = ?1
                 WHERE id = ?2 AND deleted_at IS NULL",
                params![now_iso, id],
            )?;
            let next_task_id = maybe_create_next_occurrence(&tx, id, now_iso)?;
            tx.commit()?;
            Ok(CompleteOutcome::Done {
                rev: rev + 1,
                next_task_id,
            })
        }
    }
}

struct RepeatSource {
    title: String,
    notes: Option<String>,
    priority: i64,
    estimate_minutes: Option<i64>,
    para_item_id: Option<String>,
    due_date: Option<String>,
    planned_date: Option<String>,
    planned_time: Option<String>,
    notify: i64,
    repeat_rule: Option<String>,
    repeat_anchor_day: Option<i64>,
}

pub(super) fn maybe_create_next_occurrence(
    tx: &Transaction<'_>,
    completed_id: &str,
    now_iso: &str,
) -> Result<Option<String>, AppError> {
    let src = tx
        .query_row(
            "SELECT title, notes, priority, estimate_minutes, para_item_id, due_date,
                    planned_date, planned_time, notify, repeat_rule, repeat_anchor_day
             FROM tasks WHERE id = ?1",
            params![completed_id],
            |r| {
                Ok(RepeatSource {
                    title: r.get(0)?,
                    notes: r.get(1)?,
                    priority: r.get(2)?,
                    estimate_minutes: r.get(3)?,
                    para_item_id: r.get(4)?,
                    due_date: r.get(5)?,
                    planned_date: r.get(6)?,
                    planned_time: r.get(7)?,
                    notify: r.get(8)?,
                    repeat_rule: r.get(9)?,
                    repeat_anchor_day: r.get(10)?,
                })
            },
        )
        .optional()?;
    let Some(src) = src else {
        return Ok(None);
    };
    let (Some(rule_raw), Some(pd_raw)) = (src.repeat_rule.as_deref(), src.planned_date.as_deref())
    else {
        return Ok(None);
    };
    let rule = parse_repeat_rule(rule_raw, 0)?;
    let planned_date = parse_iso_date(pd_raw).map_err(AppError::Internal)?;
    let due_date = src.due_date.as_deref().and_then(|s| parse_iso_date(s).ok());
    let today_str = local_day_bkk(now_iso).map_err(AppError::Internal)?;
    let today_bkk = parse_iso_date(&today_str).map_err(AppError::Internal)?;
    let anchor_u32 = src.repeat_anchor_day.and_then(|d| u32::try_from(d).ok());
    let (next_planned, next_due) =
        next_occurrence(planned_date, due_date, rule, anchor_u32, today_bkk);
    let next_id = Uuid::new_v5(&REPEAT_TASK_NS, completed_id.as_bytes()).to_string();
    if tx
        .query_row("SELECT 1 FROM tasks WHERE id = ?1", params![next_id], |r| {
            r.get::<_, i64>(0)
        })
        .optional()?
        .is_some()
    {
        return Ok(Some(next_id));
    }
    let next_anchor = (rule == RepeatRule::Monthly)
        .then_some(src.repeat_anchor_day)
        .flatten();
    let next_pd_str = next_planned.format("%Y-%m-%d").to_string();
    let next_due_str = next_due.map(|d| d.format("%Y-%m-%d").to_string());
    tx.execute(
        "INSERT INTO tasks (
            id, title, notes, status, priority, estimate_minutes,
            para_item_id, due_date, rev, created_at, completed_at,
            planned_date, planned_time, notify, repeat_rule, repeat_anchor_day, updated_at
         ) VALUES (?1, ?2, ?3, 'todo', ?4, ?5, ?6, ?7, 0, ?8, NULL, ?9, ?10, ?11, ?12, ?13, ?8)",
        params![
            next_id,
            src.title,
            src.notes,
            src.priority,
            src.estimate_minutes,
            src.para_item_id,
            next_due_str,
            now_iso,
            next_pd_str,
            src.planned_time,
            src.notify,
            rule.as_str(),
            next_anchor,
        ],
    )?;
    let items: Vec<(String, String, i64)> = {
        let mut stmt = tx.prepare(
            "SELECT id, title, position FROM task_items
             WHERE task_id = ?1 AND deleted_at IS NULL
             ORDER BY position ASC, created_at ASC",
        )?;
        stmt.query_map(params![completed_id], |r| {
            Ok((r.get(0)?, r.get(1)?, r.get(2)?))
        })?
        .collect::<Result<Vec<_>, _>>()?
    };
    for (old_id, title, position) in items {
        let key = format!("{next_id}:{old_id}");
        let new_item_id = Uuid::new_v5(&REPEAT_ITEM_NS, key.as_bytes()).to_string();
        tx.execute(
            "INSERT INTO task_items (id, task_id, title, position, done_at, created_at, updated_at)
             VALUES (?1, ?2, ?3, ?4, NULL, ?5, ?5)",
            params![new_item_id, next_id, title, position, now_iso],
        )?;
    }
    Ok(Some(next_id))
}
