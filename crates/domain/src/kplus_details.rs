use chrono::{NaiveDate, NaiveTime};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum TransactionKind {
    OwnIn,
    OwnOut,
    Reversal,
    Card,
    Payment,
    DirectDebit,
    TransferOut,
    OtherOut,
    Income,
}

impl TransactionKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::OwnIn => "own_in",
            Self::OwnOut => "own_out",
            Self::Reversal => "reversal",
            Self::Card => "card",
            Self::Payment => "payment",
            Self::DirectDebit => "direct_debit",
            Self::TransferOut => "transfer_out",
            Self::OtherOut => "other_out",
            Self::Income => "income",
        }
    }
}

pub fn account_tail(account: &str) -> String {
    let digits: Vec<char> = account.chars().filter(char::is_ascii_digit).collect();
    let start = digits.len().saturating_sub(4);
    digits[start..].iter().collect()
}

/// The four digits a K PLUS alert shows for an account (`xxx-x-x1234-x`):
/// the last four before the final check digit.
pub fn alert_account_tail(account: &str) -> String {
    let digits: String = account.chars().filter(char::is_ascii_digit).collect();
    account_tail(&digits[..digits.len().saturating_sub(1)])
}

pub(crate) fn parse_satang(raw: &str) -> Option<i64> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    let (neg, rest) = if let Some(r) = s.strip_prefix('-') {
        (true, r)
    } else if let Some(r) = s.strip_prefix('+') {
        (false, r)
    } else {
        (false, s)
    };
    if rest.is_empty() || rest.starts_with(',') || rest.ends_with(',') {
        return None;
    }
    let (int_part, frac_part) = match rest.split_once('.') {
        Some((i, f)) => {
            if f.contains('.') {
                return None;
            }
            (i, Some(f))
        }
        None => (rest, None),
    };
    if int_part.is_empty() || int_part.ends_with(',') {
        return None;
    }
    let mut baht: i64 = 0;
    for ch in int_part.chars() {
        if ch == ',' {
            continue;
        }
        let d = ch.to_digit(10)?;
        baht = baht.checked_mul(10)?.checked_add(i64::from(d))?;
    }
    let satang_frac: i64 = match frac_part {
        None => 0,
        Some(f) if f.len() == 2 && f.bytes().all(|b| b.is_ascii_digit()) => f.parse().ok()?,
        Some(f) if f.len() == 1 && f.bytes().all(|b| b.is_ascii_digit()) => {
            f.parse::<i64>().ok()?.checked_mul(10)?
        }
        Some(_) => return None,
    };
    let mag = baht.checked_mul(100)?.checked_add(satang_frac)?;
    if neg { mag.checked_neg() } else { Some(mag) }
}

pub(crate) fn looks_like_money(token: &str) -> bool {
    let Some((_, frac)) = token.split_once('.') else {
        return false;
    };
    frac.len() == 2 && parse_satang(token).is_some()
}

pub(crate) fn normalize_be_year(year: i32) -> i32 {
    if year >= 2400 { year - 543 } else { year }
}

pub(crate) fn parse_dmy_slash(raw: &str) -> Option<NaiveDate> {
    let mut parts = raw.trim().split('/');
    let day: u32 = parts.next()?.parse().ok()?;
    let month: u32 = parts.next()?.parse().ok()?;
    let year: i32 = parts.next()?.parse().ok()?;
    if parts.next().is_some() {
        return None;
    }
    NaiveDate::from_ymd_opt(normalize_be_year(year), month, day)
}

pub(crate) fn parse_dd_mm_yy(raw: &str) -> Option<(u32, u32, i32)> {
    let b = raw.as_bytes();
    if b.len() != 8 || b[2] != b'-' || b[5] != b'-' {
        return None;
    }
    let day: u32 = raw.get(0..2)?.parse().ok()?;
    let month: u32 = raw.get(3..5)?.parse().ok()?;
    let yy: i32 = raw.get(6..8)?.parse().ok()?;
    Some((day, month, yy))
}

pub(crate) fn resolve_row_date(
    day: u32,
    month: u32,
    yy: i32,
    period_start: NaiveDate,
    period_end: NaiveDate,
) -> Option<NaiveDate> {
    use chrono::Datelike;
    let base = (period_start.year() / 100) * 100 + yy;
    let candidates = [base - 100, base, base + 100];
    for y in candidates {
        if let Some(d) = NaiveDate::from_ymd_opt(y, month, day)
            && d >= period_start
            && d <= period_end
        {
            return Some(d);
        }
    }
    candidates
        .into_iter()
        .filter_map(|y| NaiveDate::from_ymd_opt(y, month, day))
        .min_by_key(|d| (d.year() - period_start.year()).abs())
}

