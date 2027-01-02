use serde::{Deserialize, Deserializer, Serialize};
use serde_json::Value;
use std::fmt;

fn double_option<'de, T, D>(deserializer: D) -> Result<Option<Option<T>>, D::Error>
where
    T: Deserialize<'de>,
    D: Deserializer<'de>,
{
    Option::<T>::deserialize(deserializer).map(Some)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutPlaceBody {
    pub name: String,
    #[serde(default, deserialize_with = "double_option")]
    pub maps_url: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub lat: Option<Option<Value>>,
    #[serde(default, deserialize_with = "double_option")]
    pub lng: Option<Option<Value>>,
    #[serde(default, deserialize_with = "double_option")]
    pub note: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub contact_ids: Option<Option<Vec<String>>>,
}

impl fmt::Debug for PutPlaceBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutPlaceBody")
            .field("name", &"<redacted>")
            .field("maps_url", &self.maps_url.as_ref().map(|_| "<redacted>"))
            .field("lat", &self.lat.as_ref().map(|_| "<redacted>"))
            .field("lng", &self.lng.as_ref().map(|_| "<redacted>"))
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field(
                "contact_ids",
                &self
                    .contact_ids
                    .as_ref()
                    .map(|opt| opt.as_ref().map(Vec::len)),
            )
            .finish()
    }
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlaceResident {
    pub contact_id: String,
    pub name: String,
}

impl fmt::Debug for PlaceResident {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PlaceResident")
            .field("contact_id", &self.contact_id)
            .field("name", &"<redacted>")
            .finish()
    }
}

#[derive(Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlaceView {
    pub id: String,
    pub name: String,
    pub maps_url: Option<String>,
    pub lat: Option<f64>,
    pub lng: Option<f64>,
    pub note: Option<String>,
    pub residents: Vec<PlaceResident>,
}

impl fmt::Debug for PlaceView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PlaceView")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("maps_url", &self.maps_url.as_ref().map(|_| "<redacted>"))
            .field("lat", &self.lat.as_ref().map(|_| "<redacted>"))
            .field("lng", &self.lng.as_ref().map(|_| "<redacted>"))
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("residents_count", &self.residents.len())
            .finish()
    }
}
