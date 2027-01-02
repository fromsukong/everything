//! Pure goal progress evaluation. All dates use Asia/Bangkok (UTC+7).

pub use crate::goal_types::{
    Goal, GoalMeasure, GoalMetricValue, GoalPace, GoalProgress, GoalStatus, GoalStep,
};
use crate::habits::{DayState, HabitProgress};
use crate::health::BodyMetric;
use crate::models::local_day_bkk;
use crate::money_ledger_types::MoneySavedSummary;
use crate::repeat::days_in_month;
use chrono::{Datelike, NaiveDate};

const WEIGHT_PACE_TOLERANCE_KG: f64 = 0.3;

fn elapsed_fraction(start: NaiveDate, target: NaiveDate, today: NaiveDate) -> f64 {
    if target <= start {
        return 1.0;
    }
    let total = (target - start).num_days() as f64;
    let elapsed = (today - start).num_days() as f64;
    (elapsed / total).clamp(0.0, 1.0)
}

fn round_pct(raw: f64) -> i64 {
    raw.clamp(0.0, 100.0).round() as i64
}

pub fn evaluate_weight_goal(
    weights: &[BodyMetric],
    start_date: NaiveDate,
    target_date: Option<NaiveDate>,
    target_kg: f64,
    today: NaiveDate,
) -> GoalProgress {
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
        return GoalProgress::no_data(Some(GoalMetricValue::Float(target_kg)), None, None);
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
    // With no later reading there is no movement to judge yet.
    let only_start = start_index == rows.len() - 1;

    let (percent, pace) = if (start_kg - target_kg).abs() < 1e-9 {
        let reached = (current_kg - target_kg).abs() < 1e-6;
        (
            if reached { 100 } else { 0 },
            if reached {
                GoalPace::OnTrack
            } else {
                GoalPace::Behind
            },
        )
    } else {
        let losing = target_kg < start_kg;
        let reached = if losing {
            current_kg <= target_kg
        } else {
            current_kg >= target_kg
        };
        let pct = if reached {
            100
        } else {
            round_pct(((start_kg - current_kg) / (start_kg - target_kg)) * 100.0)
        };
        let pace = if reached {
            GoalPace::OnTrack
        } else if let Some(td) = target_date {
            let expected =
                start_kg + (target_kg - start_kg) * elapsed_fraction(start_date, td, today);
            let on_track = if losing {
                current_kg <= expected + WEIGHT_PACE_TOLERANCE_KG
            } else {
                current_kg >= expected - WEIGHT_PACE_TOLERANCE_KG
            };
            if on_track {
                GoalPace::OnTrack
            } else {
                GoalPace::Behind
            }
        } else if only_start {
            GoalPace::NoData
        } else if (losing && current_kg < start_kg) || (!losing && current_kg > start_kg) {
            GoalPace::OnTrack
        } else {
            GoalPace::Behind
        };
        (pct, pace)
    };

    GoalProgress {
        percent: Some(percent),
        current: Some(GoalMetricValue::Float(current_kg)),
        target: Some(GoalMetricValue::Float(target_kg)),
        start: Some(GoalMetricValue::Float(start_kg)),
        pace,
        as_of: None,
        week_done: None,
        per_week: None,
        streak: None,
        streak_unit: None,
    }
}

pub fn evaluate_save_goal(
    saved: &MoneySavedSummary,
    start_date: NaiveDate,
    target_date: Option<NaiveDate>,
    target_satang: i64,
    today: NaiveDate,
) -> GoalProgress {
    if !saved.has_tx {
        return GoalProgress::no_data(
            Some(GoalMetricValue::Int(target_satang)),
            Some(GoalMetricValue::Int(0)),
            saved.statement_through.clone(),
        );
    }
    let current = saved.kept_satang;
    let percent = round_pct((current as f64 / target_satang as f64) * 100.0);
    let pace = if current >= target_satang {
        GoalPace::OnTrack
    } else if let Some(td) = target_date {
        let expected = target_satang as f64 * elapsed_fraction(start_date, td, today);
        if (current as f64) >= expected - 1e-6 {
            GoalPace::OnTrack
        } else {
            GoalPace::Behind
        }
    } else if current >= 0 {
        GoalPace::OnTrack
    } else {
        GoalPace::Behind
    };
    GoalProgress {
        percent: Some(percent),
        current: Some(GoalMetricValue::Int(current)),
        target: Some(GoalMetricValue::Int(target_satang)),
        start: Some(GoalMetricValue::Int(0)),
        pace,
        as_of: saved.statement_through.clone(),
        week_done: None,
        per_week: None,
        streak: None,
        streak_unit: None,
    }
}

