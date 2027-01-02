use crate::error::AppError;
use crate::features::contacts::photo_repo::{self, StoredPhoto};
use crate::features::contacts::repo;
use crate::features::contacts::validate::{MAX_ID_CHARS, validate_required};
pub use crate::features::images::detect_mime;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn put_photo(
    state: &AppState,
    raw_id: &str,
    bytes: Vec<u8>,
) -> Result<(String, String), AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    let mime = detect_mime(&bytes)?.to_string();
    let now = now_iso();
    state
        .write(move |conn| {
            if !repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            photo_repo::upsert_photo(conn, &id, &mime, &bytes, &now)?;
            Ok((mime, now))
        })
        .await
}

pub async fn get_photo(state: &AppState, raw_id: &str) -> Result<StoredPhoto, AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    state
        .read(move |conn| {
            if !repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            photo_repo::load_active_photo(conn, &id)?
                .ok_or_else(|| AppError::NotFound("photo not found".to_string()))
        })
        .await
}

pub async fn delete_photo(state: &AppState, raw_id: &str) -> Result<(), AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    let now = now_iso();
    state
        .write(move |conn| {
            if !repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            photo_repo::soft_delete_photo(conn, &id, &now)?;
            Ok(())
        })
        .await
}
