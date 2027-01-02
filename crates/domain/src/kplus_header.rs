use crate::kplus::{KPlusErrorCode, ParsedStatement, ParsedTransaction};
use crate::kplus_details::{parse_dmy_slash, parse_satang};
use chrono::NaiveDate;
use std::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct KPlusParseError {
    pub code: KPlusErrorCode,
    pub line: usize,
}

impl fmt::Display for KPlusParseError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "kplus parse error: {:?} at line {}",
            self.code, self.line
        )
    }
}

impl std::error::Error for KPlusParseError {}

pub(crate) fn err(code: KPlusErrorCode, line: usize) -> KPlusParseError {
    KPlusParseError { code, line }
}

#[derive(Default)]
pub(crate) struct HeaderState {
    pub holder_name: Option<String>,
    pub account: Option<String>,
    pub period_start: Option<NaiveDate>,
    pub period_end: Option<NaiveDate>,
    pub ending_satang: Option<i64>,
    pub withdrawal_total: Option<(usize, i64)>,
    pub deposit_total: Option<(usize, i64)>,
    pub expected_pages: Option<usize>,
    pub last_page_seen: usize,
    pub opening_satang: Option<i64>,
    pub prev_balance: Option<i64>,
    pub withdrawal_count: usize,
    pub withdrawal_sum: i64,
    pub deposit_count: usize,
    pub deposit_sum: i64,
}

pub(crate) fn is_kplus_statement(text: &str) -> bool {
    let mut has_page_of = false;
    let mut has_kbpdf = false;
    let mut has_issued = false;
    let mut has_account_no = false;
    let mut has_period = false;
    for raw in text.lines() {
        let line = raw.trim_end_matches('\r').trim();
        if line.starts_with("PAGE/OF ") {
            has_page_of = true;
        } else if line.starts_with("KBPDF-") {
            has_kbpdf = true;
        } else if line.starts_with("Issued by K PLUS") {
            has_issued = true;
        } else if line.contains("Account Number ") {
            has_account_no = true;
        } else if line.starts_with("Period ") {
            has_period = true;
        }
    }
    has_kbpdf || has_issued || (has_page_of && has_account_no && has_period)
}

pub(crate) fn parse_total_line(
    rest: &str,
    line_no: usize,
) -> Result<(usize, i64), KPlusParseError> {
    let mut tokens = rest.split_whitespace();
    let count: usize = tokens
        .next()
        .and_then(|t| t.parse().ok())
        .ok_or_else(|| err(KPlusErrorCode::InvalidHeader, line_no))?;
    let unit = tokens.next().unwrap_or("");
    if !unit.eq_ignore_ascii_case("Items") && !unit.eq_ignore_ascii_case("Item") {
        return Err(err(KPlusErrorCode::InvalidHeader, line_no));
    }
    let amt_str = tokens
        .next()
        .ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    let amt = parse_satang(amt_str).ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    if amt < 0 {
        return Err(err(KPlusErrorCode::InvalidAmount, line_no));
    }
    Ok((count, amt))
}

pub(crate) fn parse_page_of(rest: &str, line_no: usize) -> Result<(usize, usize), KPlusParseError> {
    let (p, t) = rest
        .trim()
        .split_once('/')
        .ok_or_else(|| err(KPlusErrorCode::InvalidHeader, line_no))?;
    let page: usize = p
        .trim()
        .parse()
        .ok()
        .filter(|n| *n >= 1)
        .ok_or_else(|| err(KPlusErrorCode::InvalidHeader, line_no))?;
    let total: usize = t
        .trim()
        .parse()
        .ok()
        .filter(|n| *n >= 1)
        .ok_or_else(|| err(KPlusErrorCode::InvalidHeader, line_no))?;
    Ok((page, total))
}

