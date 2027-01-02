use chrono::{Datelike, Duration, NaiveDate};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum RepeatRule {
    Daily,
    Weekly,
    Monthly,
}

impl RepeatRule {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Daily => "daily",
            Self::Weekly => "weekly",
            Self::Monthly => "monthly",
        }
    }

    pub fn parse_str(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "daily" => Some(Self::Daily),
            "weekly" => Some(Self::Weekly),
            "monthly" => Some(Self::Monthly),
            _ => None,
        }
    }
}

/// Parses a strict `YYYY-MM-DD` real calendar date.
pub fn parse_iso_date(raw: &str) -> Result<NaiveDate, String> {
    let trimmed = raw.trim();
    let bytes = trimmed.as_bytes();
    if bytes.len() != 10
        || bytes[4] != b'-'
        || bytes[7] != b'-'
        || !bytes
            .iter()
            .enumerate()
            .all(|(i, b)| i == 4 || i == 7 || b.is_ascii_digit())
    {
        return Err("date must use YYYY-MM-DD format".to_string());
    }
    NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
        .map_err(|_| "date must be a valid calendar date".to_string())
}

/// Parses and returns a strict 24-hour `HH:MM` time string.
pub fn parse_hhmm(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    let bytes = trimmed.as_bytes();
    if bytes.len() != 5
        || bytes[2] != b':'
        || !bytes[0].is_ascii_digit()
        || !bytes[1].is_ascii_digit()
        || !bytes[3].is_ascii_digit()
        || !bytes[4].is_ascii_digit()
    {
        return Err("time must use HH:MM 24-hour format".to_string());
    }
    let hour = (bytes[0] - b'0') * 10 + (bytes[1] - b'0');
    let minute = (bytes[3] - b'0') * 10 + (bytes[4] - b'0');
    if hour > 23 || minute > 59 {
        return Err("time must be a valid 24-hour HH:MM value".to_string());
    }
    Ok(trimmed.to_string())
}

/// Parses and returns a strict 24-hour `HH:MM` time string, also allowing `"24:00"`.
pub fn parse_hhmm_or_24(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    if trimmed == "24:00" {
        return Ok("24:00".to_string());
    }
    parse_hhmm(trimmed)
}

/// Parses a strict `#RRGGBB` color hex string and returns it uppercased.
pub fn parse_hex_color(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    let bytes = trimmed.as_bytes();
    if bytes.len() != 7 || bytes[0] != b'#' || !bytes[1..].iter().all(u8::is_ascii_hexdigit) {
        return Err("color must be #RRGGBB".to_string());
    }
    Ok(trimmed.to_ascii_uppercase())
}

pub fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

pub fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 30,
    }
}

/// Advances `date` by one step of `rule`, clamping monthly repeats to `anchor_day`.
pub fn advance_date(date: NaiveDate, rule: RepeatRule, anchor_day: Option<u32>) -> NaiveDate {
    match rule {
        RepeatRule::Daily => date.checked_add_signed(Duration::days(1)).unwrap_or(date),
        RepeatRule::Weekly => date.checked_add_signed(Duration::days(7)).unwrap_or(date),
        RepeatRule::Monthly => {
            let target_day = anchor_day.unwrap_or_else(|| date.day()).clamp(1, 31);
            let (next_year, next_month) = if date.month() == 12 {
                (date.year() + 1, 1)
            } else {
                (date.year(), date.month() + 1)
            };
            let day = target_day.min(days_in_month(next_year, next_month));
            NaiveDate::from_ymd_opt(next_year, next_month, day).unwrap_or(date)
        }
    }
}

