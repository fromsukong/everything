use crate::error::AppError;
use crate::features::places::dto::{PlaceView, PutPlaceBody};
use crate::features::places::repo::{self, PlacePatch};
use crate::features::places::validate::{
    validate_contact_ids_patch, validate_coord_patch, validate_id, validate_maps_url_patch,
    validate_name, validate_note_patch,
};
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn list_places(state: &AppState) -> Result<Vec<PlaceView>, AppError> {
    state.read(repo::list_active).await
}

pub async fn put_place(
    state: &AppState,
    raw_id: &str,
    body: PutPlaceBody,
) -> Result<PlaceView, AppError> {
    let id = validate_id(raw_id)?;
    let name = validate_name(&body.name)?;
    let maps_url = validate_maps_url_patch(body.maps_url)?;
    let lat = validate_coord_patch(body.lat, "lat", -90.0, 90.0)?;
    let lng = validate_coord_patch(body.lng, "lng", -180.0, 180.0)?;
    let note = validate_note_patch(body.note)?;
    let contact_ids = validate_contact_ids_patch(body.contact_ids)?;
    let patch = PlacePatch {
        id,
        name,
        maps_url,
        lat,
        lng,
        note,
        contact_ids,
    };
    let now = now_iso();
    state
        .write(move |conn| repo::upsert(conn, &patch, &now))
        .await
}

pub async fn delete_place(state: &AppState, raw_id: &str) -> Result<(), AppError> {
    let id = validate_id(raw_id)?;
    let now = now_iso();
    state
        .write(move |conn| repo::soft_delete(conn, &id, &now))
        .await
}
