use crate::error::AppError;
use rusqlite::{Connection, params};
use std::fmt;

/// One raw activity event row. `Debug` leaves the payload out.
pub struct HabitEventRow {
    pub device_id: String,
    pub id: String,
    pub kind: String,
    pub at_ms: i64,
    pub data_json: String,
}

impl fmt::Debug for HabitEventRow {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HabitEventRow")
            .field("kind", &self.kind)
            .field("at_ms", &self.at_ms)
            .finish_non_exhaustive()
    }
}

pub fn list_events_by_kinds(
    conn: &Connection,
    kinds: &[&str],
    from_ms: i64,
    to_ms: i64,
    limit: i64,
) -> Result<Vec<HabitEventRow>, AppError> {
    if kinds.is_empty() {
        return Ok(Vec::new());
    }
    let placeholders = std::iter::repeat_n("?", kinds.len())
        .collect::<Vec<_>>()
        .join(", ");
    let sql = format!(
        "SELECT device_id, id, kind, occurred_ms, data_json
         FROM activity_events
         WHERE kind IN ({placeholders}) AND occurred_ms >= ? AND occurred_ms < ?
         ORDER BY occurred_ms ASC, id ASC
         LIMIT ?"
    );
    let mut stmt = conn.prepare(&sql)?;
    let mut bound: Vec<&dyn rusqlite::ToSql> = Vec::with_capacity(kinds.len() + 3);
    for k in kinds {
        bound.push(k);
    }
    bound.push(&from_ms);
    bound.push(&to_ms);
    bound.push(&limit);
    let rows = stmt.query_map(bound.as_slice(), |r| {
        Ok(HabitEventRow {
            device_id: r.get(0)?,
            id: r.get(1)?,
            kind: r.get(2)?,
            at_ms: r.get(3)?,
            data_json: r.get(4)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

/// Distinct Asia/Bangkok dates that have any phone activity event in `[from_ms, to_ms)`.
pub fn list_phone_data_days(
    conn: &Connection,
    from_ms: i64,
    to_ms: i64,
) -> Result<Vec<String>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT DISTINCT date((occurred_ms / 1000) + 25200, 'unixepoch')
         FROM activity_events
         WHERE kind NOT IN ('laptop', 'web')
           AND occurred_ms >= ?1 AND occurred_ms < ?2",
    )?;
    let rows = stmt.query_map(params![from_ms, to_ms], |r| r.get::<_, String>(0))?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
