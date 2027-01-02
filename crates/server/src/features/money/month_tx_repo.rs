use crate::error::AppError;
use everything_domain::{
    KPLUS_PACKAGE, LedgerInputTx, MAKE_PACKAGE, alert_account_tail, parse_money_notification,
};
use rusqlite::{Connection, params};
use std::collections::HashMap;

pub fn load_statement_txs(
    conn: &Connection,
    out: &mut Vec<LedgerInputTx>,
    cutoffs: &mut HashMap<String, String>,
) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT t.id, t.occurred_at, t.amount_satang, t.account,
                t.description, t.counterparty, t.kind, s.period_end
         FROM money_transactions t
         JOIN money_statements s ON s.id = t.statement_id
         WHERE t.deleted_at IS NULL AND s.deleted_at IS NULL",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, i64>(2)?,
            r.get::<_, String>(3)?,
            r.get::<_, String>(4)?,
            r.get::<_, Option<String>>(5)?,
            r.get::<_, String>(6)?,
            r.get::<_, Option<String>>(7)?,
        ))
    })?;
    for row in rows {
        let (id, occurred_at, amount_satang, account, description, counterparty, kind, end) = row?;
        let tail = alert_account_tail(&account);
        if let Some(end) = end {
            let latest = cutoffs.entry(tail.clone()).or_default();
            if *latest < end {
                *latest = end;
            }
        }
        let cp = counterparty
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        let name = match (kind.as_str(), cp) {
            ("card" | "reversal", None) => "Card".to_string(),
            (_, Some(n)) => n.to_string(),
            (_, None) => description,
        };
        out.push(LedgerInputTx {
            id,
            occurred_at,
            amount_satang,
            account_tail: tail,
            name,
            note: None,
            kind,
            provisional: false,
            source_package: None,
        });
    }
    Ok(())
}

pub fn load_alert_txs(conn: &Connection, out: &mut Vec<LedgerInputTx>) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, package, posted_at, title, body
         FROM money_notifications
         WHERE deleted_at IS NULL AND package IN (?1, ?2)",
    )?;
    let rows = stmt.query_map(params![KPLUS_PACKAGE, MAKE_PACKAGE], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, String>(3)?,
            r.get::<_, String>(4)?,
        ))
    })?;
    for row in rows {
        let (id, package, posted_at, title, body) = row?;
        if let Some(parsed) = parse_money_notification(&package, &posted_at, &title, &body) {
            let kind = if parsed.amount_satang > 0 {
                "income"
            } else {
                "other_out"
            };
            out.push(LedgerInputTx {
                id: format!("notif:{id}"),
                occurred_at: parsed.occurred_at,
                amount_satang: parsed.amount_satang,
                account_tail: parsed.account_tail,
                name: parsed.name,
                note: parsed.note,
                kind: kind.to_string(),
                provisional: true,
                source_package: Some(parsed.source_package),
            });
        }
    }
    Ok(())
}
