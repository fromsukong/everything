use serde::Deserialize;
use std::fmt;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MonthQuery {
    pub month: Option<String>,
    pub space: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutBudgetBody {
    pub amount_satang: i64,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutRuleBody {
    pub payee: String,
    pub space: Option<String>,
    pub treatment: String,
}

impl fmt::Debug for PutRuleBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutRuleBody")
            .field("payee", &"<redacted>")
            .field("space", &self.space)
            .field("treatment", &self.treatment)
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutTxOverrideBody {
    pub space: Option<String>,
    pub treatment: Option<String>,
}