pub fn evaluate_spend_goal(
    spent_satang: i64,
    limit_satang: i64,
    statement_through: Option<String>,
    today: NaiveDate,
) -> GoalProgress {
    let percent = round_pct((spent_satang as f64 / limit_satang as f64) * 100.0);
    let day = today.day() as f64;
    let dim = days_in_month(today.year(), today.month()) as f64;
    let pace = if spent_satang > limit_satang {
        GoalPace::Over
    } else if (spent_satang as f64) <= (limit_satang as f64) * day / dim + 1e-6 {
        GoalPace::OnTrack
    } else {
        GoalPace::Behind
    };
    GoalProgress {
        percent: Some(percent),
        current: Some(GoalMetricValue::Int(spent_satang)),
        target: Some(GoalMetricValue::Int(limit_satang)),
        start: Some(GoalMetricValue::Int(0)),
        pace,
        as_of: statement_through,
        week_done: None,
        per_week: None,
        streak: None,
        streak_unit: None,
    }
}

pub fn evaluate_habit_goal(habit: Option<&HabitProgress>, today: NaiveDate) -> GoalProgress {
    let Some(hp) = habit else {
        return GoalProgress::no_data(None, None, None);
    };
    let week_done = hp.week_done;
    let per_week = hp.per_week;
    let goal = u32::from(per_week);
    let percent = round_pct((week_done as f64 / goal.max(1) as f64) * 100.0);
    let days_after_today = 6u32.saturating_sub(today.weekday().num_days_from_monday());
    let today_open = if hp.today == DayState::Done { 0 } else { 1 };
    let open_days = today_open + days_after_today;
    let pace = if week_done >= goal || week_done + open_days >= goal {
        GoalPace::OnTrack
    } else {
        GoalPace::Behind
    };
    GoalProgress {
        percent: Some(percent),
        current: Some(GoalMetricValue::Int(i64::from(week_done))),
        target: Some(GoalMetricValue::Int(i64::from(per_week))),
        start: Some(GoalMetricValue::Int(0)),
        pace,
        as_of: None,
        week_done: Some(week_done),
        per_week: Some(per_week),
        streak: Some(hp.streak),
        streak_unit: Some(hp.streak_unit),
    }
}

pub fn evaluate_steps_goal(
    steps: &[GoalStep],
    start_date: NaiveDate,
    target_date: Option<NaiveDate>,
    today: NaiveDate,
) -> GoalProgress {
    if steps.is_empty() {
        return GoalProgress::no_data(None, None, None);
    }
    let done = steps.iter().filter(|s| s.done).count() as i64;
    let total = steps.len() as i64;
    let percent = round_pct((done as f64 / total as f64) * 100.0);
    let step_due_date = |s: &GoalStep| {
        s.due_date
            .as_deref()
            .and_then(|d| NaiveDate::parse_from_str(d, "%Y-%m-%d").ok())
    };
    let has_overdue_step = steps
        .iter()
        .any(|s| !s.done && step_due_date(s).is_some_and(|d| d < today));
    let all_undone_dated = steps
        .iter()
        .filter(|s| !s.done)
        .all(|s| step_due_date(s).is_some());
    let pace = if done == total {
        GoalPace::OnTrack
    } else if target_date.is_some_and(|td| today > td) || has_overdue_step {
        GoalPace::Behind
    } else if all_undone_dated {
        GoalPace::OnTrack
    } else if let Some(td) = target_date {
        let frac = elapsed_fraction(start_date, td, today);
        if (done as f64 / total as f64) >= frac - 1e-6 {
            GoalPace::OnTrack
        } else {
            GoalPace::Behind
        }
    } else {
        GoalPace::OnTrack
    };
    GoalProgress {
        percent: Some(percent),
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