/// Computes the next `(planned_date, due_date)` for a completed repeating task.
///
/// Advances `planned_date` by at least one interval, continuing until it is `>= today_bkk`,
/// and shifts `due_date` (if present) by the exact same number of days.
pub fn next_occurrence(
    planned_date: NaiveDate,
    due_date: Option<NaiveDate>,
    rule: RepeatRule,
    anchor_day: Option<u32>,
    today_bkk: NaiveDate,
) -> (NaiveDate, Option<NaiveDate>) {
    let effective_anchor = (rule == RepeatRule::Monthly).then(|| {
        anchor_day
            .unwrap_or_else(|| planned_date.day())
            .clamp(1, 31)
    });
    let mut next = advance_date(planned_date, rule, effective_anchor);
    if next < today_bkk {
        match rule {
            RepeatRule::Daily => {
                next = today_bkk;
            }
            RepeatRule::Weekly => {
                let behind_days = (today_bkk - next).num_days();
                let weeks = (behind_days + 6) / 7;
                next = next
                    .checked_add_signed(Duration::days(weeks * 7))
                    .unwrap_or(today_bkk);
            }
            RepeatRule::Monthly => {
                let anchor = effective_anchor.unwrap_or_else(|| planned_date.day());
                let total_next = i64::from(next.year()) * 12 + i64::from(next.month() - 1);
                let total_today =
                    i64::from(today_bkk.year()) * 12 + i64::from(today_bkk.month() - 1);
                let jump = (total_today - total_next).max(0);
                let target = total_next + jump;
                if let Ok(year) = i32::try_from(target.div_euclid(12))
                    && let Ok(month) = u32::try_from(target.rem_euclid(12) + 1)
                {
                    let day = anchor.min(days_in_month(year, month));
                    if let Some(candidate) = NaiveDate::from_ymd_opt(year, month, day) {
                        next = candidate;
                    }
                }
                if next < today_bkk {
                    next = advance_date(next, RepeatRule::Monthly, Some(anchor));
                }
            }
        }
    }
    let delta_days = (next - planned_date).num_days();
    let next_due = due_date.and_then(|d| d.checked_add_signed(Duration::days(delta_days)));
    (next, next_due)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn d(s: &str) -> Result<NaiveDate, String> {
        parse_iso_date(s)
    }

    #[test]
    fn parse_date_and_time_validation() {
        assert!(parse_iso_date("2027-01-31").is_ok());
        assert!(parse_iso_date("2028-02-29").is_ok());
        assert!(parse_iso_date("2027-02-29").is_err());
        assert!(parse_iso_date("2027-13-01").is_err());
        assert!(parse_iso_date("2027-1-1").is_err());
        assert!(parse_iso_date("2027-01-01T00:00:00Z").is_err());

        assert_eq!(parse_hhmm("00:00"), Ok("00:00".to_string()));
        assert_eq!(parse_hhmm("23:59"), Ok("23:59".to_string()));
        assert!(parse_hhmm("24:00").is_err());
        assert!(parse_hhmm("12:60").is_err());
        assert!(parse_hhmm("9:30").is_err());
        assert!(parse_hhmm("09:30:00").is_err());
    }

    #[test]
    fn monthly_anchor_day_handles_month_ends_and_leap_feb() -> Result<(), String> {
        // Non-leap year: Jan 31 -> Feb 28 -> Mar 31 -> Apr 30 -> May 31
        let jan31 = d("2027-01-31")?;
        let feb28 = advance_date(jan31, RepeatRule::Monthly, Some(31));
        assert_eq!(feb28, d("2027-02-28")?);
        let mar31 = advance_date(feb28, RepeatRule::Monthly, Some(31));
        assert_eq!(mar31, d("2027-03-31")?);
        let apr30 = advance_date(mar31, RepeatRule::Monthly, Some(31));
        assert_eq!(apr30, d("2027-04-30")?);
        let may31 = advance_date(apr30, RepeatRule::Monthly, Some(31));
        assert_eq!(may31, d("2027-05-31")?);

        // Leap year: Jan 31 -> Feb 29 -> Mar 31
        let l_jan31 = d("2028-01-31")?;
        let l_feb29 = advance_date(l_jan31, RepeatRule::Monthly, Some(31));
        assert_eq!(l_feb29, d("2028-02-29")?);
        let l_mar31 = advance_date(l_feb29, RepeatRule::Monthly, Some(31));
        assert_eq!(l_mar31, d("2028-03-31")?);

        // Year rollover: Dec 31 -> Jan 31
        let dec31 = d("2027-12-31")?;
        assert_eq!(
            advance_date(dec31, RepeatRule::Monthly, Some(31)),
            d("2028-01-31")?
        );
        Ok(())
    }

    #[test]
    fn next_occurrence_catches_up_long_overdue_and_shifts_due_date() -> Result<(), String> {
        // Daily overdue by 100 days -> lands on today.
        let (pd, due) = next_occurrence(
            d("2026-09-01")?,
            Some(d("2026-09-03")?),
            RepeatRule::Daily,
            None,
            d("2026-12-10")?,
        );
        assert_eq!(pd, d("2026-12-10")?);
        assert_eq!(due, Some(d("2026-12-12")?));

        // Weekly overdue -> lands on first matching weekday >= today.
        let (pd, due) = next_occurrence(
            d("2026-11-01")?,
            Some(d("2026-11-05")?),
            RepeatRule::Weekly,
            None,
            d("2026-12-10")?,
        );
        // 2026-11-01 + 6 weeks (42 days) = 2026-12-13
        assert_eq!(pd, d("2026-12-13")?);
        assert_eq!(due, Some(d("2026-12-17")?));

        // Weekly completed early -> still advances at least once.
        let (pd, _) = next_occurrence(
            d("2027-01-10")?,
            None,
            RepeatRule::Weekly,
            None,
            d("2027-01-05")?,
        );
        assert_eq!(pd, d("2027-01-17")?);

        // Monthly overdue across leap February with anchor 31.
        let (pd, due) = next_occurrence(
            d("2027-01-31")?,
            Some(d("2027-02-02")?),
            RepeatRule::Monthly,
            Some(31),
            d("2028-02-20")?,
        );
        assert_eq!(pd, d("2028-02-29")?);
        assert_eq!(due, Some(d("2028-03-02")?));

        // Monthly where today is past the anchor day in the same month -> next month.
        let (pd, _) = next_occurrence(
            d("2027-01-15")?,
            None,
            RepeatRule::Monthly,
            Some(15),
            d("2027-03-20")?,
        );
        assert_eq!(pd, d("2027-04-15")?);
        Ok(())
    }
}
