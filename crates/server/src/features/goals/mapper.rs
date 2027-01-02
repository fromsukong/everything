use crate::error::AppError;
use crate::features::goals::validate_fields::{ParsedGoalStep, StepDueDateInput};
use everything_domain::{GoalMeasure, GoalStatus, GoalStep};
use rusqlite::Row;
use serde_json::Value;
use std::collections::HashMap;
use std::fmt;

pub struct RawGoalRow {
    pub id: String,
    pub title: String,
    pub note: Option<String>,
    pub area_id: Option<String>,
    pub start_date: String,
    pub target_date: Option<String>,
    pub measure_kind: String,
    pub measure_params_json: String,
    pub steps_json: String,
    pub status: String,
    pub created_at: String,
}

impl fmt::Debug for RawGoalRow {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("RawGoalRow")
            .field("id", &self.id)
            .field("measure_kind", &self.measure_kind)
            .field("status", &self.status)
            .finish_non_exhaustive()
    }
}

pub struct DecodedGoal {
    pub id: String,
    pub title: String,
    pub note: Option<String>,
    pub area_id: Option<String>,
    pub start_date: String,
    pub target_date: Option<String>,
    pub measure: GoalMeasure,
    pub steps: Vec<GoalStep>,
    pub status: GoalStatus,
}

impl fmt::Debug for DecodedGoal {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DecodedGoal")
            .field("id", &self.id)
            .field("area_id", &self.area_id)
            .field("measure_kind", &self.measure.kind_str())
            .field("status", &self.status)
            .finish_non_exhaustive()
    }
}

pub fn map_goal(r: &Row<'_>) -> Result<RawGoalRow, rusqlite::Error> {
    Ok(RawGoalRow {
        id: r.get(0)?,
        title: r.get(1)?,
        note: r.get(2)?,
        area_id: r.get(3)?,
        start_date: r.get(4)?,
        target_date: r.get(5)?,
        measure_kind: r.get(6)?,
        measure_params_json: r.get(7)?,
        steps_json: r.get(8)?,
        status: r.get(9)?,
        created_at: r.get(10)?,
    })
}

pub fn decode_goal(row: RawGoalRow) -> Result<DecodedGoal, AppError> {
    let params: Value = serde_json::from_str(&row.measure_params_json)
        .map_err(|_| AppError::Internal("stored goal measure params are invalid JSON".into()))?;
    let measure = match row.measure_kind.as_str() {
        "none" => GoalMeasure::None,
        "weight" => GoalMeasure::Weight {
            target_kg: params
                .get("targetKg")
                .and_then(Value::as_f64)
                .ok_or_else(|| AppError::Internal("stored weight targetKg missing".into()))?,
        },
        "save" => GoalMeasure::Save {
            target_satang: params
                .get("targetSatang")
                .and_then(Value::as_i64)
                .ok_or_else(|| AppError::Internal("stored save targetSatang missing".into()))?,
        },
        "spend" => GoalMeasure::Spend {
            limit_satang: params
                .get("limitSatang")
                .and_then(Value::as_i64)
                .ok_or_else(|| AppError::Internal("stored spend limitSatang missing".into()))?,
            space: params
                .get("space")
                .and_then(Value::as_str)
                .unwrap_or("all")
                .to_string(),
        },
        "habit" => GoalMeasure::Habit {
            habit_id: params
                .get("habitId")
                .and_then(Value::as_str)
                .ok_or_else(|| AppError::Internal("stored habit habitId missing".into()))?
                .to_string(),
        },
        "career" => GoalMeasure::Career {
            role_id: match params.get("roleId") {
                None | Some(Value::Null) => None,
                Some(Value::String(s)) => Some(s.clone()),
                Some(_) => {
                    return Err(AppError::Internal("stored career roleId is invalid".into()));
                }
            },
        },
        _ => {
            return Err(AppError::Internal(
                "stored goal measure kind is invalid".into(),
            ));
        }
    };
    let steps: Vec<GoalStep> = serde_json::from_str(&row.steps_json)
        .map_err(|_| AppError::Internal("stored goal steps are invalid JSON".into()))?;
    let status = GoalStatus::parse(&row.status)
        .ok_or_else(|| AppError::Internal("stored goal status is invalid".into()))?;
    Ok(DecodedGoal {
        id: row.id,
        title: row.title,
        note: row.note,
        area_id: row.area_id,
        start_date: row.start_date,
        target_date: row.target_date,
        measure,
        steps,
        status,
    })
}

/// Merges incoming steps with previously stored due dates when `dueDate` key is absent.
pub(crate) fn resolve_steps_json(
    incoming: &[ParsedGoalStep],
    stored_steps_json: Option<&str>,
) -> Result<String, AppError> {
    let existing_due_dates: HashMap<String, String> = match stored_steps_json {
        Some(raw) => serde_json::from_str::<Vec<GoalStep>>(raw)
            .map_err(|_| AppError::Internal("stored goal steps are invalid JSON".into()))?
            .into_iter()
            .filter_map(|s| s.due_date.map(|d| (s.id, d)))
            .collect(),
        None => HashMap::new(),
    };
    let resolved: Vec<GoalStep> = incoming
        .iter()
        .map(|s| GoalStep {
            id: s.id.clone(),
            title: s.title.clone(),
            done: s.done,
            due_date: match &s.due_date {
                StepDueDateInput::Set(d) => Some(d.clone()),
                StepDueDateInput::Clear => None,
                StepDueDateInput::Keep => existing_due_dates.get(&s.id).cloned(),
            },
        })
        .collect();
    serde_json::to_string(&resolved)
        .map_err(|_| AppError::Internal("serialize goal steps failed".into()))
}
