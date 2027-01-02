use crate::error::AppError;
use chrono::{NaiveDate, Utc};
use everything_domain::local_day_bkk;

pub const MAX_ID_CHARS: usize = 200;
pub const MAX_NAME_CHARS: usize = 120;
pub const MAX_NOTE_CHARS: usize = 4000;
pub const MAX_HOW_MET_CHARS: usize = 1000;
pub const MAX_RELATIONSHIP_CHARS: usize = 60;
pub const MAX_MEETING_NOTE_CHARS: usize = 4000;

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

pub fn normalize_text(
    raw: &str,
    field: &str,
    max_chars: usize,
    allow_newlines: bool,
) -> Result<Option<String>, AppError> {
    let s = raw.trim();
    if s.is_empty() {
        return Ok(None);
    }
    let bad_control = s
        .chars()
        .any(|c| c.is_control() && !(allow_newlines && matches!(c, '\n' | '\r')));
    if s.chars().count() > max_chars || bad_control {
        return Err(AppError::BadRequest(format!(
            "{field} must be at most {max_chars} characters"
        )));
    }
    Ok(Some(s.to_string()))
}

pub fn validate_text_patch(
    raw: Option<Option<String>>,
    field: &str,
    max_chars: usize,
    allow_newlines: bool,
) -> Result<Option<Option<String>>, AppError> {
    match raw {
        None => Ok(None),
        Some(None) => Ok(Some(None)),
        Some(Some(s)) => Ok(Some(normalize_text(&s, field, max_chars, allow_newlines)?)),
    }
}

fn valid_ymd_shape(s: &str) -> bool {
    s.len() == 10
        && s.as_bytes()[4] == b'-'
        && s.as_bytes()[7] == b'-'
        && s.bytes().enumerate().all(|(i, b)| {
            if i == 4 || i == 7 {
                b == b'-'
            } else {
                b.is_ascii_digit()
            }
        })
}

pub fn validate_date_value(raw: &str, field: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if !valid_ymd_shape(s) || NaiveDate::parse_from_str(s, "%Y-%m-%d").is_err() {
        return Err(AppError::BadRequest(format!("{field} must be YYYY-MM-DD")));
    }
    Ok(s.to_string())
}

pub fn validate_date_patch(
    raw: Option<Option<String>>,
    field: &str,
) -> Result<Option<Option<String>>, AppError> {
    match raw {
        None => Ok(None),
        Some(None) => Ok(Some(None)),
        Some(Some(s)) => {
            if s.trim().is_empty() {
                Ok(Some(None))
            } else {
                Ok(Some(Some(validate_date_value(&s, field)?)))
            }
        }
    }
}

pub fn validate_birthday_patch(
    raw: Option<Option<String>>,
) -> Result<Option<Option<String>>, AppError> {
    match raw {
        None => Ok(None),
        Some(None) => Ok(Some(None)),
        Some(Some(s)) => {
            let t = s.trim();
            if t.is_empty() {
                return Ok(Some(None));
            }
            if t.len() == 10 {
                return Ok(Some(Some(validate_date_value(t, "birthday")?)));
            }
            let shaped = t.len() == 5
                && t.as_bytes()[2] == b'-'
                && t.bytes().enumerate().all(|(i, b)| {
                    if i == 2 {
                        b == b'-'
                    } else {
                        b.is_ascii_digit()
                    }
                });
            let full = format!("2000-{t}");
            if !shaped || NaiveDate::parse_from_str(&full, "%Y-%m-%d").is_err() {
                return Err(AppError::BadRequest(
                    "birthday must be YYYY-MM-DD or MM-DD".to_string(),
                ));
            }
            Ok(Some(Some(t.to_string())))
        }
    }
}

pub fn validate_meeting_date(raw: &str, today_bkk: &str) -> Result<String, AppError> {
    let date = validate_date_value(raw, "date")?;
    if date.as_str() > today_bkk {
        return Err(AppError::BadRequest(
            "date must not be in the future".to_string(),
        ));
    }
    Ok(date)
}

pub fn today_bkk() -> Result<String, AppError> {
    local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)
}
