use crate::error::AppError;
use chrono::NaiveDate;
use serde_json::Value;
use std::fmt;

const MIN_BIRTH_YEAR: i32 = 1900;

pub struct ValidatedProfileInput {
    pub birth_date: Option<String>,
}

impl fmt::Debug for ValidatedProfileInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedProfileInput")
            .field(
                "birth_date",
                &self.birth_date.as_ref().map(|_| "<redacted>"),
            )
            .finish()
    }
}

fn bad(msg: &'static str) -> AppError {
    AppError::BadRequest(msg.to_string())
}

pub fn parse_put_body(
    bytes: &[u8],
    today_bkk: NaiveDate,
) -> Result<ValidatedProfileInput, AppError> {
    let root: Value = serde_json::from_slice(bytes).map_err(|_| bad("invalid JSON body"))?;
    let obj = root
        .as_object()
        .ok_or_else(|| bad("request body must be an object"))?;
    let min_date = NaiveDate::from_ymd_opt(MIN_BIRTH_YEAR, 1, 1)
        .ok_or_else(|| AppError::Internal("invalid minimum birth date bound".to_string()))?;
    let birth_date = match obj.get("birthDate") {
        None => return Err(bad("birthDate is required (YYYY-MM-DD or null)")),
        Some(Value::Null) => None,
        Some(Value::String(raw)) => {
            let trimmed = raw.trim();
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
            Some(parsed.format("%Y-%m-%d").to_string())
        }
        Some(_) => return Err(bad("birthDate must be YYYY-MM-DD or null")),
    };
    Ok(ValidatedProfileInput { birth_date })
}
