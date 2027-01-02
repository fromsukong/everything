//! Pure personal-year and quarter calculations anchored to the owner's birthday.

use chrono::{Datelike, NaiveDate};
use serde::{Deserialize, Serialize};
use std::fmt;

/// Inclusive `[start, end]` date range (`YYYY-MM-DD`).
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct DateSpan {
    pub start: String,
    pub end: String,
}

impl fmt::Debug for DateSpan {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DateSpan")
            .field("start", &"<redacted>")
            .field("end", &"<redacted>")
            .finish()
    }
}

/// Active quarter inside the current personal year (`number` is 1..=4).
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct QuarterPeriod {
    pub number: u8,
    pub start: String,
    pub end: String,
}

impl fmt::Debug for QuarterPeriod {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("QuarterPeriod")
            .field("number", &self.number)
            .field("start", &"<redacted>")
            .field("end", &"<redacted>")
            .finish()
    }
}

/// A quarter entry in `upcoming`, carrying its completed-year `age` and `number` (1..=4).
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UpcomingQuarter {
    pub age: i32,
    pub number: u8,
    pub start: String,
    pub end: String,
}

impl fmt::Debug for UpcomingQuarter {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("UpcomingQuarter")
            .field("age", &self.age)
            .field("number", &self.number)
            .field("start", &"<redacted>")
            .field("end", &"<redacted>")
            .finish()
    }
}

/// Personal year and quarter breakdown as of a given `today` date.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LifePeriods {
    pub age: i32,
    pub year: DateSpan,
    pub current: QuarterPeriod,
    pub upcoming: Vec<UpcomingQuarter>,
}

impl fmt::Debug for LifePeriods {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("LifePeriods")
            .field("age", &self.age)
            .field("year", &self.year)
            .field("current", &self.current)
            .field("upcoming_count", &self.upcoming.len())
            .finish()
    }
}

/// Top-level response payload for `GET /v1/profile` and `PUT /v1/profile`.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ProfileView {
    pub birth_date: Option<String>,
    pub periods: Option<LifePeriods>,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub phone: Option<String>,
    #[serde(default)]
    pub email: Option<String>,
    #[serde(default)]
    pub location: Option<String>,
    #[serde(default)]
    pub purpose: Option<String>,
    #[serde(default)]
    pub has_photo: bool,
    #[serde(default)]
    pub photo_updated_at: Option<String>,
}

impl fmt::Debug for ProfileView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ProfileView")
            .field(
                "birth_date",
                &self.birth_date.as_ref().map(|_| "<redacted>"),
            )
            .field("periods", &self.periods)
            .field("name", &self.name.as_ref().map(|_| "<redacted>"))
            .field("phone", &self.phone.as_ref().map(|_| "<redacted>"))
            .field("email", &self.email.as_ref().map(|_| "<redacted>"))
            .field("location", &self.location.as_ref().map(|_| "<redacted>"))
            .field("purpose", &self.purpose.as_ref().map(|_| "<redacted>"))
            .field("has_photo", &self.has_photo)
            .field("photo_updated_at", &self.photo_updated_at)
            .finish()
    }
}

/// Computes the start date of quarter `quarter_idx` (`0..=4`) for the personal year
/// anchored at `base_year` directly from the birth month and day.
///
/// If the birth day does not exist in the target month, rolls forward to the 1st of the
/// following month. Each boundary is computed independently from `(birth_month, birth_day)`,
/// never from a previously shifted boundary.
fn quarter_start(
    birth_month: u32,
    birth_day: u32,
    base_year: i32,
    quarter_idx: u32,
) -> Option<NaiveDate> {
    let total_month_zero = birth_month.checked_sub(1)?.checked_add(quarter_idx * 3)?;
    let year_offset = i32::try_from(total_month_zero / 12).ok()?;
    let year = base_year.checked_add(year_offset)?;
    let month = (total_month_zero % 12) + 1;
    if let Some(exact) = NaiveDate::from_ymd_opt(year, month, birth_day) {
        return Some(exact);
    }
    let (next_year, next_month) = if month == 12 {
        (year.checked_add(1)?, 1)
    } else {
        (year, month + 1)
    };
    NaiveDate::from_ymd_opt(next_year, next_month, 1)
}

fn fmt_date(d: NaiveDate) -> String {
    d.format("%Y-%m-%d").to_string()
}

/// Computes the personal year, current quarter, and 5 upcoming quarters (current + next 4)
/// for `birth_date` as of `today`.
///
/// Returns `None` if `today < birth_date`.
pub fn compute_life_periods(birth_date: NaiveDate, today: NaiveDate) -> Option<LifePeriods> {
    if today < birth_date {
        return None;
    }
    let birth_month = birth_date.month();
    let birth_day = birth_date.day();

    let raw_age = today.year().checked_sub(birth_date.year())?;
    let this_year_start = quarter_start(birth_month, birth_day, today.year(), 0)?;
    let age = if today < this_year_start {
        raw_age.checked_sub(1)?
    } else {
        raw_age
    };

    let base_year = birth_date.year().checked_add(age)?;
    let q_starts = [
        quarter_start(birth_month, birth_day, base_year, 0)?,
        quarter_start(birth_month, birth_day, base_year, 1)?,
        quarter_start(birth_month, birth_day, base_year, 2)?,
        quarter_start(birth_month, birth_day, base_year, 3)?,
        quarter_start(birth_month, birth_day, base_year, 4)?,
    ];

    let current_idx = if today >= q_starts[3] {
        3u32
    } else if today >= q_starts[2] {
        2u32
    } else if today >= q_starts[1] {
        1u32
    } else {
        0u32
    };

    let cur_i = current_idx as usize;
    let cur_start = q_starts[cur_i];
    let cur_end = q_starts[cur_i + 1].pred_opt()?;
    let year_start = q_starts[0];
    let year_end = q_starts[4].pred_opt()?;

    let mut upcoming = Vec::with_capacity(5);
    for offset in 0..5u32 {
        let total_q = current_idx + offset;
        let q_age = age.checked_add(i32::try_from(total_q / 4).ok()?)?;
        let q_idx = total_q % 4;
        let q_base_year = birth_date.year().checked_add(q_age)?;
        let start = quarter_start(birth_month, birth_day, q_base_year, q_idx)?;
        let end = quarter_start(birth_month, birth_day, q_base_year, q_idx + 1)?.pred_opt()?;
        upcoming.push(UpcomingQuarter {
            age: q_age,
            number: (q_idx + 1) as u8,
            start: fmt_date(start),
            end: fmt_date(end),
        });
    }

    Some(LifePeriods {
        age,
        year: DateSpan {
            start: fmt_date(year_start),
            end: fmt_date(year_end),
        },
        current: QuarterPeriod {
            number: (current_idx + 1) as u8,
            start: fmt_date(cur_start),
            end: fmt_date(cur_end),
        },
        upcoming,
    })
}
