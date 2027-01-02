use crate::error::AppError;
use crate::features::images::{StoredImage, detect_mime};
use crate::features::profile::photo_repo;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn put_photo(state: &AppState, bytes: Vec<u8>) -> Result<(String, String), AppError> {
    let mime = detect_mime(&bytes)?.to_string();
    let now = now_iso();
    state
        .write(move |conn| {
            photo_repo::upsert_photo(conn, &mime, &bytes, &now)?;
            Ok((mime, now))
        })
        .await
}

pub async fn get_photo(state: &AppState) -> Result<StoredImage, AppError> {
    state
        .read(|conn| {
            photo_repo::load_active_photo(conn)?
                .ok_or_else(|| AppError::NotFound("photo not found".to_string()))
        })
        .await
}

pub async fn delete_photo(state: &AppState) -> Result<(), AppError> {
    let now = now_iso();
    state
        .write(move |conn| {
            photo_repo::soft_delete_photo(conn, &now)?;
            Ok(())
        })
        .await
}
