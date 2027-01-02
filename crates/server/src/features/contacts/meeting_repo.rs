use crate::error::AppError;
use rusqlite::{Connection, OptionalExtension, Row, TransactionBehavior, params};

#[derive(Debug, Clone)]
pub struct InteractionRecord {
    pub id: String,
    pub contact_id: String,
    pub channel: String,
    pub direction: String,
    pub summary: String,
    pub occurred_at: String,
    pub deleted_at: Option<String>,
}

fn map_row(r: &Row<'_>) -> Result<InteractionRecord, rusqlite::Error> {
    Ok(InteractionRecord {
        id: r.get(0)?,
        contact_id: r.get(1)?,
        channel: r.get(2)?,
        direction: r.get(3)?,
        summary: r.get(4)?,
        occurred_at: r.get(5)?,
        deleted_at: r.get(6)?,
    })
}

fn load_any(conn: &Connection, id: &str) -> Result<Option<InteractionRecord>, AppError> {
    conn.query_row(
        "SELECT id, contact_id, channel, direction, summary, occurred_at, deleted_at
         FROM interactions WHERE id = ?1 LIMIT 1",
        params![id],
        map_row,
    )
    .optional()
    .map_err(AppError::from)
}

pub fn upsert_meeting(
    conn: &mut Connection,
    id: &str,
    contact_id: &str,
    date: &str,
    note_patch: Option<Option<String>>,
    now_iso: &str,
) -> Result<InteractionRecord, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let active: Option<i64> = tx
        .query_row(
            "SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![contact_id],
            |r| r.get(0),
        )
        .optional()?;
    if active.is_none() {
        return Err(AppError::NotFound("contact not found".to_string()));
    }
    let existing = load_any(&tx, id)?;
    let summary = match existing.as_ref() {
        Some(rec) if rec.contact_id != contact_id => {
            return Err(AppError::Conflict(
                "meeting id belongs to another contact".to_string(),
            ));
        }
        Some(rec) => note_patch.unwrap_or_else(|| {
            if rec.summary.is_empty() {
                None
            } else {
                Some(rec.summary.clone())
            }
        }),
        None => note_patch.unwrap_or(None),
    };
    let summary = summary.unwrap_or_default();
    match existing {
        Some(_) => {
            tx.execute(
                "UPDATE interactions
                 SET contact_id = ?1, channel = 'in_person', direction = 'internal',
                     summary = ?2, occurred_at = ?3, deleted_at = NULL
                 WHERE id = ?4",
                params![contact_id, summary, date, id],
            )?;
        }
        None => {
            tx.execute(
                "INSERT INTO interactions (
                   id, contact_id, channel, direction, summary, occurred_at,
                   para_item_id, deleted_at, created_at
                 ) VALUES (?1, ?2, 'in_person', 'internal', ?3, ?4, NULL, NULL, ?5)",
                params![id, contact_id, summary, date, now_iso],
            )?;
        }
    }
    let saved = load_any(&tx, id)?
        .ok_or_else(|| AppError::Internal("meeting row missing after write".to_string()))?;
    tx.commit()?;
    Ok(saved)
}

pub fn soft_delete_meeting(
    conn: &mut Connection,
    id: &str,
    contact_id: &str,
    now_iso: &str,
) -> Result<(), AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let active: Option<i64> = tx
        .query_row(
            "SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![contact_id],
            |r| r.get(0),
        )
        .optional()?;
    if active.is_none() {
        return Err(AppError::NotFound("contact not found".to_string()));
    }
    let Some(rec) = load_any(&tx, id)? else {
        return Err(AppError::NotFound("meeting not found".to_string()));
    };
    if rec.contact_id != contact_id || rec.channel != "in_person" || rec.direction != "internal" {
        return Err(AppError::NotFound("meeting not found".to_string()));
    }
    if rec.deleted_at.is_none() {
        tx.execute(
            "UPDATE interactions SET deleted_at = ?1 WHERE id = ?2 AND contact_id = ?3",
            params![now_iso, id, contact_id],
        )?;
    }
    tx.commit()?;
    Ok(())
}
