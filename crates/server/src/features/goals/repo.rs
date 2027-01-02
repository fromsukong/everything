use crate::error::AppError;
pub use crate::features::goals::mapper::{DecodedGoal, RawGoalRow, decode_goal};
use crate::features::goals::mapper::{map_goal, resolve_steps_json};
use crate::features::goals::validate::ValidatedGoalInput;
use everything_domain::GoalStatus;
use rusqlite::{Connection, OptionalExtension, params};

const GOAL_COLS: &str = "id, title, note, area_id, start_date, target_date, \
    measure_kind, measure_params, steps, status, created_at";

pub fn area_exists(conn: &Connection, id: &str) -> Result<bool, AppError> {
    let found: Option<i64> = conn
        .query_row(
            "SELECT 1 FROM para_items WHERE id = ?1 AND type = 'area' AND deleted_at IS NULL LIMIT 1",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    Ok(found.is_some())
}

pub fn habit_exists(conn: &Connection, id: &str) -> Result<bool, AppError> {
    let found: Option<i64> = conn
        .query_row(
            "SELECT 1 FROM habits WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    Ok(found.is_some())
}

pub fn list_goals(conn: &Connection) -> Result<Vec<RawGoalRow>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {GOAL_COLS} FROM goals
         WHERE deleted_at IS NULL
         ORDER BY CASE status WHEN 'active' THEN 0 WHEN 'done' THEN 1 ELSE 2 END,
                  created_at ASC, id ASC"
    ))?;
    let rows = stmt.query_map([], map_goal)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_goal(
    conn: &mut Connection,
    input: &ValidatedGoalInput,
    now_iso: &str,
) -> Result<(RawGoalRow, bool), AppError> {
    let tx = conn.transaction()?;
    let existing: Option<(Option<String>, String)> = tx
        .query_row(
            "SELECT deleted_at, steps FROM goals WHERE id = ?1",
            params![input.id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let created = match existing {
        Some((None, stored_steps)) => {
            let steps_json = resolve_steps_json(&input.steps, Some(&stored_steps))?;
            tx.execute(
                "UPDATE goals SET title = ?1, note = ?2, area_id = ?3, start_date = ?4,
                    target_date = ?5, measure_kind = ?6, measure_params = ?7, steps = ?8,
                    updated_at = ?9
                 WHERE id = ?10",
                params![
                    input.title,
                    input.note,
                    input.area_id,
                    input.start_date,
                    input.target_date,
                    input.measure.kind_str(),
                    input.measure_params_json,
                    steps_json,
                    now_iso,
                    input.id,
                ],
            )?;
            false
        }
        Some((Some(_), _)) => {
            let steps_json = resolve_steps_json(&input.steps, None)?;
            tx.execute(
                "UPDATE goals SET title = ?1, note = ?2, area_id = ?3, start_date = ?4,
                    target_date = ?5, measure_kind = ?6, measure_params = ?7, steps = ?8,
                    status = 'active', created_at = ?9, updated_at = ?9, deleted_at = NULL
                 WHERE id = ?10",
                params![
                    input.title,
                    input.note,
                    input.area_id,
                    input.start_date,
                    input.target_date,
                    input.measure.kind_str(),
                    input.measure_params_json,
                    steps_json,
                    now_iso,
                    input.id,
                ],
            )?;
            true
        }
        None => {
            let steps_json = resolve_steps_json(&input.steps, None)?;
            tx.execute(
                "INSERT INTO goals (
                    id, title, note, area_id, start_date, target_date,
                    measure_kind, measure_params, steps, status, created_at, updated_at, deleted_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 'active', ?10, ?10, NULL)",
                params![
                    input.id,
                    input.title,
                    input.note,
                    input.area_id,
                    input.start_date,
                    input.target_date,
                    input.measure.kind_str(),
                    input.measure_params_json,
                    steps_json,
                    now_iso,
                ],
            )?;
            true
        }
    };
    let saved = tx.query_row(
        &format!("SELECT {GOAL_COLS} FROM goals WHERE id = ?1"),
        params![input.id],
        map_goal,
    )?;
    tx.commit()?;
    Ok((saved, created))
}

pub fn set_status(
    conn: &mut Connection,
    id: &str,
    status: GoalStatus,
    now_iso: &str,
) -> Result<Option<RawGoalRow>, AppError> {
    let tx = conn.transaction()?;
    let changed = tx.execute(
        "UPDATE goals SET status = ?1, updated_at = ?2 WHERE id = ?3 AND deleted_at IS NULL",
        params![status.as_str(), now_iso, id],
    )?;
    let row = if changed > 0 {
        tx.query_row(
            &format!("SELECT {GOAL_COLS} FROM goals WHERE id = ?1"),
            params![id],
            map_goal,
        )
        .optional()?
    } else {
        None
    };
    tx.commit()?;
    Ok(row)
}

pub fn soft_delete_goal(conn: &mut Connection, id: &str, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "UPDATE goals SET deleted_at = ?1, updated_at = ?1 WHERE id = ?2 AND deleted_at IS NULL",
        params![now_iso, id],
    )?;
    Ok(())
}
