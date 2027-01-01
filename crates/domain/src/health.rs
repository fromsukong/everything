use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SleepNight {
    pub id: String,
    pub device_id: String,
    pub sleep_date: String,
    pub start_iso: String,
    pub end_iso: String,
    pub duration_minutes: i64,
    pub deep_minutes: Option<i64>,
    pub rem_minutes: Option<i64>,
    pub source: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BodyMetric {
    pub id: String,
    pub device_id: String,
    pub metric: String,
    pub value_num: f64,
    pub unit: String,
    pub measured_at: String,
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct HealthSummary {
    pub target_sleep_minutes: i64,
    pub latest_sleep: Option<SleepNight>,
    pub sleep_nights: Vec<SleepNight>,
    pub latest_weight: Option<BodyMetric>,
    pub weight_history: Vec<BodyMetric>,
}
