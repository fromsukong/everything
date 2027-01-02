use crate::kplus_details::{account_tail, parse_satang};
use chrono::{DateTime, FixedOffset, NaiveDate, NaiveTime, SecondsFormat};
use std::fmt;

pub const KPLUS_PACKAGE: &str = "com.kasikorn.retail.mbanking.wap";
pub const MAKE_PACKAGE: &str = "com.kasikornbank.makebykbank";
pub const MAKE_ACCOUNT_TAIL: &str = "make";

const BKK_OFFSET_SECS: i32 = 7 * 3600;

#[derive(Clone, PartialEq, Eq)]
pub struct AlertTransaction {
    pub occurred_at: String,
    pub amount_satang: i64,
    pub account_tail: String,
    pub name: String,
    pub note: Option<String>,
    pub source_package: String,
}

impl fmt::Debug for AlertTransaction {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("AlertTransaction")
            .field("occurred_at", &self.occurred_at)
            .field("amount_satang", &"<redacted>")
            .field("account_tail", &self.account_tail)
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("source_package", &self.source_package)
            .finish()
    }
}

pub fn normalize_payee(raw: &str) -> String {
    raw.split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

/// Names the ledger gives rows that have no payee of their own: K PLUS alerts are named
/// "Deposit" or "Withdrawal" and unnamed card purchases "Card". A payee rule on one of
/// these would apply to every such row.
pub fn is_generic_payee(raw: &str) -> bool {
    matches!(
        normalize_payee(raw).as_str(),
        "deposit" | "withdrawal" | "card"
    )
}

pub fn parse_money_notification(
    package: &str,
    posted_at: &str,
    title: &str,
    text: &str,
) -> Option<AlertTransaction> {
    match package.trim() {
        KPLUS_PACKAGE => parse_kplus_alert(title, text),
        MAKE_PACKAGE => parse_make_alert(posted_at, title, text),
        _ => None,
    }
}

fn parse_kplus_alert(title: &str, text: &str) -> Option<AlertTransaction> {
    let trimmed_title = title.trim();
    let is_in = match trimmed_title {
        "Deposit" => true,
        "Withdrawal" => false,
        _ => return None,
    };

    let after_acct = text.split_once("Account No.")?.1;
    let (acct_raw, after_amount_marker) = after_acct.split_once("Amount")?;
    let tail = account_tail(acct_raw);
    if tail.is_empty() {
        return None;
    }

    let (amt_raw, after_date_marker) = after_amount_marker.split_once("Date")?;
    let amt_token = amt_raw.split_whitespace().next()?;
    let mag = parse_satang(amt_token)?;
    if mag <= 0 {
        return None;
    }
    let amount_satang = if is_in { mag } else { mag.checked_neg()? };

    let occurred_at = parse_kplus_alert_datetime(after_date_marker)?;
    Some(AlertTransaction {
        occurred_at,
        amount_satang,
        account_tail: tail,
        name: trimmed_title.to_string(),
        note: None,
        source_package: KPLUS_PACKAGE.to_string(),
    })
}

fn parse_kplus_alert_datetime(raw: &str) -> Option<String> {
    // Expected tokens like: 2 Jan 27 10:48 AM
    let mut tokens = raw.split_whitespace();
    let day: u32 = tokens.next()?.parse().ok()?;
    let month_str = tokens.next()?;
    let month = parse_short_month(month_str)?;
    let yy: i32 = tokens.next()?.parse().ok()?;
    if !(0..=99).contains(&yy) {
        return None;
    }
    let year = 2000 + yy;
    let date = NaiveDate::from_ymd_opt(year, month, day)?;

    let time_token = tokens.next()?;
    let ampm = tokens.next()?;
    let time = parse_12h_time(time_token, ampm)?;
    Some(format!("{}T{}+07:00", date, time.format("%H:%M:%S")))
}

fn parse_short_month(raw: &str) -> Option<u32> {
    match raw.to_ascii_lowercase().as_str() {
        "jan" => Some(1),
        "feb" => Some(2),
        "mar" => Some(3),
        "apr" => Some(4),
        "may" => Some(5),
        "jun" => Some(6),
        "jul" => Some(7),
        "aug" => Some(8),
        "sep" => Some(9),
        "oct" => Some(10),
        "nov" => Some(11),
        "dec" => Some(12),
        _ => None,
    }
}

fn parse_12h_time(hhmm: &str, ampm: &str) -> Option<NaiveTime> {
    let (h_str, m_str) = hhmm.split_once(':')?;
    let hour12: u32 = h_str.parse().ok()?;
    let minute: u32 = m_str.parse().ok()?;
    if !(1..=12).contains(&hour12) || minute >= 60 {
        return None;
    }
    let hour24 = match ampm.to_ascii_uppercase().as_str() {
        "AM" => {
            if hour12 == 12 {
                0
            } else {
                hour12
            }
        }
        "PM" => {
            if hour12 == 12 {
                12
            } else {
                hour12 + 12
            }
        }
        _ => return None,
    };
    NaiveTime::from_hms_opt(hour24, minute, 0)
}

fn parse_make_alert(posted_at: &str, title: &str, text: &str) -> Option<AlertTransaction> {
    if !title.contains("คุณโอน") {
        return None;
    }
    let (_, after_baht) = title.split_once('฿')?;
    let amt_token = after_baht
        .trim_start()
        .split(|c: char| !c.is_ascii_digit() && c != ',' && c != '.')
        .next()?;
    let mag = parse_satang(amt_token)?;
    if mag <= 0 {
        return None;
    }
    let amount_satang = mag.checked_neg()?;

    let (counterparty, note) = parse_make_body(text)?;
    let occurred_at = to_bkk_rfc3339(posted_at)?;

    Some(AlertTransaction {
        occurred_at,
        amount_satang,
        account_tail: MAKE_ACCOUNT_TAIL.to_string(),
        name: counterparty,
        note,
        source_package: MAKE_PACKAGE.to_string(),
    })
}

fn parse_make_body(text: &str) -> Option<(String, Option<String>)> {
    let trimmed = text.trim();
    let rest = trimmed.strip_prefix("ให้")?.trim();
    if rest.is_empty() {
        return None;
    }

    let (name_part, note_part) = match rest.split_once(';') {
        Some((before, after)) => (before.trim(), Some(after.trim())),
        None => split_trailing_quote(rest),
    };

    let name = name_part.split_whitespace().collect::<Vec<_>>().join(" ");
    if name.is_empty() {
        return None;
    }
    let note = note_part.and_then(clean_quoted_note);
    Some((name, note))
}

fn split_trailing_quote(s: &str) -> (&str, Option<&str>) {
    if let Some(pos) = s.find(['"', '“']) {
        (s[..pos].trim(), Some(s[pos..].trim()))
    } else {
        (s, None)
    }
}

fn clean_quoted_note(raw: &str) -> Option<String> {
    let s = raw
        .trim()
        .trim_matches(|c| matches!(c, '"' | '“' | '”'))
        .trim();
    if s.is_empty() {
        None
    } else {
        Some(s.to_string())
    }
}

fn to_bkk_rfc3339(raw: &str) -> Option<String> {
    let offset = FixedOffset::east_opt(BKK_OFFSET_SECS)?;
    let dt = DateTime::parse_from_rfc3339(raw.trim()).ok()?;
    Some(
        dt.with_timezone(&offset)
            .to_rfc3339_opts(SecondsFormat::Secs, false),
    )
}
