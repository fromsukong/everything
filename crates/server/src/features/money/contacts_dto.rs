use crate::error::AppError;
use chrono::{Datelike, NaiveDate};
use serde::Deserialize;
use std::fmt;

pub const MAX_ID_CHARS: usize = 200;
pub const MAX_NAME_CHARS: usize = 120;
pub const MAX_NOTE_CHARS: usize = 500;
pub const MAX_OWE_SATANG: i64 = 1_000_000_000_000;

pub fn validate_required(raw: &str, field: &str, max_chars: usize) -> Result<String, AppError> {
    let s = raw.trim();
    let count = s.chars().count();
    if count == 0 || count > max_chars || s.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={max_chars} non-control characters"
        )));
    }
    Ok(s.to_string())
}

pub fn validate_optional_text(
    raw: Option<&str>,
    field: &str,
    max_chars: usize,
) -> Result<Option<String>, AppError> {
    let Some(s) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    if s.chars().count() > max_chars || s.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be <= {max_chars} non-control characters"
        )));
    }
    Ok(Some(s.to_string()))
}

pub fn validate_date(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    NaiveDate::parse_from_str(s, "%Y-%m-%d")
        .ok()
        .filter(|d| s.len() == 10 && (2000..=2100).contains(&d.year()))
        .map(|_| s.to_string())
        .ok_or_else(|| AppError::BadRequest("occurredOn must be YYYY-MM-DD".to_string()))
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutContactBody {
    pub name: String,
    pub note: Option<String>,
}

impl fmt::Debug for PutContactBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutContactBody")
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct OwesQuery {
    pub contact_id: Option<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutOweBody {
    pub contact_id: String,
    pub kind: String,
    pub amount_satang: i64,
    pub tx_id: Option<String>,
    pub occurred_on: String,
    pub note: Option<String>,
    pub space: Option<String>,
}

impl fmt::Debug for PutOweBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutOweBody")
            .field("contact_id", &self.contact_id)
            .field("kind", &self.kind)
            .field("amount_satang", &"<redacted>")
            .field("tx_id", &self.tx_id)
            .field("occurred_on", &self.occurred_on)
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("space", &self.space)
            .finish()
    }
}
