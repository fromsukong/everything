use crate::error::AppError;
use crate::features::habits::validate::ValidatedHabitInput;
use everything_domain::{HabitDefinition, HabitKind, HabitParams};
use rusqlite::{Connection, OptionalExtension, Row, params};
use std::fmt;

pub struct RawHabitRow {
    pub id: String,
    pub name: String,
    pub kind: String,
    pub params_json: String,
    pub per_week: i64,
    pub created_at: String,
}

impl fmt::Debug for RawHabitRow {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RawHabitRow")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .finish_non_exhaustive()
    }
}

fn map_habit(r: &Row<'_>) -> Result<RawHabitRow, rusqlite::Error> {
    Ok(RawHabitRow {
        id: r.get(0)?,
        name: r.get(1)?,
        kind: r.get(2)?,
        params_json: r.get(3)?,
        per_week: r.get(4)?,
        created_at: r.get(5)?,
    })
}

pub fn decode_habit(row: RawHabitRow) -> Result<HabitDefinition, AppError> {
    let kind = match row.kind.as_str() {
        "nfc" => HabitKind::Nfc,
        "workout" => HabitKind::Workout,
        "sleep" => HabitKind::Sleep,
        "steps" => HabitKind::Steps,
        _ => return Err(AppError::Internal("stored habit kind is invalid".into())),
    };
    let params: HabitParams = serde_json::from_str(&row.params_json)
        .map_err(|_| AppError::Internal("stored habit params are invalid JSON".into()))?;
    let per_week = u8::try_from(row.per_week)
        .ok()
        .filter(|n| (1..=7).contains(n))
        .ok_or_else(|| AppError::Internal("stored habit per_week is invalid".into()))?;
    Ok(HabitDefinition {
        id: row.id,
        name: row.name,
        kind,
        params,
        per_week,
        created_at: row.created_at,
    })
}

pub fn list_active_habits(conn: &Connection) -> Result<Vec<RawHabitRow>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, name, kind, params, per_week, created_at
         FROM habits
         WHERE deleted_at IS NULL
         ORDER BY created_at ASC, id ASC",
    )?;
    let rows = stmt.query_map([], map_habit)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_habit(
    conn: &mut Connection,
    input: &ValidatedHabitInput,
    now_iso: &str,
) -> Result<(RawHabitRow, bool), AppError> {
    let tx = conn.transaction()?;
    let existing: Option<(String, Option<String>)> = tx
        .query_row(
            "SELECT created_at, deleted_at FROM habits WHERE id = ?1",
            params![input.id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let (created_at, created) = match existing {
        Some((prev_created, None)) => {
            tx.execute(
                "UPDATE habits
                 SET name = ?1, kind = ?2, params = ?3, per_week = ?4, updated_at = ?5
                 WHERE id = ?6",
                params![
                    input.name,
                    input.kind.as_str(),
                    input.params_json,
                    i64::from(input.per_week),
                    now_iso,
                    input.id,
                ],
            )?;
            (prev_created, false)
        }
        Some((_, Some(_))) => {
            tx.execute(
                "UPDATE habits
                 SET name = ?1, kind = ?2, params = ?3, per_week = ?4,
                     created_at = ?5, updated_at = ?5, deleted_at = NULL
                 WHERE id = ?6",
                params![
                    input.name,
                    input.kind.as_str(),
                    input.params_json,
                    i64::from(input.per_week),
                    now_iso,
                    input.id,
                ],
            )?;
            (now_iso.to_string(), true)
        }
        None => {
            tx.execute(
                "INSERT INTO habits (
                   id, name, kind, params, per_week, created_at, updated_at, deleted_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?6, NULL)",
                params![
                    input.id,
                    input.name,
                    input.kind.as_str(),
                    input.params_json,
                    i64::from(input.per_week),
                    now_iso,
                ],
            )?;
            (now_iso.to_string(), true)
        }
    };
    tx.commit()?;
    Ok((
        RawHabitRow {
            id: input.id.clone(),
            name: input.name.clone(),
            kind: input.kind.as_str().to_string(),
            params_json: input.params_json.clone(),
            per_week: i64::from(input.per_week),
            created_at,
        },
        created,
    ))
}

pub fn soft_delete_habit(conn: &mut Connection, id: &str, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "UPDATE habits SET deleted_at = ?1, updated_at = ?1
         WHERE id = ?2 AND deleted_at IS NULL",
        params![now_iso, id],
    )?;
    Ok(())
}
