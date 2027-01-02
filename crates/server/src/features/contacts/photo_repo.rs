use crate::error::AppError;
pub use crate::features::images::StoredImage as StoredPhoto;
use rusqlite::{Connection, OptionalExtension, params};

pub fn upsert_photo(
    conn: &Connection,
    contact_id: &str,
    mime: &str,
    bytes: &[u8],
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)
         ON CONFLICT (contact_id) DO UPDATE SET
           mime = excluded.mime,
           bytes = excluded.bytes,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![contact_id, mime, bytes, now_iso],
    )?;
    Ok(())
}

pub fn load_active_photo(
    conn: &Connection,
    contact_id: &str,
) -> Result<Option<StoredPhoto>, AppError> {
    conn.query_row(
        "SELECT mime, bytes, updated_at FROM contact_photos
         WHERE contact_id = ?1 AND deleted_at IS NULL LIMIT 1",
        params![contact_id],
        |r| {
            Ok(StoredPhoto {
                mime: r.get(0)?,
                bytes: r.get(1)?,
                updated_at: r.get(2)?,
            })
        },
    )
    .optional()
    .map_err(AppError::from)
}

pub fn soft_delete_photo(
    conn: &Connection,
    contact_id: &str,
    now_iso: &str,
) -> Result<bool, AppError> {
    let changed = conn.execute(
        "UPDATE contact_photos SET deleted_at = ?2, updated_at = ?2
         WHERE contact_id = ?1 AND deleted_at IS NULL",
        params![contact_id, now_iso],
    )?;
    Ok(changed > 0)
}
