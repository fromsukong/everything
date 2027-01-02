use crate::error::AppError;
use crate::features::tasks::items_repo::{ItemOutcome, load_task_with_items};
use everything_domain::Task;
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use serde::Serialize;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ItemSuggestion {
    pub title: String,
    pub count: i64,
    pub last_used_at: String,
}

pub fn patch_item(
    conn: &mut Connection,
    task_id: &str,
    item_id: &str,
    title: Option<&str>,
    done: Option<bool>,
    now_iso: &str,
) -> Result<ItemOutcome, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let task_exists: Option<i64> = tx
        .query_row(
            "SELECT 1 FROM tasks WHERE id = ?1 AND deleted_at IS NULL",
            params![task_id],
            |r| r.get(0),
        )
        .optional()?;
    if task_exists.is_none() {
        tx.commit()?;
        return Ok(ItemOutcome::TaskNotFound);
    }
    let existing: Option<(String, Option<String>)> = tx
        .query_row(
            "SELECT title, done_at FROM task_items
             WHERE id = ?1 AND task_id = ?2 AND deleted_at IS NULL",
            params![item_id, task_id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let Some((cur_title, cur_done_at)) = existing else {
        tx.commit()?;
        return Ok(ItemOutcome::ItemNotFound);
    };
    let next_title = title.unwrap_or(&cur_title);
    let next_done_at = match done {
        Some(true) => cur_done_at.as_deref().or(Some(now_iso)),
        Some(false) => None,
        None => cur_done_at.as_deref(),
    };
    if next_title != cur_title || next_done_at != cur_done_at.as_deref() {
        tx.execute(
            "UPDATE task_items SET title = ?1, done_at = ?2, updated_at = ?3
             WHERE id = ?4 AND task_id = ?5",
            params![next_title, next_done_at, now_iso, item_id, task_id],
        )?;
        tx.execute(
            "UPDATE tasks SET updated_at = ?1 WHERE id = ?2",
            params![now_iso, task_id],
        )?;
    }
    let task = load_task_with_items(&tx, task_id)?;
    tx.commit()?;
    Ok(ItemOutcome::Ok {
        task: Box::new(task),
        created: false,
    })
}

pub fn remove_item(
    conn: &mut Connection,
    task_id: &str,
    item_id: &str,
    now_iso: &str,
) -> Result<ItemOutcome, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let task_exists: Option<i64> = tx
        .query_row(
            "SELECT 1 FROM tasks WHERE id = ?1 AND deleted_at IS NULL",
            params![task_id],
            |r| r.get(0),
        )
        .optional()?;
    if task_exists.is_none() {
        tx.commit()?;
        return Ok(ItemOutcome::TaskNotFound);
    }
    let deleted_at: Option<Option<String>> = tx
        .query_row(
            "SELECT deleted_at FROM task_items WHERE id = ?1 AND task_id = ?2",
            params![item_id, task_id],
            |r| r.get(0),
        )
        .optional()?;
    let Some(cur_deleted) = deleted_at else {
        tx.commit()?;
        return Ok(ItemOutcome::ItemNotFound);
    };
    if cur_deleted.is_none() {
        tx.execute(
            "UPDATE task_items SET deleted_at = ?1, updated_at = ?1
             WHERE id = ?2 AND task_id = ?3",
            params![now_iso, item_id, task_id],
        )?;
        tx.execute(
            "UPDATE tasks SET updated_at = ?1 WHERE id = ?2",
            params![now_iso, task_id],
        )?;
    }
    let task = load_task_with_items(&tx, task_id)?;
    tx.commit()?;
    Ok(ItemOutcome::Ok {
        task: Box::new(task),
        created: false,
    })
}

pub fn item_suggestions(conn: &Connection, limit: i64) -> Result<Vec<ItemSuggestion>, AppError> {
    let mut stmt = conn.prepare_cached(
        "WITH ranked AS (
           SELECT
             title,
             LOWER(TRIM(title)) AS norm,
             COUNT(*) OVER (PARTITION BY LOWER(TRIM(title))) AS use_count,
             MAX(updated_at) OVER (PARTITION BY LOWER(TRIM(title))) AS last_used,
             ROW_NUMBER() OVER (
               PARTITION BY LOWER(TRIM(title))
               ORDER BY updated_at DESC, created_at DESC, id ASC
             ) AS rn
           FROM task_items
         )
         SELECT title, use_count, last_used
         FROM ranked
         WHERE rn = 1
         ORDER BY use_count DESC, last_used DESC, norm ASC
         LIMIT ?1",
    )?;
    let rows = stmt.query_map(params![limit], |r| {
        Ok(ItemSuggestion {
            title: r.get(0)?,
            count: r.get(1)?,
            last_used_at: r.get(2)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn reschedule(
    conn: &mut Connection,
    task_id: &str,
    planned_date: &str,
    planned_time: Option<Option<&str>>,
    anchor_day: i64,
    now_iso: &str,
) -> Result<Option<Task>, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let existing: Option<(Option<String>, Option<String>, Option<String>)> = tx
        .query_row(
            "SELECT planned_date, planned_time, repeat_rule FROM tasks WHERE id = ?1 AND deleted_at IS NULL",
            params![task_id],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
        )
        .optional()?;
    let Some((cur_pd, cur_pt, cur_rule)) = existing else {
        tx.commit()?;
        return Ok(None);
    };
    let next_pt = planned_time.unwrap_or(cur_pt.as_deref());
    if cur_pd.as_deref() != Some(planned_date) || cur_pt.as_deref() != next_pt {
        let next_anchor = (cur_rule.as_deref() == Some("monthly")).then_some(anchor_day);
        tx.execute(
            "UPDATE tasks SET planned_date = ?1, planned_time = ?2, repeat_anchor_day = ?3,
                 rev = rev + 1, updated_at = ?4 WHERE id = ?5",
            params![planned_date, next_pt, next_anchor, now_iso, task_id],
        )?;
    }
    let task = load_task_with_items(&tx, task_id)?;
    tx.commit()?;
    Ok(Some(task))
}
