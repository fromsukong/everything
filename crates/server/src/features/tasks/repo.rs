use crate::error::AppError;
use everything_domain::{Task, TaskStatus};
use rusqlite::types::Type;
use rusqlite::{Connection, ErrorCode, OptionalExtension, Row, params};

pub(super) const TASK_COLS: &str = "id, title, notes, status, priority, estimate_minutes, \
    para_item_id, due_date, rev, created_at, completed_at, \
    external_source, external_id, external_url, updated_at";

#[derive(Debug)]
pub enum RevOutcome {
    Updated(i64),
    NotFound,
    RevisionMismatch(i64),
}

fn parse_status(raw: &str, col: usize) -> Result<TaskStatus, rusqlite::Error> {
    match raw {
        "inbox" => Ok(TaskStatus::Inbox),
        "todo" => Ok(TaskStatus::Todo),
        "doing" => Ok(TaskStatus::Doing),
        "done" => Ok(TaskStatus::Done),
        "archived" => Ok(TaskStatus::Archived),
        other => Err(rusqlite::Error::FromSqlConversionFailure(
            col,
            Type::Text,
            Box::new(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                format!("invalid task status: {other}"),
            )),
        )),
    }
}

pub(super) fn status_str(status: TaskStatus) -> &'static str {
    match status {
        TaskStatus::Inbox => "inbox",
        TaskStatus::Todo => "todo",
        TaskStatus::Doing => "doing",
        TaskStatus::Done => "done",
        TaskStatus::Archived => "archived",
    }
}

pub(super) fn map_task_row(r: &Row<'_>) -> Result<Task, rusqlite::Error> {
    Ok(Task {
        id: r.get(0)?,
        title: r.get(1)?,
        notes: r.get(2)?,
        status: parse_status(&r.get::<_, String>(3)?, 3)?,
        priority: r.get(4)?,
        estimate_minutes: r.get(5)?,
        para_item_id: r.get(6)?,
        due_date: r.get(7)?,
        rev: r.get(8)?,
        created_at: r.get(9)?,
        completed_at: r.get(10)?,
        external_source: r.get(11)?,
        external_id: r.get(12)?,
        external_url: r.get(13)?,
        updated_at: r.get(14)?,
    })
}

pub(super) fn map_task_constraint(err: rusqlite::Error) -> AppError {
    if let rusqlite::Error::SqliteFailure(sqlite_err, _) = &err
        && sqlite_err.code == ErrorCode::ConstraintViolation
    {
        return match sqlite_err.extended_code {
            rusqlite::ffi::SQLITE_CONSTRAINT_FOREIGNKEY => {
                AppError::BadRequest("referenced paraItemId does not exist".to_string())
            }
            rusqlite::ffi::SQLITE_CONSTRAINT_UNIQUE => AppError::Conflict(
                "task with externalSource and externalId already exists".to_string(),
            ),
            _ => AppError::Conflict("task constraint conflict".to_string()),
        };
    }
    AppError::Db(err)
}

pub fn list(
    conn: &Connection,
    status: Option<TaskStatus>,
    para_item_id: Option<&str>,
    limit: i64,
) -> Result<Vec<Task>, AppError> {
    let status_param = status.map(status_str);
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {TASK_COLS} FROM tasks
         WHERE deleted_at IS NULL
           AND ((?1 IS NULL AND status != 'archived') OR status = ?1)
           AND (?2 IS NULL OR para_item_id = ?2)
         ORDER BY priority ASC, due_date IS NULL, due_date ASC
         LIMIT ?3"
    ))?;
    let rows = stmt.query_map(params![status_param, para_item_id, limit], map_task_row)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn open_summary(conn: &Connection) -> Result<(Vec<Task>, i64, i64), AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {TASK_COLS} FROM tasks
         WHERE deleted_at IS NULL AND status IN ('inbox', 'todo', 'doing')
         ORDER BY priority ASC, due_date IS NULL, due_date ASC
         LIMIT 5"
    ))?;
    let top_tasks = stmt
        .query_map([], map_task_row)?
        .collect::<Result<Vec<_>, _>>()?;
    let inbox_count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM tasks WHERE deleted_at IS NULL AND status = 'inbox'",
        [],
        |r| r.get(0),
    )?;
    let open_count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM tasks
         WHERE deleted_at IS NULL AND status IN ('inbox', 'todo', 'doing')",
        [],
        |r| r.get(0),
    )?;
    Ok((top_tasks, inbox_count, open_count))
}

pub fn insert(conn: &Connection, task: &Task) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached(
        "INSERT INTO tasks (
            id, title, notes, status, priority, estimate_minutes,
            para_item_id, due_date, rev, created_at, completed_at,
            external_source, external_id, external_url, updated_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 0, ?9, ?10, ?11, ?12, ?13, ?14)",
    )?;
    let created_at = task.created_at.as_deref().unwrap_or(&task.updated_at);
    stmt.execute(params![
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
    ])
    .map_err(map_task_constraint)?;
    Ok(())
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
    let changed = {
        let mut stmt = tx.prepare_cached(
            "UPDATE tasks
             SET status = ?1, rev = rev + 1, completed_at = ?2, updated_at = ?3
             WHERE id = ?4 AND rev = ?5 AND deleted_at IS NULL",
        )?;
        stmt.execute(params![
            status_str(next_status),
            completed_at,
            now_iso,
            id,
            expected_rev,
        ])?
    };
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
