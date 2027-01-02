use crate::error::AppError;
use crate::features::images::StoredImage;
use rusqlite::{Connection, OptionalExtension, params};

pub fn para_exists(conn: &Connection, id: &str) -> Result<bool, AppError> {
    let row = conn
        .query_row(
            "SELECT 1 FROM para_items WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![id],
            |r| r.get::<_, i64>(0),
        )
        .optional()?;
    Ok(row.is_some())
}

pub fn upsert_image(
    conn: &Connection,
    para_item_id: &str,
    mime: &str,
    bytes: &[u8],
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO para_images (para_item_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)
         ON CONFLICT (para_item_id) DO UPDATE SET
           mime = excluded.mime,
           bytes = excluded.bytes,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![para_item_id, mime, bytes, now_iso],
    )?;
    Ok(())
}

pub fn load_active_image(
    conn: &Connection,
    para_item_id: &str,
) -> Result<Option<StoredImage>, AppError> {
    conn.query_row(
        "SELECT mime, bytes, updated_at FROM para_images
         WHERE para_item_id = ?1 AND deleted_at IS NULL LIMIT 1",
        params![para_item_id],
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

pub fn soft_delete_image(
    conn: &Connection,
    para_item_id: &str,
    now_iso: &str,
) -> Result<bool, AppError> {
    let changed = conn.execute(
        "UPDATE para_images SET deleted_at = ?2, updated_at = ?2
         WHERE para_item_id = ?1 AND deleted_at IS NULL",
        params![para_item_id, now_iso],
    )?;
    Ok(changed > 0)
}