pub(crate) fn parse_header_line(
    line: &str,
    line_no: usize,
    st: &mut HeaderState,
) -> Result<(), KPlusParseError> {
    if let Some(rest) = line.strip_prefix("Account ")
        && !line.starts_with("Account Number ")
        && let Some((name, _)) = rest.split_once(" Reference Code ")
    {
        let trimmed = name.trim();
        if trimmed.is_empty() {
            return Err(err(KPlusErrorCode::InvalidHeader, line_no));
        }
        st.holder_name.get_or_insert_with(|| trimmed.to_string());
    }
    if let Some((_, acct_raw)) = line.split_once("Account Number ") {
        let acct = acct_raw.trim();
        if acct.is_empty() {
            return Err(err(KPlusErrorCode::InvalidHeader, line_no));
        }
        if let Some(existing) = st.account.as_deref()
            && existing != acct
        {
            return Err(err(KPlusErrorCode::InvalidHeader, line_no));
        }
        st.account.get_or_insert_with(|| acct.to_string());
    }
    if let Some(rest) = line.strip_prefix("Period ") {
        let (a, b) = rest
            .split_once(" - ")
            .ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
        let start = parse_dmy_slash(a).ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
        let end = parse_dmy_slash(b).ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
        if end < start {
            return Err(err(KPlusErrorCode::InvalidDate, line_no));
        }
        st.period_start = Some(start);
        st.period_end = Some(end);
    }
    if let Some((_, end_raw)) = line.split_once("Ending Balance ") {
        let token = end_raw
            .split_whitespace()
            .next()
            .ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
        let bal = parse_satang(token).ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
        st.ending_satang = Some(bal);
    }
    if let Some(rest) = line.strip_prefix("Total Withdrawal ") {
        st.withdrawal_total = Some(parse_total_line(rest, line_no)?);
    }
    if let Some(rest) = line.strip_prefix("Total Deposit ") {
        st.deposit_total = Some(parse_total_line(rest, line_no)?);
    }
    Ok(())
}

pub(crate) fn is_terminator(line: &str) -> bool {
    line.starts_with("Issued by")
        || line.starts_with("KBPDF-")
        || line.starts_with("PAGE/OF")
        || line.starts_with("For ")
}

pub(crate) fn parse_beginning_balance(
    line: &str,
    line_no: usize,
    st: &mut HeaderState,
) -> Result<(), KPlusParseError> {
    let (_, bal_raw) = line
        .split_once("Beginning Balance ")
        .ok_or_else(|| err(KPlusErrorCode::InvalidHeader, line_no))?;
    let token = bal_raw
        .split_whitespace()
        .next()
        .ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    let bal = parse_satang(token).ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    if let Some(prev) = st.prev_balance {
        if bal != prev {
            return Err(err(KPlusErrorCode::BeginningBalanceMismatch, line_no));
        }
    } else {
        st.opening_satang = Some(bal);
        st.prev_balance = Some(bal);
    }
    Ok(())
}

pub(crate) fn finalize_statement(
    st: HeaderState,
    last_row_line: usize,
    last_line_no: usize,
    transactions: Vec<ParsedTransaction>,
) -> Result<ParsedStatement, KPlusParseError> {
    let account = st
        .account
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let holder_name = st
        .holder_name
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let period_start = st
        .period_start
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let period_end = st
        .period_end
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let expected_pages = st
        .expected_pages
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    if st.last_page_seen != expected_pages {
        return Err(err(KPlusErrorCode::PageSequence, last_line_no));
    }
    let opening_satang = st
        .opening_satang
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, last_line_no))?;
    let ending_satang = st
        .ending_satang
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let (tw_count, tw_sum) = st
        .withdrawal_total
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    let (td_count, td_sum) = st
        .deposit_total
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, 1))?;
    if st.prev_balance.unwrap_or(opening_satang) != ending_satang {
        return Err(err(KPlusErrorCode::EndingBalanceMismatch, last_row_line));
    }
    if st.withdrawal_count != tw_count {
        return Err(err(KPlusErrorCode::WithdrawalCountMismatch, last_line_no));
    }
    if st.withdrawal_sum != tw_sum {
        return Err(err(KPlusErrorCode::WithdrawalSumMismatch, last_line_no));
    }
    if st.deposit_count != td_count {
        return Err(err(KPlusErrorCode::DepositCountMismatch, last_line_no));
    }
    if st.deposit_sum != td_sum {
        return Err(err(KPlusErrorCode::DepositSumMismatch, last_line_no));
    }
    Ok(ParsedStatement {
        account,
        holder_name,
        period_start: period_start.to_string(),
        period_end: period_end.to_string(),
        page_count: expected_pages,
        opening_satang,
        closing_satang: ending_satang,
        total_withdrawal_count: tw_count,
        total_withdrawal_satang: tw_sum,
        total_deposit_count: td_count,
        total_deposit_satang: td_sum,
        transactions,
    })
}
