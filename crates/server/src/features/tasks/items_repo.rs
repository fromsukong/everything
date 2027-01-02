use crate::error::AppError;
use crate::features::tasks::repo::{TASK_COLS, map_task_row};
use everything_domain::{Task, TaskItem};
use rusqlite::types::Value as SqlValue;
use rusqlite::{
    Connection, ErrorCode, OptionalExtension, Transaction, TransactionBehavior, params,
};
use std::collections::HashMap;

pub const MAX_LIVE_ITEMS: i64 = 200;

#[derive(Debug)]
pub enum ItemOutcome {
    Ok { task: Box<Task>, created: bool },
    TaskNotFound,
    ItemNotFound,
    LimitExceeded,
    Conflict(&'static str),
}

pub(super) fn attach_items(conn: &Connection, tasks: &mut [Task]) -> Result<(), AppError> {
    if tasks.is_empty() {
        return Ok(());
    }
    let placeholders = std::iter::repeat_n("?", tasks.len())
        .collect::<Vec<_>>()
        .join(",");
    let sql = format!(
        "SELECT task_id, id, title, position, done_at
         FROM task_items
         WHERE deleted_at IS NULL AND task_id IN ({placeholders})
         ORDER BY task_id ASC, position ASC, created_at ASC"
    );
    let mut stmt = conn.prepare(&sql)?;
    let args = tasks
        .iter()
        .map(|t| SqlValue::from(t.id.clone()))
        .collect::<Vec<_>>();
    let mut by_task: HashMap<String, Vec<TaskItem>> = HashMap::new();
    let rows = stmt.query_map(rusqlite::params_from_iter(args), |r| {
        let task_id: String = r.get(0)?;
        let done_at: Option<String> = r.get(4)?;
        Ok((
            task_id,
            TaskItem {
                id: r.get(1)?,
                title: r.get(2)?,
                position: r.get(3)?,
                done: done_at.is_some(),
                done_at,
            },
        ))
    })?;
    for row in rows {
        let (task_id, item) = row?;
        by_task.entry(task_id).or_default().push(item);
    }
    for task in tasks.iter_mut() {
        task.items = by_task.remove(&task.id).unwrap_or_default();
    }
    Ok(())
}

pub(super) fn load_task_with_items(conn: &Connection, task_id: &str) -> Result<Task, AppError> {
    let mut task = conn.query_row(
        &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1"),
        params![task_id],
        map_task_row,
    )?;
    attach_items(conn, std::slice::from_mut(&mut task))?;
    Ok(task)
}

pub(super) fn insert_items(
    tx: &Transaction<'_>,
    task_id: &str,
    items: &[(String, String)],
    now_iso: &str,
) -> Result<(), AppError> {
    for (idx, (id, title)) in items.iter().enumerate() {
        let pos = i64::try_from(idx).unwrap_or(i64::MAX);
        tx.execute(
            "INSERT INTO task_items (id, task_id, title, position, done_at, created_at, updated_at)
             VALUES (?1, ?2, ?3, ?4, NULL, ?5, ?5)",
            params![id, task_id, title, pos, now_iso],
        )
        .map_err(|err| {
            if let rusqlite::Error::SqliteFailure(sqlite_err, _) = &err
                && sqlite_err.code == ErrorCode::ConstraintViolation
            {
                return AppError::Conflict("task item id already exists".to_string());
            }
            AppError::Db(err)
        })?;
    }
    Ok(())
}

pub fn add_item(
    conn: &mut Connection,
    task_id: &str,
    item_id: &str,
    title: &str,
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
    let existing_task_id: Option<String> = tx
        .query_row(
            "SELECT task_id FROM task_items WHERE id = ?1",
            params![item_id],
            |r| r.get(0),
        )
        .optional()?;
    if let Some(owner) = existing_task_id {
        if owner != task_id {
            tx.commit()?;
            return Ok(ItemOutcome::Conflict(
                "item id already belongs to another task",
            ));
        }
        let task = load_task_with_items(&tx, task_id)?;
        tx.commit()?;
        return Ok(ItemOutcome::Ok {
            task: Box::new(task),
            created: false,
        });
    }
    let live_count: i64 = tx.query_row(
        "SELECT COUNT(*) FROM task_items WHERE task_id = ?1 AND deleted_at IS NULL",
        params![task_id],
        |r| r.get(0),
    )?;
    if live_count >= MAX_LIVE_ITEMS {
        tx.commit()?;
        return Ok(ItemOutcome::LimitExceeded);
    }
    let next_pos: i64 = tx.query_row(
        "SELECT COALESCE(MAX(position), -1) + 1 FROM task_items WHERE task_id = ?1 AND deleted_at IS NULL",
        params![task_id],
        |r| r.get(0),
    )?;
    tx.execute(
        "INSERT INTO task_items (id, task_id, title, position, done_at, created_at, updated_at)
         VALUES (?1, ?2, ?3, ?4, NULL, ?5, ?5)",
        params![item_id, task_id, title, next_pos, now_iso],
    )?;
    tx.execute(
        "UPDATE tasks SET updated_at = ?1 WHERE id = ?2",
        params![now_iso, task_id],
    )?;
    let task = load_task_with_items(&tx, task_id)?;
    tx.commit()?;
    Ok(ItemOutcome::Ok {
        task: Box::new(task),
        created: true,
    })
}