pub(crate) fn parse_hh_mm(raw: &str) -> Option<NaiveTime> {
    let b = raw.as_bytes();
    if b.len() != 5 || b[2] != b':' {
        return None;
    }
    let h: u32 = raw.get(0..2)?.parse().ok()?;
    let m: u32 = raw.get(3..5)?.parse().ok()?;
    NaiveTime::from_hms_opt(h, m, 0)
}

pub(crate) fn starts_with_dd_mm_yy(line: &str) -> bool {
    let b = line.as_bytes();
    if b.len() < 8 {
        return false;
    }
    let date_ok = b[0].is_ascii_digit()
        && b[1].is_ascii_digit()
        && b[2] == b'-'
        && b[3].is_ascii_digit()
        && b[4].is_ascii_digit()
        && b[5] == b'-'
        && b[6].is_ascii_digit()
        && b[7].is_ascii_digit();
    date_ok && (b.len() == 8 || b[8].is_ascii_whitespace())
}

pub fn extract_counterparty(details: &str) -> Option<String> {
    let d = details.trim();
    if d.is_empty()
        || d.starts_with("EDC/E-Commerce Ref Code")
        || d.starts_with("ATM ")
        || d.contains("ATM Ref Code")
        || d.starts_with("Automatic Transfer Ref Code")
    {
        return None;
    }
    let after = after_paid_for_ref(d).or_else(|| after_to_from_account(d))?;
    let mut end = after.len();
    for marker in ["+", " (", " Ref", " Direct"] {
        if let Some(pos) = after.find(marker)
            && pos < end
        {
            end = pos;
        }
    }
    let cleaned = after[..end].trim();
    if cleaned.is_empty() {
        None
    } else {
        Some(cleaned.to_string())
    }
}

fn after_paid_for_ref(d: &str) -> Option<&str> {
    let idx = d.find("Paid for Ref ")?;
    let rest = d[idx + "Paid for Ref ".len()..].trim_start();
    let (_, tail) = rest.split_once(char::is_whitespace)?;
    Some(tail.trim_start())
}

fn is_x_four_digits(token: &str) -> bool {
    let b = token.as_bytes();
    b.len() == 5 && b[0] == b'X' && b[1..].iter().all(u8::is_ascii_digit)
}

fn after_to_from_account(d: &str) -> Option<&str> {
    let mut offset = 0usize;
    let mut saw_dir = false;
    while offset < d.len() {
        let slice = &d[offset..];
        let ws_leading = slice.len() - slice.trim_start().len();
        offset += ws_leading;
        if offset >= d.len() {
            break;
        }
        let token_slice = &d[offset..];
        let token_len = token_slice
            .find(char::is_whitespace)
            .unwrap_or(token_slice.len());
        let token = &token_slice[..token_len];
        offset += token_len;
        if !saw_dir {
            if token == "To" || token == "From" {
                saw_dir = true;
            }
        } else if is_x_four_digits(token) {
            return Some(d[offset..].trim_start());
        }
    }
    None
}

fn normalize_name(s: &str) -> String {
    s.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(char::to_uppercase)
        .collect()
}

pub fn is_own_account(counterparty: &str, holder_name: &str) -> bool {
    let a = normalize_name(counterparty);
    let b = normalize_name(holder_name);
    let (shorter, longer) = if a.chars().count() <= b.chars().count() {
        (a.as_str(), b.as_str())
    } else {
        (b.as_str(), a.as_str())
    };
    shorter.chars().count() >= 8 && longer.starts_with(shorter)
}

pub fn classify_kind(
    description: &str,
    amount_satang: i64,
    counterparty: Option<&str>,
    holder_name: &str,
) -> TransactionKind {
    if let Some(cp) = counterparty
        && is_own_account(cp, holder_name)
    {
        return if amount_satang >= 0 {
            TransactionKind::OwnIn
        } else {
            TransactionKind::OwnOut
        };
    }
    let desc = description.trim();
    if desc.eq_ignore_ascii_case("Error Correction") && amount_satang > 0 {
        return TransactionKind::Reversal;
    }
    if amount_satang < 0 {
        if desc.eq_ignore_ascii_case("Debit Card Spending") {
            TransactionKind::Card
        } else if desc.eq_ignore_ascii_case("Payment") {
            TransactionKind::Payment
        } else if desc.eq_ignore_ascii_case("Direct Debit") {
            TransactionKind::DirectDebit
        } else if desc.eq_ignore_ascii_case("Transfer Withdrawal") {
            TransactionKind::TransferOut
        } else {
            TransactionKind::OtherOut
        }
    } else {
        TransactionKind::Income
    }
}
