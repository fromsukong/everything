use crate::error::AppError;
use crate::features::tasks::filter::StatusFilter;
use crate::features::tasks::items_repo::{attach_items, insert_items, load_task_with_items};
pub(super) use crate::features::tasks::mapper::{
    map_task_constraint, map_task_row, parse_status, status_str,
};
use everything_domain::{RepeatRule, Task, TaskStatus};
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};

pub(super) const TASK_COL_COUNT: usize = 19;
pub(super) const TASK_COLS: &str = "id, title, notes, status, priority, estimate_minutes, \
    para_item_id, due_date, rev, created_at, completed_at, \
    external_source, external_id, external_url, updated_at, \
    planned_date, planned_time, notify, repeat_rule";

#[derive(Debug)]
pub enum RevOutcome {
    Updated(i64),
    NotFound,
    RevisionMismatch(i64),
}

pub fn list(
    conn: &Connection,
    filter: StatusFilter,
    para_item_id: Option<&str>,
    limit: i64,
) -> Result<Vec<Task>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {TASK_COLS} FROM tasks
         WHERE deleted_at IS NULL
           AND ((status = 'inbox' AND ?1 = 1)
             OR (status = 'todo' AND ?2 = 1)
             OR (status = 'doing' AND ?3 = 1)
             OR (status = 'done' AND ?4 = 1)
             OR (status = 'archived' AND ?5 = 1))
           AND (?6 IS NULL OR para_item_id = ?6)
         ORDER BY priority ASC, due_date IS NULL, due_date ASC
         LIMIT ?7"
    ))?;
    let rows = stmt.query_map(
        params![
            i64::from(filter.inbox),
            i64::from(filter.todo),
            i64::from(filter.doing),
            i64::from(filter.done),
            i64::from(filter.archived),
            para_item_id,
            limit
        ],
        map_task_row,
    )?;
    let mut tasks = rows.collect::<Result<Vec<_>, _>>()?;
    attach_items(conn, &mut tasks)?;
    Ok(tasks)
}

pub fn get_by_id(conn: &Connection, id: &str) -> Result<Option<Task>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {TASK_COLS} FROM tasks WHERE id = ?1 AND deleted_at IS NULL LIMIT 1"
    ))?;
    let mut task = stmt.query_row(params![id], map_task_row).optional()?;
    if let Some(ref mut t) = task {
        attach_items(conn, std::slice::from_mut(t))?;
    }
    Ok(task)
}

pub fn open_summary(conn: &Connection) -> Result<(Vec<Task>, i64, i64), AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {TASK_COLS} FROM tasks
         WHERE deleted_at IS NULL AND status IN ('inbox', 'todo', 'doing')
         ORDER BY priority ASC, due_date IS NULL, due_date ASC
         LIMIT 5"
    ))?;
    let mut top_tasks = stmt
        .query_map([], map_task_row)?
        .collect::<Result<Vec<_>, _>>()?;
    attach_items(conn, &mut top_tasks)?;
    let inbox_count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM tasks WHERE deleted_at IS NULL AND status = 'inbox'",
        [],
        |r| r.get(0),
    )?;
    let open_count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM tasks WHERE deleted_at IS NULL AND status IN ('inbox', 'todo', 'doing')",
        [],
        |r| r.get(0),
    )?;
    Ok((top_tasks, inbox_count, open_count))
}

pub fn insert_or_get(
    conn: &mut Connection,
    task: &Task,
    repeat_anchor_day: Option<i64>,
    items: &[(String, String)],
    check_existing: bool,
) -> Result<(Task, bool), AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    if check_existing
        && tx
            .query_row("SELECT 1 FROM tasks WHERE id = ?1", params![task.id], |r| {
                r.get::<_, i64>(0)
            })
            .optional()?
            .is_some()
    {
        let existing = load_task_with_items(&tx, &task.id)?;
        tx.commit()?;
        return Ok((existing, false));
    }
    let created_at = task.created_at.as_deref().unwrap_or(&task.updated_at);
    let repeat_str = task.repeat.map(RepeatRule::as_str);
    tx.execute(
        "INSERT INTO tasks (
            id, title, notes, status, priority, estimate_minutes,
            para_item_id, due_date, rev, created_at, completed_at,
            external_source, external_id, external_url, updated_at,
            planned_date, planned_time, notify, repeat_rule, repeat_anchor_day
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 0, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19)",
        params![
            task.id,
            task.title,
            task.notes,
            status_str(task.status),
            task.priority,
            task.estimate_minutes,
            task.para_item_id,
            task.due_date,
            created_at,
            task.completed_at,
            task.external_source,
            task.external_id,
            task.external_url,
            task.updated_at,
            task.planned_date,
            task.planned_time,
            i64::from(task.notify),
            repeat_str,
            repeat_anchor_day,
        ],
    )
    .map_err(map_task_constraint)?;
    insert_items(&tx, &task.id, items, created_at)?;
    let saved = load_task_with_items(&tx, &task.id)?;
    tx.commit()?;
    Ok((saved, true))
}

pub fn set_status_with_rev(
    conn: &mut Connection,
    id: &str,
    expected_rev: i64,
    next_status: TaskStatus,
    now_iso: &str,
) -> Result<RevOutcome, AppError> {
    let completed_at = (next_status == TaskStatus::Done).then_some(now_iso);
    let tx = conn.transaction()?;
    let changed = tx.execute(
        "UPDATE tasks SET status = ?1, rev = rev + 1, completed_at = ?2, updated_at = ?3
         WHERE id = ?4 AND rev = ?5 AND deleted_at IS NULL",
        params![
            status_str(next_status),
            completed_at,
            now_iso,
            id,
            expected_rev
        ],
    )?;
    if changed > 0 {
        tx.commit()?;
        return Ok(RevOutcome::Updated(expected_rev + 1));
    }
    let current_rev: Option<i64> = tx
        .query_row(
            "SELECT rev FROM tasks WHERE id = ?1 AND deleted_at IS NULL",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    tx.commit()?;
    match current_rev {
        Some(rev) => Ok(RevOutcome::RevisionMismatch(rev)),
        None => Ok(RevOutcome::NotFound),
    }
}
