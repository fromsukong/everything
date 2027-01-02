//! Pure career history and salary progression rules (integer satang, no I/O).

use chrono::NaiveDate;
use serde::{Deserialize, Serialize};
use std::fmt;

/// Average days per Gregorian month scaled by 1000 (`365.2425 / 12 * 1000`).
const GREGORIAN_YEAR_DAYS_X1000: i128 = 365_242;
const GREGORIAN_HALF_YEAR_X1000: i128 = GREGORIAN_YEAR_DAYS_X1000 / 2;

/// A single compensation record attached to a role.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CareerPay {
    pub id: String,
    pub effective_date: String,
    pub monthly_satang: i64,
    pub bonus_satang: Option<i64>,
    pub note: Option<String>,
}

impl fmt::Debug for CareerPay {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("CareerPay")
            .field("id", &self.id)
            .field("effective_date", &self.effective_date)
            .field("monthly_satang", &"<redacted>")
            .field("bonus_satang", &self.bonus_satang.map(|_| "<redacted>"))
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

/// Raw role + pay entries fed into pure domain calculation.
#[derive(Clone, PartialEq, Eq)]
pub struct CareerRoleInput {
    pub id: String,
    pub company: String,
    pub title: String,
    pub start_date: String,
    pub end_date: Option<String>,
    pub notes: Option<String>,
    pub pay: Vec<CareerPay>,
}

impl fmt::Debug for CareerRoleInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("CareerRoleInput")
            .field("id", &self.id)
            .field("company", &"<redacted>")
            .field("title", &"<redacted>")
            .field("start_date", &self.start_date)
            .field("end_date", &self.end_date)
            .field("pay_count", &self.pay.len())
            .finish()
    }
}

/// A role returned by `GET /v1/career`, including computed `months` and sorted pay entries.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CareerRole {
    pub id: String,
    pub company: String,
    pub title: String,
    pub start_date: String,
    pub end_date: Option<String>,
    pub notes: Option<String>,
    pub months: i64,
    pub pay: Vec<CareerPay>,
}

impl fmt::Debug for CareerRole {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("CareerRole")
            .field("id", &self.id)
            .field("company", &"<redacted>")
            .field("title", &"<redacted>")
            .field("start_date", &self.start_date)
            .field("end_date", &self.end_date)
            .field("months", &self.months)
            .field("pay_count", &self.pay.len())
            .finish()
    }
}

/// Summary statistics for `GET /v1/career`.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CareerSummary {
    pub current_monthly_satang: Option<i64>,
    pub first_monthly_satang: Option<i64>,
    pub change_percent: Option<i64>,
    pub total_months: i64,
}

impl fmt::Debug for CareerSummary {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("CareerSummary")
            .field(
                "current_monthly_satang",
                &self.current_monthly_satang.map(|_| "<redacted>"),
            )
            .field(
                "first_monthly_satang",
                &self.first_monthly_satang.map(|_| "<redacted>"),
            )
            .field("change_percent", &self.change_percent)
            .field("total_months", &self.total_months)
            .finish()
    }
}

/// Top-level response payload for `GET /v1/career`.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CareerView {
    pub roles: Vec<CareerRole>,
    pub summary: CareerSummary,
}

/// Converts an inclusive day count to the nearest whole month using Gregorian mean month length.
pub fn days_to_months(inclusive_days: i64) -> i64 {
    if inclusive_days <= 0 {
        return 0;
    }
    let num = i128::from(inclusive_days) * 12_000 + GREGORIAN_HALF_YEAR_X1000;
    (num / GREGORIAN_YEAR_DAYS_X1000) as i64
}

/// Inclusive months for a single `[start, min(end_or_open, today)]` role period.
/// Returns `0` if `start` is after the effective end date, starts in the future, or dates cannot be parsed.
pub fn period_months(start_date: &str, end_date: Option<&str>, today: NaiveDate) -> i64 {
    let Some((start, end)) = parse_period(start_date, end_date, today) else {
        return 0;
    };
    let days = (end - start).num_days().saturating_add(1);
    days_to_months(days)
}

/// Months covered by the union of role periods, counting overlaps once and capping at `today`.
/// Open roles (`end_date == None`) run through `today`; future starts count `0`.
pub fn union_months(periods: &[(String, Option<String>)], today: NaiveDate) -> i64 {
    let mut intervals: Vec<(NaiveDate, NaiveDate)> = periods
        .iter()
        .filter_map(|(s, e)| parse_period(s, e.as_deref(), today))
        .collect();
    if intervals.is_empty() {
        return 0;
    }
    intervals.sort_unstable_by_key(|&(start, end)| (start, end));
    let mut total_days: i64 = 0;
    let (mut cur_start, mut cur_end) = intervals[0];
    for &(start, end) in &intervals[1..] {
        // Adjacent (`end + 1 day`) and overlapping intervals merge into one span.
        let is_contiguous = cur_end.succ_opt().is_some_and(|next_day| start <= next_day);
        if is_contiguous {
            if end > cur_end {
                cur_end = end;
            }
        } else {
            total_days = total_days.saturating_add((cur_end - cur_start).num_days() + 1);
            cur_start = start;
            cur_end = end;
        }
    }
    total_days = total_days.saturating_add((cur_end - cur_start).num_days() + 1);
    days_to_months(total_days)
}

