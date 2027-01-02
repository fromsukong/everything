use crate::error::AppError;
use crate::features::habits::events_repo;
use crate::features::habits::evidence::{SLEEP_KINDS, build_evidence};
use crate::features::habits::repo;
use crate::features::habits::validate::{ValidatedHabitInput, validate_id};
use crate::features::health::repo as health_repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{Datelike, Days, NaiveDate, NaiveTime, TimeZone, Utc};
use everything_domain::{
    HabitDefinition, HabitKind, HabitProgress, TokenScope, bkk_offset, evaluate_habit,
    local_day_bkk, sleep_window_ms,
};

pub const DEFAULT_DAYS: usize = 35;
pub const MAX_DAYS: usize = 366;
const MIN_EVAL_DAYS: usize = 84;
const MAX_METRIC_EVENTS: i64 = 60_000;
const MAX_SLEEP_EVENTS: i64 = 60_000;
const DAY_MS: i64 = 86_400_000;

fn today_bkk() -> Result<NaiveDate, AppError> {
    let day = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    NaiveDate::parse_from_str(&day, "%Y-%m-%d")
        .map_err(|err| AppError::Internal(format!("invalid today date: {err}")))
}

fn bkk_midnight_ms(date: NaiveDate) -> Result<i64, AppError> {
    bkk_offset()
        .map_err(AppError::Internal)?
        .from_local_datetime(&date.and_time(NaiveTime::MIN))
        .single()
        .map(|dt| dt.timestamp_millis())
        .ok_or_else(|| AppError::Internal("date out of range".to_string()))
}

fn eval_dates(today: NaiveDate, display_days: usize) -> Result<(NaiveDate, usize), AppError> {
    let base = display_days.max(MIN_EVAL_DAYS);
    let oldest = today
        .checked_sub_days(Days::new(base.saturating_sub(1) as u64))
        .unwrap_or(today);
    let offset = u64::from(oldest.weekday().num_days_from_monday());
    let start = oldest.checked_sub_days(Days::new(offset)).unwrap_or(oldest);
    let total = usize::try_from((today - start).num_days() + 1).unwrap_or(base);
    Ok((start, total))
}

fn needed_kinds(habits: &[HabitDefinition]) -> (Vec<&'static str>, bool, bool) {
    let mut need_nfc = false;
    let mut need_workout = false;
    let mut need_steps = false;
    let mut need_sleep = false;
    for h in habits {
        match h.kind {
            HabitKind::Nfc => need_nfc = true,
            HabitKind::Workout => need_workout = true,
            HabitKind::Steps => need_steps = true,
            HabitKind::Sleep => need_sleep = true,
        }
    }
    let mut metric_kinds = Vec::new();
    if need_nfc {
        metric_kinds.push("nfc");
    }
    if need_workout {
        metric_kinds.push("exercise");
    }
    if need_steps {
        metric_kinds.push("steps");
    }
    let need_phone_days = need_workout || need_steps;
    (metric_kinds, need_sleep, need_phone_days)
}

async fn evaluate_all(
    state: &AppState,
    habits: Vec<HabitDefinition>,
    display_days: usize,
) -> Result<Vec<HabitProgress>, AppError> {
    if habits.is_empty() {
        return Ok(Vec::new());
    }
    let today = today_bkk()?;
    let (eval_start, eval_len) = eval_dates(today, display_days)?;
    let (metric_kinds, need_sleep, need_phone_days) = needed_kinds(&habits);

    let from_ms = bkk_midnight_ms(eval_start)?.saturating_sub(DAY_MS);
    let to_ms = bkk_midnight_ms(today)?.saturating_add(2 * DAY_MS);
    let phone_from_ms = bkk_midnight_ms(eval_start)?;
    let phone_to_ms = bkk_midnight_ms(today)?.saturating_add(DAY_MS);

    let sleep_dates: Vec<NaiveDate> = if need_sleep {
        (0..eval_len)
            .filter_map(|i| today.checked_sub_days(Days::new(i as u64)))
            .collect()
    } else {
        Vec::new()
    };
    let sleep_bounds = if need_sleep {
        let oldest = sleep_dates.last().copied().unwrap_or(today);
        let win_start = sleep_window_ms(oldest).map(|(s, _)| s).unwrap_or(from_ms);
        let win_end = sleep_window_ms(today).map(|(_, e)| e).unwrap_or(to_ms);
        Some((win_start, win_end))
    } else {
        None
    };

    let (metric_rows, sleep_rows, recorded_sleep, phone_days) = state
        .read(move |conn| {
            let metric_rows = events_repo::list_events_by_kinds(
                conn,
                &metric_kinds,
                from_ms,
                to_ms,
                MAX_METRIC_EVENTS,
            )?;
            let (sleep_rows, recorded_sleep) = match sleep_bounds {
                Some((ws, we)) => {
                    let srows = events_repo::list_events_by_kinds(
                        conn,
                        SLEEP_KINDS,
                        ws,
                        we,
                        MAX_SLEEP_EVENTS,
                    )?;
                    let limit = i64::try_from(eval_len.saturating_add(7)).unwrap_or(120);
                    let recorded = health_repo::list_sleep(conn, limit)?;
                    (srows, recorded)
                }
                None => (Vec::new(), Vec::new()),
            };
            let phone_days = if need_phone_days {
                events_repo::list_phone_data_days(conn, phone_from_ms, phone_to_ms)?
            } else {
                Vec::new()
            };
            Ok((metric_rows, sleep_rows, recorded_sleep, phone_days))
        })
        .await?;

    let ev = build_evidence(
        metric_rows,
        &sleep_rows,
        recorded_sleep,
        &sleep_dates,
        phone_days,
        need_sleep,
    );
    Ok(habits
        .iter()
        .map(|h| evaluate_habit(h, today, display_days, eval_len, &ev))
        .collect())
}

pub async fn list_habits(
    state: &AppState,
    token: &VerifiedToken,
    days: usize,
) -> Result<Vec<HabitProgress>, AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")?;
    let clamped = days.clamp(1, MAX_DAYS);
    let raw_rows = state.read(repo::list_active_habits).await?;
    let habits = raw_rows
        .into_iter()
        .map(repo::decode_habit)
        .collect::<Result<Vec<_>, _>>()?;
    evaluate_all(state, habits, clamped).await
}

pub async fn put_habit(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedHabitInput,
) -> Result<(HabitProgress, bool), AppError> {
    token.require_scope(TokenScope::WriteHealth, "write:health")?;
    let now_iso = Utc::now().to_rfc3339();
    let (raw, created) = state
        .write(move |conn| repo::upsert_habit(conn, &input, &now_iso))
        .await?;
    let habit = repo::decode_habit(raw)?;
    let mut results = evaluate_all(state, vec![habit], DEFAULT_DAYS).await?;
    let progress = results
        .pop()
        .ok_or_else(|| AppError::Internal("failed to evaluate saved habit".to_string()))?;
    Ok((progress, created))
}

pub async fn delete_habit(
    state: &AppState,
    token: &VerifiedToken,
    raw_id: &str,
) -> Result<(), AppError> {
    token.require_scope(TokenScope::WriteHealth, "write:health")?;
    let id = validate_id(raw_id)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::soft_delete_habit(conn, &id, &now_iso))
        .await
}
