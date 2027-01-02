use crate::error::AppError;
use crate::features::goals::validate::{validate_id, validate_iso_date};
use everything_domain::GoalMeasure;
use serde_json::{Value, json};
use std::collections::HashSet;

pub(crate) enum StepDueDateInput {
    Keep,
    Clear,
    Set(String),
}

pub(crate) struct ParsedGoalStep {
    pub id: String,
    pub title: String,
    pub done: bool,
    pub due_date: StepDueDateInput,
}

const MAX_SPACE_CHARS: usize = 200;
const MAX_STEPS: usize = 50;
const MAX_STEP_TITLE_CHARS: usize = 200;
const MIN_WEIGHT_KG: f64 = 20.0;
const MAX_WEIGHT_KG: f64 = 300.0;
const MAX_MONEY_SATANG: i64 = 10_000_000_000_000; // 1e13 satang

fn bad(msg: &'static str) -> AppError {
    AppError::BadRequest(msg.to_string())
}

pub(crate) fn parse_measure(raw: &Value) -> Result<(GoalMeasure, String), AppError> {
    let obj = raw
        .as_object()
        .ok_or_else(|| bad("measure must be an object"))?;
    let kind = obj
        .get("kind")
        .and_then(Value::as_str)
        .ok_or_else(|| bad("measure.kind is required"))?;
    match kind {
        "none" => Ok((GoalMeasure::None, "{}".to_string())),
        "weight" => {
            let kg = obj
                .get("targetKg")
                .and_then(Value::as_f64)
                .ok_or_else(|| bad("measure.targetKg must be a number"))?;
            if !kg.is_finite() || !(MIN_WEIGHT_KG..=MAX_WEIGHT_KG).contains(&kg) {
                return Err(bad("measure.targetKg must be between 20 and 300"));
            }
            Ok((
                GoalMeasure::Weight { target_kg: kg },
                json!({ "targetKg": kg }).to_string(),
            ))
        }
        "save" => {
            let satang = obj
                .get("targetSatang")
                .and_then(Value::as_i64)
                .ok_or_else(|| bad("measure.targetSatang must be an integer"))?;
            if satang <= 0 || satang > MAX_MONEY_SATANG {
                return Err(bad("measure.targetSatang must be between 1 and 1e13"));
            }
            Ok((
                GoalMeasure::Save {
                    target_satang: satang,
                },
                json!({ "targetSatang": satang }).to_string(),
            ))
        }
        "spend" => {
            let satang = obj
                .get("limitSatang")
                .and_then(Value::as_i64)
                .ok_or_else(|| bad("measure.limitSatang must be an integer"))?;
            if satang <= 0 || satang > MAX_MONEY_SATANG {
                return Err(bad("measure.limitSatang must be between 1 and 1e13"));
            }
            let space = match obj.get("space") {
                None | Some(Value::Null) => "all".to_string(),
                Some(Value::String(s)) => {
                    let t = s.trim();
                    if t.is_empty()
                        || t.chars().count() > MAX_SPACE_CHARS
                        || t.chars().any(char::is_control)
                    {
                        return Err(bad("measure.space is invalid"));
                    }
                    t.to_string()
                }
                Some(_) => return Err(bad("measure.space must be a string")),
            };
            Ok((
                GoalMeasure::Spend {
                    limit_satang: satang,
                    space: space.clone(),
                },
                json!({ "limitSatang": satang, "space": space }).to_string(),
            ))
        }
        "habit" => {
            let habit_id = validate_id(
                obj.get("habitId")
                    .and_then(Value::as_str)
                    .ok_or_else(|| bad("measure.habitId must be a string"))?,
            )
            .map_err(|_| bad("measure.habitId is invalid"))?;
            Ok((
                GoalMeasure::Habit {
                    habit_id: habit_id.clone(),
                },
                json!({ "habitId": habit_id }).to_string(),
            ))
        }
        "career" => {
            let role_id = match obj.get("roleId") {
                None | Some(Value::Null) => None,
                Some(Value::String(s)) => {
                    Some(validate_id(s).map_err(|_| bad("measure.roleId is invalid"))?)
                }
                Some(_) => return Err(bad("measure.roleId must be a string or null")),
            };
            let params = match &role_id {
                Some(id) => json!({ "roleId": id }).to_string(),
                None => "{}".to_string(),
            };
            Ok((GoalMeasure::Career { role_id }, params))
        }
        _ => Err(bad(
            "measure.kind must be none, weight, save, spend, habit, or career",
        )),
    }
}

pub(crate) fn parse_steps(raw: Option<&Value>) -> Result<Vec<ParsedGoalStep>, AppError> {
    let Some(val) = raw else {
        return Ok(Vec::new());
    };
    let arr = val
        .as_array()
        .ok_or_else(|| bad("steps must be an array"))?;
    if arr.len() > MAX_STEPS {
        return Err(bad("steps allows at most 50 items"));
    }
    let mut seen = HashSet::with_capacity(arr.len());
    let mut out = Vec::with_capacity(arr.len());
    for item in arr {
        let obj = item
            .as_object()
            .ok_or_else(|| bad("each step must be an object"))?;
        let id = validate_id(
            obj.get("id")
                .and_then(Value::as_str)
                .ok_or_else(|| bad("step id must be a string"))?,
        )
        .map_err(|_| bad("step id is invalid"))?;
        if !seen.insert(id.clone()) {
            return Err(bad("step ids must be unique"));
        }
        let title = obj
            .get("title")
            .and_then(Value::as_str)
            .ok_or_else(|| bad("step title must be a string"))?
            .trim();
        if title.is_empty()
            || title.chars().count() > MAX_STEP_TITLE_CHARS
            || title.chars().any(char::is_control)
        {
            return Err(bad("step title must be 1..=200 characters"));
        }
        let done = obj.get("done").and_then(Value::as_bool).unwrap_or(false);
        let due_date = match obj.get("dueDate") {
            None => StepDueDateInput::Keep,
            Some(Value::Null) => StepDueDateInput::Clear,
            Some(Value::String(s)) => {
                StepDueDateInput::Set(validate_iso_date(s, "step dueDate must be YYYY-MM-DD")?)
            }
            Some(_) => return Err(bad("step dueDate must be YYYY-MM-DD or null")),
        };
        out.push(ParsedGoalStep {
            id,
            title: title.to_string(),
            done,
            due_date,
        });
    }
    Ok(out)
}
