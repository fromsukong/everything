use crate::error::AppError;
use rusqlite::{Connection, params};
use std::fmt;

/// One raw event. `Debug` leaves the data out.
pub struct SignalRow {
    pub device_id: String,
    pub kind: String,
    pub at_ms: i64,
    pub data_json: String,
}

impl fmt::Debug for SignalRow {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SignalRow")
            .field("kind", &self.kind)
            .field("at_ms", &self.at_ms)
            .finish_non_exhaustive()
    }
}

/// Events of the kinds the timeline reads, oldest first. Notifications are never loaded.
pub fn list_signal_rows(
    conn: &Connection,
    from_ms: i64,
    to_ms: i64,
    limit: i64,
) -> Result<Vec<SignalRow>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT device_id, kind, occurred_ms, data_json
         FROM activity_events
         WHERE occurred_ms >= ?1 AND occurred_ms < ?2
           AND kind IN ('location', 'app', 'screen', 'laptop', 'web')
         ORDER BY occurred_ms ASC
         LIMIT ?3",
    )?;
    let rows = stmt.query_map(params![from_ms, to_ms, limit], |r| {
        Ok(SignalRow {
            device_id: r.get(0)?,
            kind: r.get(1)?,
            at_ms: r.get(2)?,
            data_json: r.get(3)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

/// `(start_iso, end_iso)` of live sleep sessions near the date range. The stored
/// offsets vary, so this only narrows by date and the caller compares instants.
pub fn list_sleep_bounds(
    conn: &Connection,
    from_date: &str,
    before_date: &str,
) -> Result<Vec<(String, String)>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT start_iso, end_iso FROM sleep_sessions
         WHERE deleted_at IS NULL AND end_iso >= ?1 AND start_iso < ?2",
    )?;
    let rows = stmt.query_map(params![from_date, before_date], |r| {
        Ok((r.get(0)?, r.get(1)?))
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
