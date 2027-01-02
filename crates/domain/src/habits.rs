//! Pure habit tracking evaluation driven solely by measured activity, health, and NFC events.
//! All dates and day boundaries use Asia/Bangkok (UTC+7).

use crate::blocks::bkk_offset;
pub use crate::habit_types::{
    DayState, HabitDay, HabitDefinition, HabitEvidence, HabitKind, HabitParams, HabitProgress,
    StreakUnit,
};
use crate::models::local_day_bkk;
use crate::repeat::parse_hhmm;
use chrono::{DateTime, Datelike, Days, NaiveDate, NaiveTime, TimeZone};
use std::collections::HashMap;

const MINUTE_MS: i64 = 60_000;

/// Cutoff instant in epoch ms for `bed_before` (`HH:MM`) relative to `wake_date`.
/// Hours >= 12 belong to the evening before; hours < 12 belong to `wake_date`.
pub fn bed_before_cutoff_ms(wake_date: NaiveDate, hhmm: &str) -> Option<i64> {
    let normalized = parse_hhmm(hhmm).ok()?;
    let hour: u32 = normalized.get(0..2)?.parse().ok()?;
    let minute: u32 = normalized.get(3..5)?.parse().ok()?;
    let bkk = bkk_offset().ok()?;
    let target_date = if hour >= 12 {
        wake_date.checked_sub_days(Days::new(1))?
    } else {
        wake_date
    };
    let time = NaiveTime::from_hms_opt(hour, minute, 0)?;
    bkk.from_local_datetime(&target_date.and_time(time))
        .single()
        .map(|dt| dt.timestamp_millis())
}

fn is_met(habit: &HabitDefinition, date: NaiveDate, key: &str, ev: &HabitEvidence) -> bool {
    match &habit.params {
        HabitParams::Nfc { tag_ids } => ev.nfc_tags_by_day.get(key).is_some_and(|seen| {
            tag_ids
                .iter()
                .map(|t| t.trim().to_ascii_lowercase())
                .any(|t| !t.is_empty() && seen.contains(&t))
        }),
        HabitParams::Workout { min_minutes } => {
            ev.workout_ms_by_day.get(key).copied().unwrap_or(0)
                >= min_minutes.saturating_mul(MINUTE_MS)
        }
        HabitParams::Steps { min_steps } => {
            ev.steps_by_day.get(key).copied().unwrap_or(0) >= *min_steps
        }
        HabitParams::Sleep {
            min_hours,
            bed_before,
        } => {
            let Some(night) = ev.sleep_by_day.get(key) else {
                return false;
            };
            let night_minutes = night
                .duration_minutes
                .saturating_sub(night.nap_minutes)
                .max(0);
            if (night_minutes as f64) + 1e-9 < min_hours * 60.0 {
                return false;
            }
            match bed_before.as_deref() {
                Some(hhmm) => {
                    let Some(cutoff) = bed_before_cutoff_ms(date, hhmm) else {
                        return false;
                    };
                    DateTime::parse_from_rfc3339(night.start_iso.trim())
                        .is_ok_and(|start| start.timestamp_millis() <= cutoff)
                }
                None => true,
            }
        }
    }
}

fn day_state(
    habit: &HabitDefinition,
    date: NaiveDate,
    today: NaiveDate,
    created: NaiveDate,
    ev: &HabitEvidence,
) -> DayState {
    let key = date.to_string();
    if is_met(habit, date, &key, ev) {
        return match habit.kind {
            HabitKind::Nfc | HabitKind::Workout => DayState::Done,
            HabitKind::Sleep | HabitKind::Steps if date < created => DayState::Before,
            HabitKind::Sleep | HabitKind::Steps => DayState::Done,
        };
    }
    if date < created {
        return DayState::Before;
    }
    if date == today {
        return DayState::Pending;
    }
    match habit.kind {
        HabitKind::Nfc => DayState::Missed,
        HabitKind::Workout | HabitKind::Steps => {
            if ev.phone_data_days.contains(&key) {
                DayState::Missed
            } else {
                DayState::Unknown
            }
        }
        HabitKind::Sleep => {
            if ev.sleep_by_day.contains_key(&key) {
                DayState::Missed
            } else {
                DayState::Unknown
            }
        }
    }
}

fn monday_of(date: NaiveDate) -> NaiveDate {
    let offset = u64::from(date.weekday().num_days_from_monday());
    date.checked_sub_days(Days::new(offset)).unwrap_or(date)
}

/// Computes progress for `habit` over the last `display_days` ending at `today`.
pub fn evaluate_habit(
    habit: &HabitDefinition,
    today: NaiveDate,
    display_days: usize,
    eval_days: usize,
    ev: &HabitEvidence,
) -> HabitProgress {
    let created = local_day_bkk(&habit.created_at)
        .ok()
        .and_then(|s| NaiveDate::parse_from_str(&s, "%Y-%m-%d").ok())
        .unwrap_or(today);
    let total = eval_days.max(display_days).max(1);
    let mut states: HashMap<NaiveDate, DayState> = HashMap::with_capacity(total);
    let mut week_counts: HashMap<NaiveDate, u32> = HashMap::new();

    for offset in 0..total {
        let Some(date) = today.checked_sub_days(Days::new(offset as u64)) else {
            break;
        };
        let state = day_state(habit, date, today, created, ev);
        if state == DayState::Done {
            *week_counts.entry(monday_of(date)).or_default() += 1;
        }
        states.insert(date, state);
    }

    let today_state = states.get(&today).copied().unwrap_or(DayState::Pending);
    let current_week = monday_of(today);
    let week_done = week_counts.get(&current_week).copied().unwrap_or(0);
    let (streak, streak_unit) = if habit.per_week == 7 {
        let mut count = 0u32;
        let mut cursor = if today_state == DayState::Done {
            Some(today)
        } else {
            today.checked_sub_days(Days::new(1))
        };
        while let Some(d) = cursor {
            match states.get(&d).copied() {
                Some(DayState::Done) => count += 1,
                Some(DayState::Unknown) => {}
                _ => break,
            }
            cursor = d.checked_sub_days(Days::new(1));
        }
        (count, StreakUnit::Day)
    } else {
        let goal = u32::from(habit.per_week);
        let mut count = 0u32;
        let mut week = if week_done >= goal {
            Some(current_week)
        } else {
            current_week.checked_sub_days(Days::new(7))
        };
        let oldest_week = today
            .checked_sub_days(Days::new(total.saturating_sub(1) as u64))
            .map(monday_of);
        while let Some(w) = week {
            if oldest_week.is_some_and(|ow| w < ow) {
                break;
            }
            if week_counts.get(&w).copied().unwrap_or(0) >= goal {
                count += 1;
                week = w.checked_sub_days(Days::new(7));
            } else {
                break;
            }
        }
        (count, StreakUnit::Week)
    };

    let mut days = Vec::with_capacity(display_days);
    for offset in (0..display_days).rev() {
        if let Some(date) = today.checked_sub_days(Days::new(offset as u64)) {
            let state = states.get(&date).copied().unwrap_or(DayState::Before);
            days.push(HabitDay {
                date: date.to_string(),
                state,
            });
        }
    }

    HabitProgress {
        id: habit.id.clone(),
        name: habit.name.clone(),
        kind: habit.kind,
        params: habit.params.clone(),
        per_week: habit.per_week,
        today: today_state,
        week_done,
        streak,
        streak_unit,
        days,
    }
}
