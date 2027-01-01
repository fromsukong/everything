use crate::error::AppError;
use everything_domain::{Task, TaskStatus};
use rusqlite::types::Type;
use rusqlite::{Connection, ErrorCode, OptionalExtension, params};

#[derive(Debug)]
pub enum CompleteOutcome {
    Completed(i64),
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
        other => {
            let msg = format!("invalid task status: {other}");
            Err(rusqlite::Error::FromSqlConversionFailure(
                col,
                Type::Text,
                Box::new(std::io::Error::new(std::io::ErrorKind::InvalidData, msg)),
            ))
        }
    }
}

fn status_str(status: TaskStatus) -> &'static str {
    match status {
        TaskStatus::Inbox => "inbox",
        TaskStatus::Todo => "todo",
        TaskStatus::Doing => "doing",
        TaskStatus::Done => "done",
        TaskStatus::Archived => "archived",
    }
}

pub fn list(conn: &Connection, limit: i64) -> Result<Vec<Task>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, title, notes, status, priority, estimate_minutes, para_item_id,
                due_date, rev, created_at, completed_at, updated_at
         FROM tasks
         WHERE deleted_at IS NULL AND status != 'archived'
         ORDER BY priority ASC, due_date IS NULL, due_date ASC
         LIMIT ?1",
    )?;
    let rows = stmt.query_map(params![limit], |r| {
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
            updated_at: r.get(11)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn insert(conn: &Connection, task: &Task) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached(
        "INSERT INTO tasks (
            id, title, notes, status, priority, estimate_minutes,
            para_item_id, due_date, rev, created_at, completed_at, updated_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, 0, ?9, NULL, ?10)",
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
        task.updated_at,
    ])
    .map_err(|err| {
        if let rusqlite::Error::SqliteFailure(sqlite_err, _) = &err
            && sqlite_err.code == ErrorCode::ConstraintViolation
            && sqlite_err.extended_code == rusqlite::ffi::SQLITE_CONSTRAINT_FOREIGNKEY
        {
            return AppError::BadRequest("referenced paraItemId does not exist".to_string());
        }
        AppError::Db(err)
    })?;
    Ok(())
}

pub fn complete(
    conn: &mut Connection,
    id: &str,
    expected_rev: i64,
    now_iso: &str,
) -> Result<CompleteOutcome, AppError> {
    let tx = conn.transaction()?;
    let changed = {
        let mut stmt = tx.prepare_cached(
            "UPDATE tasks
             SET status = 'done', rev = rev + 1, completed_at = ?1, updated_at = ?1
             WHERE id = ?2 AND rev = ?3 AND deleted_at IS NULL",
        )?;
        stmt.execute(params![now_iso, id, expected_rev])?
    };
    if changed > 0 {
        tx.commit()?;
        return Ok(CompleteOutcome::Completed(expected_rev + 1));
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
        Some(rev) => Ok(CompleteOutcome::RevisionMismatch(rev)),
        None => Ok(CompleteOutcome::NotFound),
    }
}
