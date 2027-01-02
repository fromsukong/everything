use crate::error::AppError;
use everything_domain::{
    MoneyAccountSummary, MoneyMonthSummary, MoneyPayeeSummary, MoneySummary, account_tail,
};
use rusqlite::Connection;
use std::cmp::Reverse;
use std::collections::{BTreeMap, HashMap};

const MAX_TOP_PAYEES: usize = 5;

struct AccountAcc {
    account_tail: String,
    balance_satang: i64,
    period_start: String,
    period_end: String,
}

#[derive(Default)]
struct PayeeAcc {
    count: i64,
    spend_satang: i64,
}

#[derive(Default)]
struct MonthAcc {
    income_satang: i64,
    spend_satang: i64,
    own_net_satang: i64,
    transaction_count: i64,
    payees: HashMap<String, PayeeAcc>,
}

fn load_accounts(conn: &Connection) -> Result<Vec<MoneyAccountSummary>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT account, period_start, period_end, closing_satang
         FROM money_statements
         WHERE deleted_at IS NULL
           AND parse_status = 'parsed'
           AND account IS NOT NULL
           AND period_start IS NOT NULL
           AND period_end IS NOT NULL
           AND closing_satang IS NOT NULL
         ORDER BY period_end DESC, received_at DESC, id DESC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, i64>(3)?,
        ))
    })?;
    let mut by_account: BTreeMap<String, AccountAcc> = BTreeMap::new();
    for item in rows {
        let (account, period_start, period_end, closing_satang) = item?;
        by_account
            .entry(account.clone())
            .and_modify(|acc| {
                if period_start < acc.period_start {
                    acc.period_start = period_start.clone();
                }
            })
            .or_insert_with(|| AccountAcc {
                account_tail: account_tail(&account),
                balance_satang: closing_satang,
                period_start,
                period_end,
            });
    }
    let mut out: Vec<MoneyAccountSummary> = by_account
        .into_values()
        .map(|a| MoneyAccountSummary {
            account_tail: a.account_tail,
            balance_satang: a.balance_satang,
            period_start: a.period_start,
            period_end: a.period_end,
        })
        .collect();
    out.sort_by(|a, b| a.account_tail.cmp(&b.account_tail));
    Ok(out)
}

fn load_months(conn: &Connection, max_months: usize) -> Result<Vec<MoneyMonthSummary>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT substr(t.occurred_at, 1, 7), t.amount_satang, t.kind, t.counterparty, t.description
         FROM money_transactions t
         JOIN money_statements s ON s.id = t.statement_id
         WHERE t.deleted_at IS NULL AND s.deleted_at IS NULL",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, i64>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, String>(4)?,
        ))
    })?;
    let mut by_month: BTreeMap<String, MonthAcc> = BTreeMap::new();
    for item in rows {
        let (month, amount, kind, counterparty, description) = item?;
        let acc = by_month.entry(month).or_default();
        acc.transaction_count += 1;
        match kind.as_str() {
            "income" => acc.income_satang = acc.income_satang.saturating_add(amount),
            "own_in" | "own_out" => acc.own_net_satang = acc.own_net_satang.saturating_add(amount),
            "card" | "payment" | "direct_debit" | "transfer_out" | "other_out" | "reversal" => {
                let delta = amount.saturating_neg();
                acc.spend_satang = acc.spend_satang.saturating_add(delta);
                let cp = counterparty
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty());
                let group = match (kind.as_str(), cp) {
                    ("card" | "reversal", None) => "Card".to_string(),
                    (_, Some(name)) => name.to_string(),
                    (_, None) => description,
                };
                let payee = acc.payees.entry(group).or_default();
                payee.spend_satang = payee.spend_satang.saturating_add(delta);
                if amount < 0 {
                    payee.count += 1;
                }
            }
            _ => {}
        }
    }

    let mut months: Vec<MoneyMonthSummary> = by_month
        .into_iter()
        .rev()
        .take(max_months)
        .map(|(month, acc)| {
            let mut top: Vec<MoneyPayeeSummary> = acc
                .payees
                .into_iter()
                .filter(|(_, p)| p.spend_satang > 0)
                .map(|(name, p)| MoneyPayeeSummary {
                    name,
                    count: p.count,
                    spend_satang: p.spend_satang,
                })
                .collect();
            top.sort_by(|a, b| {
                Reverse(a.spend_satang)
                    .cmp(&Reverse(b.spend_satang))
                    .then_with(|| a.name.cmp(&b.name))
            });
            top.truncate(MAX_TOP_PAYEES);
            MoneyMonthSummary {
                month,
                income_satang: acc.income_satang,
                spend_satang: acc.spend_satang,
                own_net_satang: acc.own_net_satang,
                transaction_count: acc.transaction_count,
                top_payees: top,
            }
        })
        .collect();
    months.shrink_to_fit();
    Ok(months)
}

pub fn get_summary(conn: &Connection, max_months: usize) -> Result<MoneySummary, AppError> {
    let (notification_count, last_notification_at): (i64, Option<String>) = conn.query_row(
        "SELECT COUNT(*), MAX(posted_at) FROM money_notifications WHERE deleted_at IS NULL",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    let (statement_count, last_statement_at): (i64, Option<String>) = conn.query_row(
        "SELECT COUNT(*), MAX(received_at) FROM money_statements WHERE deleted_at IS NULL",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    let unparsed_statement_count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM money_statements
         WHERE deleted_at IS NULL AND (parse_status IS NULL OR parse_status != 'parsed')",
        [],
        |r| r.get(0),
    )?;
    let accounts = load_accounts(conn)?;
    let months = load_months(conn, max_months)?;
    Ok(MoneySummary {
        notification_count,
        statement_count,
        last_notification_at,
        last_statement_at,
        unparsed_statement_count,
        accounts,
        months,
    })
}
