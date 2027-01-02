pub use crate::blocks::BlockRepeatRule;
pub use crate::health::{BodyMetric, HealthSummary, SleepNight};
pub use crate::repeat::RepeatRule;
use serde::{Deserialize, Serialize};

const fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum ParaType {
    Project,
    Area,
    Resource,
    Archive,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum ParaStatus {
    Active,
    Paused,
    Done,
    Archived,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ParaItem {
    pub id: String,
    pub slug: String,
    pub title: String,
    pub r#type: ParaType,
    pub status: ParaStatus,
    pub parent_id: Option<String>,
    pub role: Option<String>,
    pub drive_folder_id: Option<String>,
    pub github_repos: Vec<String>,
    pub obsidian_path: Option<String>,
    pub review_cadence_days: i64,
    pub last_activity_at: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub original_type: Option<ParaType>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_reviewed_at: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub start_date: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub target_date: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub created_at: Option<String>,
    pub updated_at: String,
    #[serde(default)]
    pub color: Option<String>,
    #[serde(default)]
    pub has_image: bool,
    #[serde(default)]
    pub image_updated_at: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum CalendarView {
    Macro,
    Micro,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum CalendarSource {
    Google,
    Plan,
    ActualLinux,
    ActualAndroid,
    ActualHealth,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CalendarLayer {
    pub calendar_id: String,
    pub summary: String,
    pub layer: CalendarView,
    pub collapsible_banner: bool,
    pub push_enabled: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CalendarEvent {
    pub id: String,
    pub calendar_id: String,
    pub calendar_summary: String,
    pub layer: CalendarView,
    pub title: String,
    pub start_iso: String,
    pub end_iso: String,
    pub all_day: bool,
    pub source: CalendarSource,
    pub para_item_id: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum TaskStatus {
    Inbox,
    Todo,
    Doing,
    Done,
    Archived,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct TaskItem {
    pub id: String,
    pub title: String,
    pub position: i64,
    pub done: bool,
    #[serde(default)]
    pub done_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Task {
    pub id: String,
    pub title: String,
    pub notes: Option<String>,
    pub status: TaskStatus,
    pub priority: i64,
    pub estimate_minutes: Option<i64>,
    pub para_item_id: Option<String>,
    pub due_date: Option<String>,
    #[serde(default)]
    pub planned_date: Option<String>,
    #[serde(default)]
    pub planned_time: Option<String>,
    #[serde(default = "default_true")]
    pub notify: bool,
    #[serde(default)]
    pub repeat: Option<RepeatRule>,
    #[serde(default)]
    pub items: Vec<TaskItem>,
    pub rev: i64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub created_at: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub completed_at: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub external_source: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub external_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub external_url: Option<String>,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ExternalTaskUpsert {
    pub external_source: String,
    pub external_id: String,
    pub external_url: String,
    pub title: String,
    #[serde(default)]
    pub notes: Option<String>,
    pub status: TaskStatus,
    #[serde(default)]
    pub priority: Option<i64>,
    #[serde(default)]
    pub para_item_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlanBlock {
    pub id: String,
    pub title: String,
    pub task_id: Option<String>,
    pub para_item_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    #[serde(default)]
    pub repeat: Option<BlockRepeatRule>,
    #[serde(default)]
    pub repeat_until: Option<String>,
    pub rev: i64,
    pub updated_at: String,
    #[serde(default)]
    pub people: Vec<crate::blocks::BlockPerson>,
    #[serde(default)]
    pub place: Option<crate::blocks::BlockPlace>,
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum TokenScope {
    #[serde(rename = "read:para")]
    ReadPara,
    #[serde(rename = "write:para")]
    WritePara,
    #[serde(rename = "read:calendar")]
    ReadCalendar,
    #[serde(rename = "write:calendar")]
    WriteCalendar,
    #[serde(rename = "write:plan")]
    WritePlan,
    #[serde(rename = "read:tasks")]
    ReadTasks,
    #[serde(rename = "write:tasks")]
    WriteTasks,
    #[serde(rename = "read:health")]
    ReadHealth,
    #[serde(rename = "write:health")]
    WriteHealth,
    #[serde(rename = "read:money")]
    ReadMoney,
    #[serde(rename = "write:money")]
    WriteMoney,
    #[serde(rename = "read:activity")]
    ReadActivity,
    #[serde(rename = "write:activity")]
    WriteActivity,
    #[serde(rename = "read:finance")]
    ReadFinance,
    #[serde(rename = "ingest:device")]
    IngestDevice,
    #[serde(rename = "read:email")]
    ReadEmail,
    #[serde(rename = "write:email_labels")]
    WriteEmailLabels,
    #[serde(rename = "admin")]
    Admin,
}

pub fn local_day_bkk(rfc3339: &str) -> Result<String, String> {
    let dt = chrono::DateTime::parse_from_rfc3339(rfc3339.trim())
        .map_err(|e| format!("invalid RFC3339 timestamp: {e}"))?;
    let bkk = chrono::FixedOffset::east_opt(7 * 3600)
        .ok_or_else(|| "invalid UTC+7 offset".to_string())?;
    Ok(dt.with_timezone(&bkk).format("%Y-%m-%d").to_string())
}

/// Attributes a sleep session to the Asia/Bangkok (UTC+7) local calendar day of wake-up.
pub fn sleep_night_bkk(wake_rfc3339: &str) -> Result<String, String> {
    local_day_bkk(wake_rfc3339)
}
