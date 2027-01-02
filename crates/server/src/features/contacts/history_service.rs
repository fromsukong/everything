use crate::error::AppError;
use crate::features::contacts::repo;
use crate::features::contacts::time_repo;
use crate::features::contacts::time_service;
use crate::features::contacts::validate::{MAX_ID_CHARS, validate_required};
use crate::state::AppState;
use everything_domain::{ContactTimeEntry, contact_history};

const DEFAULT_HISTORY_LIMIT: i64 = 50;
const MAX_HISTORY_LIMIT: i64 = 200;

pub async fn get_history(
    state: &AppState,
    raw_id: &str,
    limit: Option<i64>,
) -> Result<Vec<ContactTimeEntry>, AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    let limit = limit
        .unwrap_or(DEFAULT_HISTORY_LIMIT)
        .clamp(1, MAX_HISTORY_LIMIT) as usize;
    let (today, now_ms) = time_service::now_context()?;
    state
        .read(move |conn| {
            if !repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            let entries = time_repo::load_contact_entries(conn, today, now_ms)?;
            Ok(contact_history(&entries, &id, limit))
        })
        .await
}
