use crate::error::AppError;
use chrono::NaiveDate;
use serde_json::{Map, Value};
use std::fmt;

const MIN_BIRTH_YEAR: i32 = 1900;
const MAX_NAME_CHARS: usize = 120;
const MAX_PHONE_CHARS: usize = 40;
const MAX_EMAIL_CHARS: usize = 200;
const MAX_LOCATION_CHARS: usize = 200;
const MAX_PURPOSE_CHARS: usize = 500;

pub struct ValidatedProfileInput {
    pub birth_date: Option<Option<String>>,
    pub name: Option<Option<String>>,
    pub phone: Option<Option<String>>,
    pub email: Option<Option<String>>,
    pub location: Option<Option<String>>,
    pub purpose: Option<Option<String>>,
}

impl fmt::Debug for ValidatedProfileInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedProfileInput")
            .field(
                "birth_date",
                &self.birth_date.as_ref().map(|_| "<redacted>"),
            )
            .field("name", &self.name.as_ref().map(|_| "<redacted>"))
            .field("phone", &self.phone.as_ref().map(|_| "<redacted>"))
            .field("email", &self.email.as_ref().map(|_| "<redacted>"))
            .field("location", &self.location.as_ref().map(|_| "<redacted>"))
            .field("purpose", &self.purpose.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

fn bad(msg: &'static str) -> AppError {
    AppError::BadRequest(msg.to_string())
}

fn parse_birth_date(
    obj: &Map<String, Value>,
    today_bkk: NaiveDate,
) -> Result<Option<Option<String>>, AppError> {
    let Some(raw_val) = obj.get("birthDate") else {
        return Ok(None);
    };
    let min_date = NaiveDate::from_ymd_opt(MIN_BIRTH_YEAR, 1, 1)
        .ok_or_else(|| AppError::Internal("invalid minimum birth date bound".to_string()))?;
    match raw_val {
        Value::Null => Ok(Some(None)),
        Value::String(raw) => {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                return Ok(Some(None));
            }
            if trimmed.len() != 10 {
                return Err(bad("birthDate must be YYYY-MM-DD or null"));
            }
            let parsed = NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
                .map_err(|_| bad("birthDate must be YYYY-MM-DD or null"))?;
            if parsed < min_date {
                return Err(bad("birthDate must be on or after 1900-01-01"));
            }
            if parsed > today_bkk {
                return Err(bad("birthDate cannot be in the future"));
            }
            Ok(Some(Some(parsed.format("%Y-%m-%d").to_string())))
        }
        _ => Err(bad("birthDate must be YYYY-MM-DD or null")),
    }
}

fn parse_text_field(
    obj: &Map<String, Value>,
    key: &'static str,
    max_chars: usize,
    allow_newlines: bool,
) -> Result<Option<Option<String>>, AppError> {
    let Some(raw_val) = obj.get(key) else {
        return Ok(None);
    };
    match raw_val {
        Value::Null => Ok(Some(None)),
        Value::String(raw) => {
            let normalized = if allow_newlines {
                raw.replace("\r\n", "\n")
            } else {
                raw.clone()
            };
            let trimmed = normalized.trim();
            if trimmed.is_empty() {
                return Ok(Some(None));
            }
            let has_bad_ctrl = trimmed
                .chars()
                .any(|c| c.is_control() && !(allow_newlines && c == '\n'));
            if trimmed.chars().count() > max_chars || has_bad_ctrl {
                return Err(AppError::BadRequest(format!(
                    "{key} must be at most {max_chars} characters"
                )));
            }
            Ok(Some(Some(trimmed.to_string())))
        }
        _ => Err(AppError::BadRequest(format!(
            "{key} must be a string or null"
        ))),
    }
}

pub fn parse_put_body(
    bytes: &[u8],
    today_bkk: NaiveDate,
) -> Result<ValidatedProfileInput, AppError> {
    let root: Value = serde_json::from_slice(bytes).map_err(|_| bad("invalid JSON body"))?;
    let obj = root
        .as_object()
        .ok_or_else(|| bad("request body must be an object"))?;
    Ok(ValidatedProfileInput {
        birth_date: parse_birth_date(obj, today_bkk)?,
        name: parse_text_field(obj, "name", MAX_NAME_CHARS, false)?,
        phone: parse_text_field(obj, "phone", MAX_PHONE_CHARS, false)?,
        email: parse_text_field(obj, "email", MAX_EMAIL_CHARS, false)?,
        location: parse_text_field(obj, "location", MAX_LOCATION_CHARS, false)?,
        purpose: parse_text_field(obj, "purpose", MAX_PURPOSE_CHARS, true)?,
    })
}
