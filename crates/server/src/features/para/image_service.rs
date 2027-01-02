use crate::error::AppError;
use crate::features::images::{StoredImage, detect_mime};
use crate::features::para::image_repo;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

const MAX_ID_CHARS: usize = 128;

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

fn validate_id(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty()
        || s.len() > MAX_ID_CHARS
        || s.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest("invalid para item id".to_string()));
    }
    Ok(s.to_string())
}

pub async fn put_image(
    state: &AppState,
    raw_id: &str,
    bytes: Vec<u8>,
) -> Result<(String, String), AppError> {
    let id = validate_id(raw_id)?;
    let mime = detect_mime(&bytes)?.to_string();
    let now = now_iso();
    state
        .write(move |conn| {
            if !image_repo::para_exists(conn, &id)? {
                return Err(AppError::NotFound("para item not found".to_string()));
            }
            image_repo::upsert_image(conn, &id, &mime, &bytes, &now)?;
            Ok((mime, now))
        })
        .await
}

pub async fn get_image(state: &AppState, raw_id: &str) -> Result<StoredImage, AppError> {
    let id = validate_id(raw_id)?;
    state
        .read(move |conn| {
            if !image_repo::para_exists(conn, &id)? {
                return Err(AppError::NotFound("para item not found".to_string()));
            }
            image_repo::load_active_image(conn, &id)?
                .ok_or_else(|| AppError::NotFound("image not found".to_string()))
        })
        .await
}

pub async fn delete_image(state: &AppState, raw_id: &str) -> Result<(), AppError> {
    let id = validate_id(raw_id)?;
    let now = now_iso();
    state
        .write(move |conn| {
            if !image_repo::para_exists(conn, &id)? {
                return Err(AppError::NotFound("para item not found".to_string()));
            }
            image_repo::soft_delete_image(conn, &id, &now)?;
            Ok(())
        })
        .await
}
