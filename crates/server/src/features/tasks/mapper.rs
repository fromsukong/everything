use crate::error::AppError;
use everything_domain::{Task, TaskStatus};
use rusqlite::types::Type;
use rusqlite::{ErrorCode, Row};

pub(super) fn parse_status(raw: &str, col: usize) -> Result<TaskStatus, rusqlite::Error> {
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
