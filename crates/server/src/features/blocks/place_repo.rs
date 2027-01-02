use crate::error::AppError;
use everything_domain::BlockPlace;
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::HashMap;

pub(super) fn ensure_place_exists(
    conn: &Connection,
    place_id: Option<&str>,
) -> Result<(), AppError> {
    let Some(pid) = place_id else {
        return Ok(());
    };
    let exists = conn
        .query_row(
            "SELECT 1 FROM places WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![pid],
            |r| r.get::<_, i64>(0),
        )
        .optional()?;
    if exists.is_none() {
        return Err(AppError::BadRequest("placeId does not exist".to_string()));
    }
    Ok(())
}

pub(super) fn load_place_map(conn: &Connection) -> Result<HashMap<String, BlockPlace>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, name, maps_url, lat, lng FROM places WHERE deleted_at IS NULL",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(BlockPlace {
            id: r.get(0)?,
            name: r.get(1)?,
            maps_url: r.get(2)?,
            lat: r.get(3)?,
            lng: r.get(4)?,
        })
    })?;
    let mut map = HashMap::new();
    for row in rows {
        let place = row?;
        map.insert(place.id.clone(), place);
    }
    Ok(map)
}

pub(super) fn load_block_place(
    conn: &Connection,
    place_id: Option<&str>,
) -> Result<Option<BlockPlace>, AppError> {
    let Some(pid) = place_id else {
        return Ok(None);
    };
    conn.query_row(
        "SELECT id, name, maps_url, lat, lng FROM places WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
        params![pid],
        |r| {
            Ok(BlockPlace {
                id: r.get(0)?,
                name: r.get(1)?,
                maps_url: r.get(2)?,
                lat: r.get(3)?,
                lng: r.get(4)?,
            })
        },
    )
    .optional()
    .map_err(AppError::from)
}
