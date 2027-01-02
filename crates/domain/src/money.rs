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

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyAccountSummary {
    pub account_tail: String,
    pub balance_satang: i64,
    pub period_start: String,
    pub period_end: String,
}

impl fmt::Debug for MoneyAccountSummary {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyAccountSummary")
            .field("account_tail", &self.account_tail)
            .field("balance_satang", &"<redacted>")
            .field("period_start", &self.period_start)
            .field("period_end", &self.period_end)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyPayeeSummary {
    pub name: String,
    pub count: i64,
    pub spend_satang: i64,
}

impl fmt::Debug for MoneyPayeeSummary {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyPayeeSummary")
            .field("name", &"<redacted>")
            .field("count", &self.count)
            .field("spend_satang", &"<redacted>")
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyMonthSummary {
    pub month: String,
    pub income_satang: i64,
    pub spend_satang: i64,
    pub own_net_satang: i64,
    pub transaction_count: i64,
    pub top_payees: Vec<MoneyPayeeSummary>,
}

impl fmt::Debug for MoneyMonthSummary {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyMonthSummary")
            .field("month", &self.month)
            .field("income_satang", &"<redacted>")
            .field("spend_satang", &"<redacted>")
            .field("own_net_satang", &"<redacted>")
            .field("transaction_count", &self.transaction_count)
            .field("top_payees", &self.top_payees)
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyTransactionView {
    pub id: String,
    pub occurred_at: String,
    pub amount_satang: i64,
    pub balance_satang: i64,
    pub description: String,
    pub counterparty: Option<String>,
    pub kind: String,
    pub account_tail: String,
}

impl fmt::Debug for MoneyTransactionView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyTransactionView")
            .field("id", &self.id)
            .field("occurred_at", &self.occurred_at)
            .field("amount_satang", &"<redacted>")
            .field("balance_satang", &"<redacted>")
            .field("description", &self.description)
            .field("counterparty", &"<redacted>")
            .field("kind", &self.kind)
            .field("account_tail", &self.account_tail)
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
    pub unparsed_statement_count: i64,
    pub accounts: Vec<MoneyAccountSummary>,
    pub months: Vec<MoneyMonthSummary>,
}
