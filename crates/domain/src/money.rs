use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyNotification {
    pub id: String,
    pub device_id: String,
    pub external_id: String,
    pub package: String,
    pub posted_at: String,
    pub title: String,
    pub text: String,
    pub received_at: String,
}

impl fmt::Debug for MoneyNotification {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyNotification")
            .field("id", &self.id)
            .field("device_id", &self.device_id)
            .field("external_id", &self.external_id)
            .field("package", &self.package)
            .field("posted_at", &self.posted_at)
            .field("title", &"<redacted>")
            .field("text", &"<redacted>")
            .field("received_at", &self.received_at)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyStatementMeta {
    pub id: String,
    pub sha256: String,
    pub filename: String,
    pub source_package: Option<String>,
    pub page_count: i64,
    pub received_at: String,
}

impl fmt::Debug for MoneyStatementMeta {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyStatementMeta")
            .field("id", &self.id)
            .field("sha256", &self.sha256)
            .field("filename", &"<redacted>")
            .field("source_package", &self.source_package)
            .field("page_count", &self.page_count)
            .field("received_at", &self.received_at)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyStatement {
    pub id: String,
    pub sha256: String,
    pub filename: String,
    pub source_package: Option<String>,
    pub page_count: i64,
    pub received_at: String,
    pub text: String,
}

impl fmt::Debug for MoneyStatement {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyStatement")
            .field("id", &self.id)
            .field("sha256", &self.sha256)
            .field("filename", &"<redacted>")
            .field("source_package", &self.source_package)
            .field("page_count", &self.page_count)
            .field("received_at", &self.received_at)
            .field("text", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneySummary {
    pub notification_count: i64,
    pub statement_count: i64,
    pub last_notification_at: Option<String>,
    pub last_statement_at: Option<String>,
}
