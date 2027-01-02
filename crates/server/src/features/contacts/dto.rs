use serde::Deserialize;
use serde::Deserializer;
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
pub struct PutContactBody {
    pub name: String,
    #[serde(default, deserialize_with = "double_option")]
    pub note: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub relationship: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub how_met: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub first_met_on: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    pub birthday: Option<Option<String>>,
}

impl fmt::Debug for PutContactBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutContactBody")
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("relationship", &"<redacted>")
            .field("how_met", &self.how_met.as_ref().map(|_| "<redacted>"))
            .field("first_met_on", &"<redacted>")
            .field("birthday", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutMeetingBody {
    pub date: String,
    #[serde(default, deserialize_with = "double_option")]
    pub note: Option<Option<String>>,
}

#[derive(Debug, Deserialize)]
pub struct HistoryQuery {
    pub limit: Option<i64>,
}

#[derive(Debug, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PhotoInfo {
    pub mime: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, serde::Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MeetingView {
    pub id: String,
    pub contact_id: String,
    pub date: String,
    pub note: Option<String>,
}
