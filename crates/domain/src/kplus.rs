use crate::kplus_details::{
    TransactionKind, classify_kind, extract_counterparty, looks_like_money, parse_dd_mm_yy,
    parse_hh_mm, parse_satang, resolve_row_date, starts_with_dd_mm_yy,
};
use crate::kplus_header::{
    HeaderState, err, finalize_statement, is_terminator, parse_beginning_balance,
    parse_header_line, parse_page_of,
};
use chrono::Timelike;
use std::fmt;

pub use crate::kplus_header::KPlusParseError;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KPlusErrorCode {
    NotKPlus,
    MissingHeader,
    InvalidHeader,
    InvalidDate,
    InvalidAmount,
    InvalidRow,
    PageSequence,
    AmountMismatch,
    BeginningBalanceMismatch,
    EndingBalanceMismatch,
    WithdrawalCountMismatch,
    WithdrawalSumMismatch,
    DepositCountMismatch,
    DepositSumMismatch,
    Overflow,
}

#[derive(Clone, PartialEq, Eq)]
pub struct ParsedTransaction {
    pub occurred_at: String,
    pub amount_satang: i64,
    pub balance_satang: i64,
    pub description: String,
    pub counterparty: Option<String>,
    pub details: String,
    pub kind: TransactionKind,
}

impl fmt::Debug for ParsedTransaction {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ParsedTransaction")
            .field("occurred_at", &self.occurred_at)
            .field("amount_satang", &"<redacted>")
            .field("balance_satang", &"<redacted>")
            .field("description", &self.description)
            .field("counterparty", &"<redacted>")
            .field("details", &"<redacted>")
            .field("kind", &self.kind)
            .finish()
    }
}

#[derive(Clone, PartialEq, Eq)]
pub struct ParsedStatement {
    pub account: String,
    pub holder_name: String,
    pub period_start: String,
    pub period_end: String,
    pub page_count: usize,
    pub opening_satang: i64,
    pub closing_satang: i64,
    pub total_withdrawal_count: usize,
    pub total_withdrawal_satang: i64,
    pub total_deposit_count: usize,
    pub total_deposit_satang: i64,
    pub transactions: Vec<ParsedTransaction>,
}

impl fmt::Debug for ParsedStatement {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ParsedStatement")
            .field("account", &"<redacted>")
            .field("holder_name", &"<redacted>")
            .field("period_start", &self.period_start)
            .field("period_end", &self.period_end)
            .field("page_count", &self.page_count)
            .field("opening_satang", &"<redacted>")
            .field("closing_satang", &"<redacted>")
            .field("total_withdrawal_count", &self.total_withdrawal_count)
            .field("total_withdrawal_satang", &"<redacted>")
            .field("total_deposit_count", &self.total_deposit_count)
            .field("total_deposit_satang", &"<redacted>")
            .field("transaction_count", &self.transactions.len())
            .finish()
    }
}

pub fn is_kplus_statement(text: &str) -> bool {
    crate::kplus_header::is_kplus_statement(text)
}

struct PendingRow {
    line: usize,
    occurred_at: String,
    description: String,
    signed_amount: i64,
    balance_satang: i64,
    details: String,
}

fn flush_row(
    pending: &mut Option<PendingRow>,
    holder_name: &str,
    out: &mut Vec<ParsedTransaction>,
) {
    let Some(row) = pending.take() else {
        return;
    };
    let details = row.details.trim().to_string();
    let counterparty = extract_counterparty(&details);
    let kind = classify_kind(
        &row.description,
        row.signed_amount,
        counterparty.as_deref(),
        holder_name,
    );
    out.push(ParsedTransaction {
        occurred_at: row.occurred_at,
        amount_satang: row.signed_amount,
        balance_satang: row.balance_satang,
        description: row.description,
        counterparty,
        details,
        kind,
    });
}

