use crate::error::AppError;
use crate::features::contacts::photo_repo::{self, StoredPhoto};
use crate::features::contacts::repo;
use crate::features::contacts::validate::{MAX_ID_CHARS, validate_required};
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub fn detect_mime(bytes: &[u8]) -> Result<&'static str, AppError> {
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        return Ok("image/jpeg");
    }
    if bytes.len() >= 8 && bytes[..8] == [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A] {
        return Ok("image/png");
    }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return Ok("image/webp");
    }
    Err(AppError::BadRequest(
        "photo must be image/jpeg, image/png, or image/webp".to_string(),
    ))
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
