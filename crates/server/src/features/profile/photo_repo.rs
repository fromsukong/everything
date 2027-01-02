use crate::error::AppError;
use crate::features::images::StoredImage;
use rusqlite::{Connection, OptionalExtension, params};

pub fn upsert_photo(
    conn: &Connection,
    mime: &str,
    bytes: &[u8],
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO profile_photo (id, mime, bytes, updated_at, deleted_at)
         VALUES (1, ?1, ?2, ?3, NULL)
         ON CONFLICT (id) DO UPDATE SET
           mime = excluded.mime,
           bytes = excluded.bytes,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![mime, bytes, now_iso],
    )?;
    Ok(())
}

pub fn load_active_photo(conn: &Connection) -> Result<Option<StoredImage>, AppError> {
    conn.query_row(
        "SELECT mime, bytes, updated_at FROM profile_photo
         WHERE id = 1 AND deleted_at IS NULL LIMIT 1",
        [],
        |r| {
            Ok(StoredImage {
                mime: r.get(0)?,
                bytes: r.get(1)?,
                updated_at: r.get(2)?,
            })
        },
    )
    .optional()
    .map_err(AppError::from)
}

pub fn soft_delete_photo(conn: &Connection, now_iso: &str) -> Result<bool, AppError> {
    let changed = conn.execute(
        "UPDATE profile_photo SET deleted_at = ?1, updated_at = ?1
         WHERE id = 1 AND deleted_at IS NULL",
        params![now_iso],
    )?;
    Ok(changed > 0)
}