fn parse_row_line(
    line: &str,
    line_no: usize,
    st: &mut HeaderState,
) -> Result<PendingRow, KPlusParseError> {
    let (period_start, period_end) = match (st.period_start, st.period_end) {
        (Some(s), Some(e)) => (s, e),
        _ => return Err(err(KPlusErrorCode::MissingHeader, line_no)),
    };
    let prev = st
        .prev_balance
        .ok_or_else(|| err(KPlusErrorCode::MissingHeader, line_no))?;
    let tokens: Vec<&str> = line.split_whitespace().collect();
    if tokens.len() < 5 {
        return Err(err(KPlusErrorCode::InvalidRow, line_no));
    }
    let (day, month, yy) =
        parse_dd_mm_yy(tokens[0]).ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
    let date = resolve_row_date(day, month, yy, period_start, period_end)
        .ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
    let time = parse_hh_mm(tokens[1]).ok_or_else(|| err(KPlusErrorCode::InvalidDate, line_no))?;
    let amt_idx = tokens[2..]
        .iter()
        .position(|t| looks_like_money(t))
        .map(|i| i + 2)
        .ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    if amt_idx == 2 || amt_idx + 1 >= tokens.len() {
        return Err(err(KPlusErrorCode::InvalidRow, line_no));
    }
    let printed_amt =
        parse_satang(tokens[amt_idx]).ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    let balance = parse_satang(tokens[amt_idx + 1])
        .ok_or_else(|| err(KPlusErrorCode::InvalidAmount, line_no))?;
    let delta = balance
        .checked_sub(prev)
        .ok_or_else(|| err(KPlusErrorCode::Overflow, line_no))?;
    let abs_delta = delta
        .checked_abs()
        .ok_or_else(|| err(KPlusErrorCode::Overflow, line_no))?;
    if abs_delta != printed_amt {
        return Err(err(KPlusErrorCode::AmountMismatch, line_no));
    }
    if delta < 0 {
        let mag = delta
            .checked_neg()
            .ok_or_else(|| err(KPlusErrorCode::Overflow, line_no))?;
        st.withdrawal_count += 1;
        st.withdrawal_sum = st
            .withdrawal_sum
            .checked_add(mag)
            .ok_or_else(|| err(KPlusErrorCode::Overflow, line_no))?;
    } else if delta > 0 {
        st.deposit_count += 1;
        st.deposit_sum = st
            .deposit_sum
            .checked_add(delta)
            .ok_or_else(|| err(KPlusErrorCode::Overflow, line_no))?;
    }
    st.prev_balance = Some(balance);
    let occurred_at = format!("{}T{:02}:{:02}:00+07:00", date, time.hour(), time.minute());
    Ok(PendingRow {
        line: line_no,
        occurred_at,
        description: tokens[2..amt_idx].join(" "),
        signed_amount: delta,
        balance_satang: balance,
        details: tokens[amt_idx + 2..].join(" "),
    })
}

pub fn parse_kplus_statement(text: &str) -> Result<ParsedStatement, KPlusParseError> {
    if !is_kplus_statement(text) {
        return Err(err(KPlusErrorCode::NotKPlus, 1));
    }
    let mut st = HeaderState::default();
    let mut transactions = Vec::new();
    let mut pending: Option<PendingRow> = None;
    let mut in_rows = false;
    let mut last_line_no = 1usize;

    for (idx, raw) in text.lines().enumerate() {
        let line_no = idx + 1;
        last_line_no = line_no;
        let line = raw.trim_end_matches('\r').trim();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("PAGE/OF ") {
            flush_row(
                &mut pending,
                st.holder_name.as_deref().unwrap_or(""),
                &mut transactions,
            );
            in_rows = false;
            let (page, total) = parse_page_of(rest, line_no)?;
            if let Some(expected) = st.expected_pages
                && total != expected
            {
                return Err(err(KPlusErrorCode::PageSequence, line_no));
            }
            st.expected_pages = Some(total);
            if page != st.last_page_seen + 1 || page > total {
                return Err(err(KPlusErrorCode::PageSequence, line_no));
            }
            st.last_page_seen = page;
        } else if in_rows && is_terminator(line) {
            flush_row(
                &mut pending,
                st.holder_name.as_deref().unwrap_or(""),
                &mut transactions,
            );
            in_rows = false;
        } else if in_rows && starts_with_dd_mm_yy(line) {
            flush_row(
                &mut pending,
                st.holder_name.as_deref().unwrap_or(""),
                &mut transactions,
            );
            pending = Some(parse_row_line(line, line_no, &mut st)?);
        } else if in_rows {
            let row = pending
                .as_mut()
                .ok_or_else(|| err(KPlusErrorCode::InvalidRow, line_no))?;
            if !row.details.is_empty() {
                row.details.push(' ');
            }
            row.details.push_str(line);
            row.line = line_no;
        } else if starts_with_dd_mm_yy(line) && line.contains("Beginning Balance ") {
            parse_beginning_balance(line, line_no, &mut st)?;
            in_rows = true;
        } else {
            parse_header_line(line, line_no, &mut st)?;
        }
    }

    let last_row_line = pending.as_ref().map(|r| r.line).unwrap_or(last_line_no);
    flush_row(
        &mut pending,
        st.holder_name.as_deref().unwrap_or(""),
        &mut transactions,
    );
    finalize_statement(st, last_row_line, last_line_no, transactions)
}
