use crate::money_owe::{Contact, MoneyOwe, TxOweView};
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::fmt;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum TxTreatment {
    Spend,
    Debt,
    NotSpending,
    Income,
}

impl TxTreatment {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Spend => "spend",
            Self::Debt => "debt",
            Self::NotSpending => "not_spending",
            Self::Income => "income",
        }
    }

    pub fn parse_user_value(raw: &str) -> Option<Self> {
        match raw.trim() {
            "spend" => Some(Self::Spend),
            "debt" => Some(Self::Debt),
            "not_spending" => Some(Self::NotSpending),
            _ => None,
        }
    }
}

#[derive(Clone, PartialEq, Eq)]
pub struct LedgerInputTx {
    pub id: String,
    pub occurred_at: String,
    pub amount_satang: i64,
    pub account_tail: String,
    pub name: String,
    pub note: Option<String>,
    pub kind: String,
    pub provisional: bool,
    pub source_package: Option<String>,
}

impl fmt::Debug for LedgerInputTx {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LedgerInputTx")
            .field("id", &self.id)
            .field("occurred_at", &self.occurred_at)
            .field("amount_satang", &"<redacted>")
            .field("account_tail", &self.account_tail)
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("kind", &self.kind)
            .field("provisional", &self.provisional)
            .field("source_package", &self.source_package)
            .finish()
    }
}

#[derive(Clone, PartialEq, Eq)]
pub struct PayeeRule {
    pub payee_norm: String,
    pub space: Option<String>,
    pub treatment: TxTreatment,
}

impl fmt::Debug for PayeeRule {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PayeeRule")
            .field("payee_norm", &"<redacted>")
            .field("space", &self.space)
            .field("treatment", &self.treatment)
            .finish()
    }
}

#[derive(Clone, PartialEq, Eq)]
pub struct TxOverride {
    pub tx_id: String,
    pub space: Option<String>,
    pub treatment: Option<TxTreatment>,
}

impl fmt::Debug for TxOverride {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TxOverride")
            .field("tx_id", &self.tx_id)
            .field("space", &self.space)
            .field("treatment", &self.treatment)
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyHistoryPoint {
    pub month: String,
    pub spent_satang: i64,
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyMonthPayee {
    pub name: String,
    pub count: i64,
    pub spent_satang: i64,
}

impl fmt::Debug for MoneyMonthPayee {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyMonthPayee")
            .field("name", &"<redacted>")
            .field("count", &self.count)
            .field("spent_satang", &"<redacted>")
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyMonthTx {
    pub id: String,
    pub occurred_at: String,
    pub amount_satang: i64,
    pub my_amount_satang: i64,
    pub name: String,
    pub note: Option<String>,
    pub treatment: String,
    pub space: String,
    pub provisional: bool,
    pub owes: Vec<TxOweView>,
}

impl fmt::Debug for MoneyMonthTx {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("MoneyMonthTx")
            .field("id", &self.id)
            .field("occurred_at", &self.occurred_at)
            .field("amount_satang", &"<redacted>")
            .field("my_amount_satang", &"<redacted>")
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("treatment", &self.treatment)
            .field("space", &self.space)
            .field("provisional", &self.provisional)
            .field("owes_count", &self.owes.len())
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct MoneyMonthView {
    pub month: String,
    pub space: String,
    pub budget_satang: Option<i64>,
    pub spent_satang: i64,
    pub left_satang: Option<i64>,
    pub income_satang: i64,
    pub debt_paid_satang: i64,
    pub own_transfer_satang: i64,
    pub provisional_satang: i64,
    pub owed_to_me_satang: i64,
    pub i_owe_satang: i64,
    pub statement_through: Option<String>,
    pub history: Vec<MoneyHistoryPoint>,
    pub payees: Vec<MoneyMonthPayee>,
    pub transactions: Vec<MoneyMonthTx>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct MoneySavedSummary {
    pub kept_satang: i64,
    pub has_tx: bool,
    pub statement_through: Option<String>,
}

pub struct LedgerContext<'a> {
    pub month: &'a str,
    pub space: &'a str,
    pub statement_through: Option<&'a str>,
    /// Last statement day per account, keyed by the tail an alert shows.
    pub statement_cutoffs: &'a HashMap<String, String>,
    pub active_projects: &'a HashSet<String>,
    pub budgets: &'a HashMap<String, i64>,
    pub rules: &'a HashMap<String, PayeeRule>,
    pub overrides: &'a HashMap<String, TxOverride>,
    pub contacts: &'a [Contact],
    pub owes: &'a [MoneyOwe],
}

impl fmt::Debug for LedgerContext<'_> {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LedgerContext")
            .field("month", &self.month)
            .field("space", &self.space)
            .field("statement_through", &self.statement_through)
            .field("active_project_count", &self.active_projects.len())
            .field("budget_count", &self.budgets.len())
            .field("rule_count", &self.rules.len())
            .field("override_count", &self.overrides.len())
            .field("contact_count", &self.contacts.len())
            .field("owe_count", &self.owes.len())
            .finish()
    }
}
