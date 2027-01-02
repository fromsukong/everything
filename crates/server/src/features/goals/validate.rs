use crate::error::AppError;
use crate::features::goals::validate_fields::{parse_measure, parse_steps};
use chrono::NaiveDate;
use everything_domain::GoalMeasure;
use serde_json::Value;
use std::fmt;

const MAX_ID_CHARS: usize = 128;
const MAX_TITLE_CHARS: usize = 120;
const MAX_NOTE_CHARS: usize = 2000;

pub struct ValidatedGoalInput {
    pub id: String,
    pub title: String,
    pub note: Option<String>,
    pub area_id: Option<String>,
    pub start_date: String,
    pub target_date: Option<String>,
    pub measure: GoalMeasure,
    pub measure_params_json: String,
    pub steps_json: String,
}

impl fmt::Debug for ValidatedGoalInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedGoalInput")
            .field("id", &self.id)
            .field("area_id", &self.area_id)
            .field("measure_kind", &self.measure.kind_str())
            .finish_non_exhaustive()
    }
}

fn bad(msg: &'static str) -> AppError {
    AppError::BadRequest(msg.to_string())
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

fn validate_iso_date(raw: &str, msg: &'static str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.len() != 10 {
        return Err(bad(msg));
    }
    let parsed = NaiveDate::parse_from_str(s, "%Y-%m-%d").map_err(|_| bad(msg))?;
    Ok(parsed.to_string())
}

pub fn parse_put_body(
    raw_id: &str,
    bytes: &[u8],
    today_bkk: &str,
) -> Result<ValidatedGoalInput, AppError> {
    let id = validate_id(raw_id)?;
    let root: Value = serde_json::from_slice(bytes).map_err(|_| bad("invalid JSON body"))?;
    let obj = root
        .as_object()
        .ok_or_else(|| bad("request body must be an object"))?;
    let title = obj
        .get("title")
        .and_then(Value::as_str)
        .ok_or_else(|| bad("title must be a string"))?
        .trim();
    if title.is_empty()
        || title.chars().count() > MAX_TITLE_CHARS
        || title.chars().any(char::is_control)
    {
        return Err(bad("title must be 1..=120 characters"));
    }
    let note = match obj.get("note") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) => {
            let t = s.trim();
            if t.is_empty() {
                None
            } else if t.chars().count() > MAX_NOTE_CHARS {
                return Err(bad("note must be at most 2000 characters"));
            } else {
                Some(t.to_string())
            }
        }
        Some(_) => return Err(bad("note must be a string or null")),
    };
    let area_id = match obj.get("areaId") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) if s.trim().is_empty() => None,
        Some(Value::String(s)) => Some(validate_id(s).map_err(|_| bad("areaId is invalid"))?),
        Some(_) => return Err(bad("areaId must be a string or null")),
    };
    let start_date = match obj.get("startDate") {
        None | Some(Value::Null) => today_bkk.to_string(),
        Some(Value::String(s)) if s.trim().is_empty() => today_bkk.to_string(),
        Some(Value::String(s)) => validate_iso_date(s, "startDate must be YYYY-MM-DD")?,
        Some(_) => return Err(bad("startDate must be YYYY-MM-DD")),
    };
    let target_date = match obj.get("targetDate") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) if s.trim().is_empty() => None,
        Some(Value::String(s)) => Some(validate_iso_date(s, "targetDate must be YYYY-MM-DD")?),
        Some(_) => return Err(bad("targetDate must be YYYY-MM-DD or null")),
    };
    if let Some(td) = target_date.as_deref()
        && td < start_date.as_str()
    {
        return Err(bad("targetDate must be on or after startDate"));
    }
    let (measure, measure_params_json) = parse_measure(
        obj.get("measure")
            .ok_or_else(|| bad("measure is required"))?,
    )?;
    let steps = parse_steps(obj.get("steps"))?;
    let steps_json = serde_json::to_string(&steps)
        .map_err(|_| AppError::Internal("serialize goal steps failed".into()))?;
    Ok(ValidatedGoalInput {
        id,
        title: title.to_string(),
        note,
        area_id,
        start_date,
        target_date,
        measure,
        measure_params_json,
        steps_json,
    })
}
