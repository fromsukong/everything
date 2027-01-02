use crate::error::AppError;
use chrono::NaiveDate;
use serde_json::{Map, Value};
use std::fmt;

const MAX_ID_CHARS: usize = 128;
const MAX_TEXT_CHARS: usize = 120;
const MAX_NOTES_CHARS: usize = 4000;
/// Maximum monetary value in satang (`1e13` satang = 100 billion THB).
pub const MAX_AMOUNT_SATANG: i64 = 10_000_000_000_000;

pub struct ValidatedRoleInput {
    pub id: String,
    pub company: String,
    pub title: String,
    pub start_date: String,
    pub end_date: Option<String>,
    pub notes: Option<String>,
}

impl fmt::Debug for ValidatedRoleInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedRoleInput")
            .field("id", &self.id)
            .field("company", &"<redacted>")
            .field("title", &"<redacted>")
            .field("start_date", &self.start_date)
            .field("end_date", &self.end_date)
            .finish_non_exhaustive()
    }
}

pub struct ValidatedPayInput {
    pub id: String,
    pub role_id: String,
    pub effective_date: String,
    pub monthly_satang: i64,
    pub bonus_satang: Option<i64>,
    pub note: Option<String>,
}

impl fmt::Debug for ValidatedPayInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedPayInput")
            .field("id", &self.id)
            .field("role_id", &self.role_id)
            .field("effective_date", &self.effective_date)
            .field("monthly_satang", &"<redacted>")
            .field("bonus_satang", &self.bonus_satang.map(|_| "<redacted>"))
            .finish_non_exhaustive()
    }
}

fn bad(msg: impl Into<String>) -> AppError {
    AppError::BadRequest(msg.into())
}

pub fn validate_id(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    let bad_ch = s
        .chars()
        .any(|c| c.is_control() || c.is_whitespace() || c == '/' || c == '\\');
    if s.is_empty() || s.chars().count() > MAX_ID_CHARS || bad_ch {
        return Err(bad("id must be 1..=128 safe characters"));
    }
    Ok(s.to_string())
}

fn require_short_text(obj: &Map<String, Value>, field: &str) -> Result<String, AppError> {
    let raw = obj
        .get(field)
        .and_then(Value::as_str)
        .ok_or_else(|| bad(format!("{field} must be a string")))?
        .trim();
    if raw.is_empty() || raw.chars().count() > MAX_TEXT_CHARS || raw.chars().any(char::is_control) {
        return Err(bad(format!("{field} must be 1..=120 characters")));
    }
    Ok(raw.to_string())
}

fn optional_notes(obj: &Map<String, Value>, field: &str) -> Result<Option<String>, AppError> {
    match obj.get(field) {
        None | Some(Value::Null) => Ok(None),
        Some(Value::String(s)) if s.trim().is_empty() => Ok(None),
        Some(Value::String(s)) if s.trim().chars().count() <= MAX_NOTES_CHARS => {
            Ok(Some(s.trim().to_string()))
        }
        Some(Value::String(_)) => Err(bad(format!("{field} must be at most 4000 characters"))),
        Some(_) => Err(bad(format!("{field} must be a string or null"))),
    }
}

fn validate_iso_date(raw: &str, field: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.len() != 10 {
        return Err(bad(format!("{field} must be YYYY-MM-DD")));
    }
    NaiveDate::parse_from_str(s, "%Y-%m-%d")
        .map(|d| d.to_string())
        .map_err(|_| bad(format!("{field} must be YYYY-MM-DD")))
}

fn parse_satang_value(val: &Value, field: &str) -> Result<i64, AppError> {
    let n = val
        .as_i64()
        .ok_or_else(|| bad(format!("{field} must be an integer")))?;
    if !(1..=MAX_AMOUNT_SATANG).contains(&n) {
        return Err(bad(format!(
            "{field} must be between 1 and {MAX_AMOUNT_SATANG}"
        )));
    }
    Ok(n)
}

fn parse_object(bytes: &[u8]) -> Result<Map<String, Value>, AppError> {
    match serde_json::from_slice(bytes).map_err(|_| bad("invalid JSON body"))? {
        Value::Object(map) => Ok(map),
        _ => Err(bad("request body must be an object")),
    }
}

pub fn parse_role_body(raw_id: &str, bytes: &[u8]) -> Result<ValidatedRoleInput, AppError> {
    let id = validate_id(raw_id)?;
    let obj = parse_object(bytes)?;
    let company = require_short_text(&obj, "company")?;
    let title = require_short_text(&obj, "title")?;
    let start_raw = obj
        .get("startDate")
        .and_then(Value::as_str)
        .ok_or_else(|| bad("startDate must be YYYY-MM-DD"))?;
    let start_date = validate_iso_date(start_raw, "startDate")?;
    let end_date = match obj.get("endDate") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) if s.trim().is_empty() => None,
        Some(Value::String(s)) => Some(validate_iso_date(s, "endDate")?),
        Some(_) => return Err(bad("endDate must be YYYY-MM-DD or null")),
    };
    if let Some(end) = end_date.as_deref()
        && end < start_date.as_str()
    {
        return Err(bad("endDate must be on or after startDate"));
    }
    let notes = optional_notes(&obj, "notes")?;
    Ok(ValidatedRoleInput {
        id,
        company,
        title,
        start_date,
        end_date,
        notes,
    })
}

pub fn parse_pay_body(
    raw_role_id: &str,
    raw_id: &str,
    bytes: &[u8],
) -> Result<ValidatedPayInput, AppError> {
    let role_id = validate_id(raw_role_id)?;
    let id = validate_id(raw_id)?;
    let obj = parse_object(bytes)?;
    let eff_raw = obj
        .get("effectiveDate")
        .and_then(Value::as_str)
        .ok_or_else(|| bad("effectiveDate must be YYYY-MM-DD"))?;
    let effective_date = validate_iso_date(eff_raw, "effectiveDate")?;
    let monthly_val = obj
        .get("monthlySatang")
        .ok_or_else(|| bad("monthlySatang must be an integer"))?;
    let monthly_satang = parse_satang_value(monthly_val, "monthlySatang")?;
    let bonus_satang = match obj.get("bonusSatang") {
        None | Some(Value::Null) => None,
        Some(v) => Some(parse_satang_value(v, "bonusSatang")?),
    };
    let note = optional_notes(&obj, "note")?;
    Ok(ValidatedPayInput {
        id,
        role_id,
        effective_date,
        monthly_satang,
        bonus_satang,
        note,
    })
}