fn parse_period(
    start_date: &str,
    end_date: Option<&str>,
    today: NaiveDate,
) -> Option<(NaiveDate, NaiveDate)> {
    let start = NaiveDate::parse_from_str(start_date, "%Y-%m-%d").ok()?;
    let end = match end_date {
        Some(raw) => NaiveDate::parse_from_str(raw, "%Y-%m-%d").ok()?.min(today),
        None => today,
    };
    if end < start {
        return None;
    }
    Some((start, end))
}

/// A role is current when it has no end date, or its last day is today or later.
fn role_is_current(end_date: Option<&str>, today: NaiveDate) -> bool {
    match end_date {
        None => true,
        Some(raw) => NaiveDate::parse_from_str(raw, "%Y-%m-%d")
            .map(|end| end >= today)
            .unwrap_or(false),
    }
}

/// Integer percent change from `first` to `current`, rounded half away from zero.
/// Returns `None` if either value is missing or `first <= 0`.
pub fn change_percent(current: Option<i64>, first: Option<i64>) -> Option<i64> {
    let cur = i128::from(current?);
    let base = i128::from(first?);
    if base <= 0 {
        return None;
    }
    let num = (cur - base).checked_mul(100)?;
    let half = base / 2;
    let pct = if num >= 0 {
        (num + half) / base
    } else {
        -((-num + half) / base)
    };
    i64::try_from(pct).ok()
}

/// Latest non-future monthly pay belonging to any current role (`end_date` absent or today/later).
pub fn current_monthly_satang(roles: &[CareerRole], today: NaiveDate) -> Option<i64> {
    let today_str = today.format("%Y-%m-%d").to_string();
    roles
        .iter()
        .filter(|r| role_is_current(r.end_date.as_deref(), today))
        .flat_map(|r| {
            r.pay
                .iter()
                .filter(|p| p.effective_date <= today_str)
                .map(move |p| {
                    (
                        (
                            p.effective_date.as_str(),
                            r.start_date.as_str(),
                            r.id.as_str(),
                            p.id.as_str(),
                        ),
                        p.monthly_satang,
                    )
                })
        })
        .max_by_key(|(k, _)| *k)
        .map(|(_, satang)| satang)
}

/// Earliest non-future monthly pay across all roles.
pub fn first_monthly_satang(roles: &[CareerRole], today: NaiveDate) -> Option<i64> {
    let today_str = today.format("%Y-%m-%d").to_string();
    roles
        .iter()
        .flat_map(|r| {
            r.pay
                .iter()
                .filter(|p| p.effective_date <= today_str)
                .map(move |p| {
                    (
                        (
                            p.effective_date.as_str(),
                            r.start_date.as_str(),
                            r.id.as_str(),
                            p.id.as_str(),
                        ),
                        p.monthly_satang,
                    )
                })
        })
        .min_by_key(|(k, _)| *k)
        .map(|(_, satang)| satang)
}

/// Builds a sorted `CareerRole` with computed `months` and oldest-first `pay`.
pub fn build_career_role(mut input: CareerRoleInput, today: NaiveDate) -> CareerRole {
    input.pay.sort_by(|a, b| {
        a.effective_date
            .cmp(&b.effective_date)
            .then(a.id.cmp(&b.id))
    });
    let months = period_months(&input.start_date, input.end_date.as_deref(), today);
    CareerRole {
        id: input.id,
        company: input.company,
        title: input.title,
        start_date: input.start_date,
        end_date: input.end_date,
        notes: input.notes,
        months,
        pay: input.pay,
    }
}

/// Builds the full `CareerView`: roles newest first, pay oldest first, and summary metrics.
pub fn build_career_view(inputs: Vec<CareerRoleInput>, today: NaiveDate) -> CareerView {
    let periods: Vec<(String, Option<String>)> = inputs
        .iter()
        .map(|r| (r.start_date.clone(), r.end_date.clone()))
        .collect();
    let mut roles: Vec<CareerRole> = inputs
        .into_iter()
        .map(|r| build_career_role(r, today))
        .collect();
    roles.sort_by(|a, b| b.start_date.cmp(&a.start_date).then(a.id.cmp(&b.id)));

    let current = current_monthly_satang(&roles, today);
    let first = first_monthly_satang(&roles, today);
    let summary = CareerSummary {
        current_monthly_satang: current,
        first_monthly_satang: first,
        change_percent: change_percent(current, first),
        total_months: union_months(&periods, today),
    };
    CareerView { roles, summary }
}
