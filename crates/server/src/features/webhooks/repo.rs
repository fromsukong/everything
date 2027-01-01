use crate::error::AppError;
use rusqlite::{Connection, params};

pub fn record_delivery(
    conn: &Connection,
    provider: &str,
    delivery_id: &str,
    body_sha256: &str,
    payload_json: &str,
    received_at: &str,
) -> Result<bool, AppError> {
    let mut stmt = conn.prepare_cached(
        "INSERT OR IGNORE INTO webhook_deliveries
          (provider, delivery_id, body_sha256, payload_json, received_at)
         VALUES (?1, ?2, ?3, ?4, ?5)",
    )?;
    let changed = stmt.execute(params![
        provider,
        delivery_id,
        body_sha256,
        payload_json,
        received_at,
    ])?;
    Ok(changed > 0)
}
