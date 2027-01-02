use crate::error::AppError;
use everything_domain::{HabitKind, HabitParams, parse_hhmm};
use serde_json::Value;
use std::collections::HashSet;
use std::fmt;

const MAX_ID_CHARS: usize = 128;
const MAX_NAME_CHARS: usize = 100;
const MAX_TAG_ID_CHARS: usize = 128;
const MAX_TAGS: usize = 20;
const MAX_WORKOUT_MINUTES: i64 = 1440;
const MAX_STEPS: i64 = 200_000;

pub struct ValidatedHabitInput {
    pub id: String,
    pub name: String,
    pub kind: HabitKind,
    pub params: HabitParams,
    pub params_json: String,
    pub per_week: u8,
}

impl fmt::Debug for ValidatedHabitInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedHabitInput")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .field("per_week", &self.per_week)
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
        return Err(bad(format!(
            "id must be 1..={MAX_ID_CHARS} safe characters"
        )));
    }
    Ok(s.to_string())
}

fn validate_name(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty() || s.chars().count() > MAX_NAME_CHARS || s.chars().any(char::is_control) {
        return Err(bad(format!("name must be 1..={MAX_NAME_CHARS} characters")));
    }
    Ok(s.to_string())
}

fn parse_kind(raw: &str) -> Result<HabitKind, AppError> {
    match raw.trim() {
        "nfc" => Ok(HabitKind::Nfc),
        "workout" => Ok(HabitKind::Workout),
        "sleep" => Ok(HabitKind::Sleep),
        "steps" => Ok(HabitKind::Steps),
        _ => Err(bad("kind must be nfc, workout, sleep, or steps")),
    }
}

fn validate_tag_ids(raw: &Value) -> Result<Vec<String>, AppError> {
    let arr = raw
        .as_array()
        .ok_or_else(|| bad("params.tagIds must be an array"))?;
    if arr.len() > MAX_TAGS {
        return Err(bad(format!("params.tagIds allows at most {MAX_TAGS} tags")));
    }
    let mut seen = HashSet::new();
    let mut out = Vec::with_capacity(arr.len());
    for item in arr {
        let s = item
            .as_str()
            .ok_or_else(|| bad("each tagId must be a string"))?
            .trim();
        if s.is_empty() || s.chars().count() > MAX_TAG_ID_CHARS || s.chars().any(char::is_control) {
            return Err(bad(format!(
                "each tagId must be 1..={MAX_TAG_ID_CHARS} characters"
            )));
        }
        if seen.insert(s.to_ascii_lowercase()) {
            out.push(s.to_string());
        }
    }
    Ok(out)
}

fn validate_bed_before(val: Option<&Value>) -> Result<Option<String>, AppError> {
    match val {
        None | Some(Value::Null) => Ok(None),
        Some(Value::String(s)) if s.trim().is_empty() => Ok(None),
        Some(Value::String(s)) => {
            let normalized = parse_hhmm(s.trim())
                .map_err(|_| bad("params.bedBefore must be HH:MM (24-hour)"))?;
            Ok(Some(normalized))
        }
        Some(_) => Err(bad("params.bedBefore must be HH:MM or null")),
    }
}

pub fn validate_params(kind: HabitKind, raw: &Value) -> Result<HabitParams, AppError> {
    let obj = raw
        .as_object()
        .ok_or_else(|| bad("params must be an object"))?;
    match kind {
        HabitKind::Nfc => Ok(HabitParams::Nfc {
            tag_ids: validate_tag_ids(
                obj.get("tagIds")
                    .ok_or_else(|| bad("params.tagIds is required"))?,
            )?,
        }),
        HabitKind::Workout => {
            let min_minutes = obj
                .get("minMinutes")
                .and_then(Value::as_i64)
                .ok_or_else(|| bad("params.minMinutes must be an integer"))?;
            if !(1..=MAX_WORKOUT_MINUTES).contains(&min_minutes) {
                return Err(bad(format!(
                    "params.minMinutes must be 1..={MAX_WORKOUT_MINUTES}"
                )));
            }
            Ok(HabitParams::Workout { min_minutes })
        }
        HabitKind::Sleep => {
            let min_hours = obj
                .get("minHours")
                .and_then(Value::as_f64)
                .ok_or_else(|| bad("params.minHours must be a number"))?;
            if !min_hours.is_finite() || min_hours <= 0.0 || min_hours > 24.0 {
                return Err(bad("params.minHours must be > 0 and <= 24"));
            }
            Ok(HabitParams::Sleep {
                min_hours,
                bed_before: validate_bed_before(obj.get("bedBefore"))?,
            })
        }
        HabitKind::Steps => {
            let min_steps = obj
                .get("minSteps")
                .and_then(Value::as_i64)
                .ok_or_else(|| bad("params.minSteps must be an integer"))?;
            if !(1..=MAX_STEPS).contains(&min_steps) {
                return Err(bad(format!("params.minSteps must be 1..={MAX_STEPS}")));
            }
            Ok(HabitParams::Steps { min_steps })
        }
    }
}

pub fn parse_put_body(raw_id: &str, bytes: &[u8]) -> Result<ValidatedHabitInput, AppError> {
    let id = validate_id(raw_id)?;
    let root: Value = serde_json::from_slice(bytes).map_err(|_| bad("invalid JSON body"))?;
    let obj = root
        .as_object()
        .ok_or_else(|| bad("request body must be an object"))?;
    let name = validate_name(
        obj.get("name")
            .and_then(Value::as_str)
            .ok_or_else(|| bad("name must be a string"))?,
    )?;
    let kind = parse_kind(
        obj.get("kind")
            .and_then(Value::as_str)
            .ok_or_else(|| bad("kind must be a string"))?,
    )?;
    let per_week_i64 = obj
        .get("perWeek")
        .and_then(Value::as_i64)
        .ok_or_else(|| bad("perWeek must be an integer"))?;
    if !(1..=7).contains(&per_week_i64) {
        return Err(bad("perWeek must be 1..=7"));
    }
    let per_week = u8::try_from(per_week_i64).map_err(|_| bad("perWeek must be 1..=7"))?;
    let params = validate_params(
        kind,
        obj.get("params").ok_or_else(|| bad("params is required"))?,
    )?;
    let params_json = serde_json::to_string(&params)
        .map_err(|err| AppError::Internal(format!("serialize habit params failed: {err}")))?;
    Ok(ValidatedHabitInput {
        id,
        name,
        kind,
        params,
        params_json,
        per_week,
    })
}
