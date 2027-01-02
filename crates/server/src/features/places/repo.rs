use crate::error::AppError;
use crate::features::places::dto::PlaceView;
use crate::features::places::residents_repo;
use rusqlite::{Connection, OptionalExtension, Row, TransactionBehavior, params};
use std::fmt;

pub struct PlacePatch {
    pub id: String,
    pub name: String,
    pub maps_url: Option<Option<String>>,
    pub lat: Option<Option<f64>>,
    pub lng: Option<Option<f64>>,
    pub note: Option<Option<String>>,
    pub contact_ids: Option<Vec<String>>,
}

impl fmt::Debug for PlacePatch {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PlacePatch")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("maps_url", &self.maps_url.as_ref().map(|_| "<redacted>"))
            .field("lat", &self.lat.as_ref().map(|_| "<redacted>"))
            .field("lng", &self.lng.as_ref().map(|_| "<redacted>"))
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("contact_ids", &self.contact_ids.as_ref().map(Vec::len))
            .finish()
    }
}

struct StoredPlace {
    id: String,
    name: String,
    maps_url: Option<String>,
    lat: Option<f64>,
    lng: Option<f64>,
    note: Option<String>,
}

fn map_place_row(r: &Row<'_>) -> Result<StoredPlace, rusqlite::Error> {
    Ok(StoredPlace {
        id: r.get(0)?,
        name: r.get(1)?,
        maps_url: r.get(2)?,
        lat: r.get(3)?,
        lng: r.get(4)?,
        note: r.get(5)?,
    })
}

pub fn list_active(conn: &Connection) -> Result<Vec<PlaceView>, AppError> {
    let mut residents_map = residents_repo::load_residents_map(conn)?;
    let mut stmt = conn.prepare_cached(
        "SELECT id, name, maps_url, lat, lng, note
         FROM places
         WHERE deleted_at IS NULL
         ORDER BY LOWER(name) ASC, id ASC",
    )?;
    let rows = stmt
        .query_map([], map_place_row)?
        .collect::<Result<Vec<_>, _>>()?;
    Ok(rows
        .into_iter()
        .map(|p| {
            let residents = residents_map.remove(&p.id).unwrap_or_default();
            PlaceView {
                id: p.id,
                name: p.name,
                maps_url: p.maps_url,
                lat: p.lat,
                lng: p.lng,
                note: p.note,
                residents,
            }
        })
        .collect())
}

pub fn upsert(
    conn: &mut Connection,
    patch: &PlacePatch,
    now_iso: &str,
) -> Result<PlaceView, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let existing = tx
        .query_row(
            "SELECT id, name, maps_url, lat, lng, note FROM places WHERE id = ?1 LIMIT 1",
            params![patch.id],
            map_place_row,
        )
        .optional()?;
    let (base_url, base_lat, base_lng, base_note) = existing
        .map(|p| (p.maps_url, p.lat, p.lng, p.note))
        .unwrap_or((None, None, None, None));
    let maps_url = patch.maps_url.clone().unwrap_or(base_url);
    let lat = patch.lat.unwrap_or(base_lat);
    let lng = patch.lng.unwrap_or(base_lng);
    let note = patch.note.clone().unwrap_or(base_note);
    if lat.is_some() != lng.is_some() {
        return Err(AppError::BadRequest(
            "lat and lng must both be set or both be null".to_string(),
        ));
    }
    tx.execute(
        "INSERT INTO places (id, name, maps_url, lat, lng, note, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7, NULL)
         ON CONFLICT (id) DO UPDATE SET
           name = excluded.name,
           maps_url = excluded.maps_url,
           lat = excluded.lat,
           lng = excluded.lng,
           note = excluded.note,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![patch.id, patch.name, maps_url, lat, lng, note, now_iso],
    )?;
    let residents = match &patch.contact_ids {
        Some(desired) => residents_repo::replace_residents(&tx, &patch.id, desired, now_iso)?,
        None => residents_repo::load_place_residents(&tx, &patch.id)?,
    };
    tx.commit()?;
    Ok(PlaceView {
        id: patch.id.clone(),
        name: patch.name.clone(),
        maps_url,
        lat,
        lng,
        note,
        residents,
    })
}

pub fn soft_delete(conn: &Connection, id: &str, now_iso: &str) -> Result<(), AppError> {
    conn.execute(
        "UPDATE places SET deleted_at = ?2, updated_at = ?2
         WHERE id = ?1 AND deleted_at IS NULL",
        params![id, now_iso],
    )?;
    Ok(())
}
