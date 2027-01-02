use serde::{Deserialize, Serialize};
use std::fmt;

pub struct NewNotificationInput {
    pub external_id: String,
    pub package: String,
    pub posted_at: String,
    pub title: String,
    pub text: String,
}

impl fmt::Debug for NewNotificationInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("NewNotificationInput")
            .field("external_id", &self.external_id)
            .field("package", &self.package)
            .field("posted_at", &self.posted_at)
            .field("title", &"<redacted>")
            .field("text", &"<redacted>")
            .finish()
    }
}

pub struct NewStatementInput {
    pub device_id: String,
    pub sha256: String,
    pub filename: String,
    pub source_package: Option<String>,
    pub page_count: i64,
    pub text: String,
}

impl fmt::Debug for NewStatementInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("NewStatementInput")
            .field("device_id", &self.device_id)
            .field("sha256", &self.sha256)
            .field("filename", &"<redacted>")
            .field("source_package", &self.source_package)
            .field("page_count", &self.page_count)
            .field("text", &"<redacted>")
            .finish()
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationsQuery {
    pub since: Option<String>,
    pub limit: Option<i64>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StatementsQuery {
    pub limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SummaryQuery {
    pub months: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TransactionsQuery {
    pub from: Option<String>,
    pub to: Option<String>,
    pub limit: Option<i64>,
}

#[derive(Debug, Default, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ReparseResult {
    pub parsed: usize,
    pub failed: usize,
    pub unsupported: usize,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotificationItemBody {
    pub external_id: String,
    pub package: String,
    pub posted_at: String,
    pub title: String,
    pub text: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PostNotificationsBody {
    pub device_id: String,
    pub items: Vec<NotificationItemBody>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PostStatementBody {
    pub device_id: String,
    pub sha256: String,
    pub filename: String,
    pub source_package: Option<String>,
    pub page_count: i64,
    pub text: String,
}
