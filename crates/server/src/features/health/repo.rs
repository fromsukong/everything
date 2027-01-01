use crate::error::AppError;
use everything_domain::{
    SleepNight, SleepSession, derive_sleep_night_for_session, derive_sleep_nights,
};
use rusqlite::{Connection, OptionalExtension, Row, params};

const SESSION_COLS: &str = "id, device_id, external_id, start_iso, end_iso, \
    awake_minutes, deep_minutes, rem_minutes, source, updated_at, deleted_at";

fn map_session(r: &Row<'_>) -> Result<SleepSession, rusqlite::Error> {
    Ok(SleepSession {
        id: r.get(0)?,
        device_id: r.get(1)?,
        external_id: r.get(2)?,
        start_iso: r.get(3)?,
        end_iso: r.get(4)?,
        awake_minutes: r.get(5)?,
        deep_minutes: r.get(6)?,
        rem_minutes: r.get(7)?,
        source: r.get(8)?,
        updated_at: r.get(9)?,
        deleted_at: r.get(10)?,
    })
}

fn load_active_sessions(conn: &Connection) -> Result<Vec<SleepSession>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {SESSION_COLS} FROM sleep_sessions WHERE deleted_at IS NULL ORDER BY start_iso ASC"
    ))?;
    let rows = stmt.query_map([], map_session)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn list_sleep(conn: &Connection, limit: i64) -> Result<Vec<SleepNight>, AppError> {
    let sessions = load_active_sessions(conn)?;
    let mut nights = derive_sleep_nights(&sessions);
    if let Ok(cap) = usize::try_from(limit.max(0)) {
        nights.truncate(cap);
    }
    Ok(nights)
}

pub fn upsert_sleep_session(
    conn: &mut Connection,
    session: &SleepSession,
) -> Result<(SleepNight, bool), AppError> {
    let tx = conn.transaction()?;
    let existing_id: Option<String> = tx
        .query_row(
            "SELECT id FROM sleep_sessions WHERE device_id = ?1 AND external_id = ?2",
            params![session.device_id, session.external_id],
            |r| r.get(0),
        )
        .optional()?;
    let (id, created) = match existing_id {
        Some(id) => {
            tx.execute(
                "UPDATE sleep_sessions
                 SET start_iso = ?1, end_iso = ?2, awake_minutes = ?3,
                     deep_minutes = ?4, rem_minutes = ?5, source = ?6,
                     updated_at = ?7, deleted_at = NULL
                 WHERE id = ?8",
                params![
                    session.start_iso,
                    session.end_iso,
                    session.awake_minutes,
                    session.deep_minutes,
                    session.rem_minutes,
                    session.source,
                    session.updated_at,
                    id,
                ],
            )?;
            (id, false)
        }
        None => {
            tx.execute(
                "INSERT INTO sleep_sessions (
                    id, device_id, external_id, start_iso, end_iso,
                    awake_minutes, deep_minutes, rem_minutes, source, updated_at, deleted_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, NULL)",
                params![
                    session.id,
                    session.device_id,
                    session.external_id,
                    session.start_iso,
                    session.end_iso,
                    session.awake_minutes,
                    session.deep_minutes,
                    session.rem_minutes,
                    session.source,
                    session.updated_at,
                ],
            )?;
            (session.id.clone(), true)
        }
    };
    let sessions = load_active_sessions(&tx)?;
    let night = derive_sleep_night_for_session(&sessions, &id)
        .ok_or_else(|| AppError::Internal("failed to derive saved sleep night".to_string()))?;
    tx.commit()?;
    Ok((night, created))
}

pub fn soft_delete_sleep(
    conn: &mut Connection,
    device_id: &str,
    external_id: &str,
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "UPDATE sleep_sessions SET deleted_at = ?1, updated_at = ?1
         WHERE device_id = ?2 AND external_id = ?3 AND deleted_at IS NULL",
        params![now_iso, device_id, external_id],
    )?;
    Ok(())
}

pub use super::weight_repo::{list_weight, soft_delete_weight, upsert_weight};
