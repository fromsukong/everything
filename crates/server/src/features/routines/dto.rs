use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutRoutineBody {
    pub title: String,
    pub color: String,
    pub days: Vec<i64>,
    pub start_time: String,
    pub end_time: String,
}

impl fmt::Debug for PutRoutineBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutRoutineBody")
            .field("title", &"<redacted>")
            .field("color", &self.color)
            .field("days_count", &self.days.len())
            .field("start_time", &self.start_time)
            .field("end_time", &self.end_time)
            .finish()
    }
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct RoutineView {
    pub id: String,
    pub title: String,
    pub color: String,
    pub days: Vec<u8>,
    pub start_time: String,
    pub end_time: String,
}

impl fmt::Debug for RoutineView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RoutineView")
            .field("id", &self.id)
            .field("title", &"<redacted>")
            .field("color", &self.color)
            .field("days", &self.days)
            .field("start_time", &self.start_time)
            .field("end_time", &self.end_time)
            .finish()
    }
}
