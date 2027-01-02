//! Pure derived goal achievement, status, and career milestone rules.

use crate::career::CareerRoleInput;
use crate::goal_types::{GoalPace, GoalProgress, GoalStatus, GoalStep};
use crate::health::BodyMetric;
use crate::models::local_day_bkk;
use crate::money_ledger_types::MoneySavedSummary;
use chrono::NaiveDate;

fn parse_day(raw: &str) -> Option<NaiveDate> {
    NaiveDate::parse_from_str(raw.trim(), "%Y-%m-%d").ok()
}

/// Career milestone is achieved when an active role (the one named or any) has an
/// end date within `[goal.startDate, today]`.
pub fn career_goal_achieved(
    roles: &[CareerRoleInput],
    role_id: Option<&str>,
    start_date: NaiveDate,
    today: NaiveDate,
) -> bool {
    roles.iter().any(|role| {
        if let Some(wanted) = role_id
            && role.id != wanted
        {
            return false;
        }
        let Some(end) = role.end_date.as_deref().and_then(parse_day) else {
            return false;
        };
        start_date <= end && end <= today
    })
}

pub fn evaluate_career_goal(
    achieved: bool,
    target_date: Option<NaiveDate>,
    today: NaiveDate,
) -> GoalProgress {
    let pace = if !achieved && target_date.is_some_and(|td| today > td) {
        GoalPace::Behind
    } else {
        GoalPace::NoData
    };
    GoalProgress {
        percent: None,
        current: None,
        target: None,
        start: None,
        pace,
        as_of: None,
        week_done: None,
        per_week: None,
        streak: None,
        streak_unit: None,
    }
}

pub fn derive_goal_status(stored: GoalStatus, achieved: bool) -> GoalStatus {
    match stored {
        GoalStatus::Dropped => GoalStatus::Dropped,
        GoalStatus::Done => GoalStatus::Done,
        GoalStatus::Active if achieved => GoalStatus::Done,
        GoalStatus::Active => GoalStatus::Active,
    }
}

pub fn weight_goal_achieved(weights: &[BodyMetric], start_date: NaiveDate, target_kg: f64) -> bool {
    let mut rows: Vec<(NaiveDate, &BodyMetric)> = weights
        .iter()
        .filter(|m| m.metric == "weight_kg" && m.value_num.is_finite())
        .filter_map(|m| {
            let day_str = local_day_bkk(&m.measured_at).ok()?;
            let day = NaiveDate::parse_from_str(&day_str, "%Y-%m-%d").ok()?;
            Some((day, m))
        })
        .collect();
    if rows.is_empty() {
        return false;
    }
    rows.sort_by(|a, b| {
        a.1.measured_at
            .cmp(&b.1.measured_at)
            .then_with(|| a.1.id.cmp(&b.1.id))
    });
    let start_index = rows
        .iter()
        .position(|(d, _)| *d >= start_date)
        .unwrap_or(rows.len() - 1);
    let start_kg = rows[start_index].1.value_num;
    let current_kg = rows[rows.len() - 1].1.value_num;
    if (start_kg - target_kg).abs() < 1e-9 {
        (current_kg - target_kg).abs() < 1e-6
    } else if target_kg < start_kg {
        current_kg <= target_kg
    } else {
        current_kg >= target_kg
    }
}

pub fn save_goal_achieved(saved: &MoneySavedSummary, target_satang: i64) -> bool {
    saved.has_tx && saved.kept_satang >= target_satang
}

pub fn steps_goal_achieved(steps: &[GoalStep]) -> bool {
    !steps.is_empty() && steps.iter().all(|s| s.done)
}
