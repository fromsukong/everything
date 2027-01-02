use crate::error::AppError;
use crate::features::routines::dto::RoutineView;
use rusqlite::types::Type;
use rusqlite::{Connection, OptionalExtension, Row, TransactionBehavior, params};

fn parse_days(raw: &str, col: usize) -> Result<Vec<u8>, rusqlite::Error> {
    serde_json::from_str::<Vec<u8>>(raw)
        .map_err(|err| rusqlite::Error::FromSqlConversionFailure(col, Type::Text, Box::new(err)))
}

fn map_row(r: &Row<'_>) -> Result<RoutineView, rusqlite::Error> {
    let days_json: String = r.get(3)?;
    Ok(RoutineView {
        id: r.get(0)?,
        title: r.get(1)?,
        color: r.get(2)?,
        days: parse_days(&days_json, 3)?,
        start_time: r.get(4)?,
        end_time: r.get(5)?,
    })
}

pub fn list_active(conn: &Connection) -> Result<Vec<RoutineView>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, title, color, days_json, start_time, end_time
         FROM routines
         WHERE deleted_at IS NULL
         ORDER BY start_time ASC, id ASC",
    )?;
    let rows = stmt.query_map([], map_row)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert(
    conn: &mut Connection,
    routine: &RoutineView,
    now_iso: &str,
    max_routines: usize,
) -> Result<RoutineView, AppError> {
    let days_json = serde_json::to_string(&routine.days)
        .map_err(|err| AppError::Internal(format!("serialize routine days failed: {err}")))?;
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let already_active = tx
        .query_row(
            "SELECT 1 FROM routines WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![routine.id],
            |r| r.get::<_, i64>(0),
        )
        .optional()?
        .is_some();
    if !already_active {
        let count: i64 = tx.query_row(
            "SELECT COUNT(*) FROM routines WHERE deleted_at IS NULL",
            [],
            |r| r.get(0),
        )?;
        if usize::try_from(count).unwrap_or(usize::MAX) >= max_routines {
            return Err(AppError::BadRequest(format!(
                "at most {max_routines} routines are allowed"
            )));
        }
    }
    tx.execute(
        "INSERT INTO routines (id, title, color, days_json, start_time, end_time, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, NULL)
         ON CONFLICT (id) DO UPDATE SET
           title = excluded.title,
           color = excluded.color,
           days_json = excluded.days_json,
           start_time = excluded.start_time,
           end_time = excluded.end_time,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![
            routine.id,
            routine.title,
            routine.color,
            days_json,
            routine.start_time,
            routine.end_time,
            now_iso,
        ],
    )?;
    tx.commit()?;
    Ok(routine.clone())
}

pub fn soft_delete(conn: &Connection, id: &str, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "UPDATE routines SET deleted_at = ?2, updated_at = ?2
         WHERE id = ?1 AND deleted_at IS NULL",
        params![id, now_iso],
    )?;
    Ok(())
}
