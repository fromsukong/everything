use crate::error::AppError;
use crate::features::activity::dto::{ActivityEventView, DayBounds, ValidatedActivityEvent};
use rusqlite::{Connection, params};
use serde_json::Value;

pub fn insert_batch(
    conn: &mut Connection,
    device_id: &str,
    events: &[ValidatedActivityEvent],
    received_at: &str,
) -> Result<(usize, usize), AppError> {
    let tx = conn.transaction()?;
    let mut accepted = 0usize;
    let mut duplicates = 0usize;
    {
        let mut stmt = tx.prepare(
            "INSERT OR IGNORE INTO activity_events (
               device_id, id, kind, occurred_at, occurred_ms, data_json, received_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
        )?;
        for ev in events {
            let changed = stmt.execute(params![
                device_id,
                ev.id,
                ev.kind,
                ev.occurred_at,
                ev.occurred_ms,
                ev.data_json,
                received_at,
            ])?;
            if changed == 1 {
                accepted += 1;
            } else {
                duplicates += 1;
            }
        }
    }
    tx.commit()?;
    Ok((accepted, duplicates))
}

fn map_event_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<(String, String, String, String)> {
    Ok((row.get(0)?, row.get(1)?, row.get(2)?, row.get(3)?))
}

pub fn list_events(
    conn: &Connection,
    bounds: &DayBounds,
    kind: Option<&str>,
    limit: i64,
) -> Result<(Vec<ActivityEventView>, bool), AppError> {
    let fetch_limit = limit.saturating_add(1);
    let raw_rows: Vec<(String, String, String, String)> = match kind {
        Some(k) => {
            let mut stmt = conn.prepare(
                "SELECT id, kind, occurred_at, data_json
                 FROM activity_events
                 WHERE kind = ?1 AND occurred_ms >= ?2 AND occurred_ms < ?3
                 ORDER BY occurred_ms ASC, id ASC
                 LIMIT ?4",
            )?;
            let rows = stmt.query_map(
                params![k, bounds.start_ms, bounds.end_ms, fetch_limit],
                map_event_row,
            )?;
            rows.collect::<Result<Vec<_>, _>>()?
        }
        None => {
            let mut stmt = conn.prepare(
                "SELECT id, kind, occurred_at, data_json
                 FROM activity_events
                 WHERE occurred_ms >= ?1 AND occurred_ms < ?2
                 ORDER BY occurred_ms ASC, id ASC
                 LIMIT ?3",
            )?;
            let rows = stmt.query_map(
                params![bounds.start_ms, bounds.end_ms, fetch_limit],
                map_event_row,
            )?;
            rows.collect::<Result<Vec<_>, _>>()?
        }
    };

    let limit_usize = usize::try_from(limit).unwrap_or(0);
    let truncated = raw_rows.len() > limit_usize;
    let mut events = Vec::with_capacity(raw_rows.len().min(limit_usize));
    for (id, kind, occurred_at, data_json) in raw_rows.into_iter().take(limit_usize) {
        let data: Value = serde_json::from_str(&data_json)
            .map_err(|_| AppError::Internal("stored activity event data is invalid JSON".into()))?;
        events.push(ActivityEventView {
            id,
            kind,
            occurred_at,
            data,
        });
    }
    Ok((events, truncated))
}
