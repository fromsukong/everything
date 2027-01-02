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

/// Newest first, so a result cut off at `limit` loses the oldest rows.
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
         ORDER BY occurred_ms DESC, id ASC
         LIMIT ?"
    );
    let mut stmt = conn.prepare_cached(&sql)?;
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

/// Reads each window on its own, so a long span never shares one limit across all its nights.
pub fn list_events_in_windows(
    conn: &Connection,
    kinds: &[&str],
    windows: &[(i64, i64)],
    per_window: i64,
) -> Result<Vec<HabitEventRow>, AppError> {
    let mut rows = Vec::new();
    for &(from_ms, to_ms) in windows {
        rows.extend(list_events_by_kinds(
            conn, kinds, from_ms, to_ms, per_window,
        )?);
    }
    Ok(rows)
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
