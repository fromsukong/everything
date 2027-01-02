use crate::error::AppError;
use everything_domain::{
    KPLUS_PACKAGE, LedgerInputTx, MAKE_PACKAGE, PayeeRule, TxOverride, TxTreatment, account_tail,
    parse_money_notification,
};
use rusqlite::{Connection, params};
use std::collections::{HashMap, HashSet};

#[derive(Debug)]
pub struct LedgerSnapshot {
    pub statement_through: Option<String>,
    pub active_projects: HashSet<String>,
    pub budgets: HashMap<String, i64>,
    pub rules: HashMap<String, PayeeRule>,
    pub overrides: HashMap<String, TxOverride>,
    pub transactions: Vec<LedgerInputTx>,
}

pub fn load_active_projects(conn: &Connection) -> Result<HashSet<String>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id FROM para_items
         WHERE deleted_at IS NULL AND type = 'project' AND status = 'active'",
    )?;
    let rows = stmt.query_map([], |r| r.get::<_, String>(0))?;
    rows.collect::<Result<HashSet<_>, _>>()
        .map_err(AppError::from)
}

fn load_budgets(conn: &Connection) -> Result<HashMap<String, i64>, AppError> {
    let mut stmt = conn.prepare_cached("SELECT space, amount_satang FROM money_budgets")?;
    let rows = stmt.query_map([], |r| Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?)))?;
    rows.collect::<Result<HashMap<_, _>, _>>()
        .map_err(AppError::from)
}

fn load_rules(conn: &Connection) -> Result<HashMap<String, PayeeRule>, AppError> {
    let mut stmt =
        conn.prepare_cached("SELECT payee_norm, space, treatment FROM money_payee_rules")?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, Option<String>>(1)?,
            r.get::<_, String>(2)?,
        ))
    })?;
    let mut out = HashMap::new();
    for row in rows {
        let (payee_norm, space, treatment_str) = row?;
        if let Some(treatment) = TxTreatment::parse_user_value(&treatment_str) {
            out.insert(
                payee_norm.clone(),
                PayeeRule {
                    payee_norm,
                    space,
                    treatment,
                },
            );
        }
    }
    Ok(out)
}

fn load_overrides(conn: &Connection) -> Result<HashMap<String, TxOverride>, AppError> {
    let mut stmt = conn.prepare_cached("SELECT tx_id, space, treatment FROM money_tx_overrides")?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, Option<String>>(1)?,
            r.get::<_, Option<String>>(2)?,
        ))
    })?;
    let mut out = HashMap::new();
    for row in rows {
        let (tx_id, space, t_opt) = row?;
        out.insert(
            tx_id.clone(),
            TxOverride {
                tx_id,
                space,
                treatment: t_opt.as_deref().and_then(TxTreatment::parse_user_value),
            },
        );
    }
    Ok(out)
}

fn load_statement_txs(conn: &Connection, out: &mut Vec<LedgerInputTx>) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT t.id, t.occurred_at, t.amount_satang, t.account,
                t.description, t.counterparty, t.kind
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
        ))
    })?;
    for row in rows {
        let (id, occurred_at, amount_satang, account, description, counterparty, kind) = row?;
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
            account_tail: account_tail(&account),
            name,
            note: None,
            kind,
            provisional: false,
            source_package: None,
        });
    }
    Ok(())
}

fn load_alert_txs(conn: &Connection, out: &mut Vec<LedgerInputTx>) -> Result<(), AppError> {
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

pub fn load_ledger_snapshot(conn: &Connection) -> Result<LedgerSnapshot, AppError> {
    let statement_through: Option<String> = conn.query_row(
        "SELECT MAX(period_end) FROM money_statements
         WHERE deleted_at IS NULL AND parse_status = 'parsed' AND period_end IS NOT NULL",
        [],
        |r| r.get(0),
    )?;
    let mut transactions = Vec::new();
    load_statement_txs(conn, &mut transactions)?;
    load_alert_txs(conn, &mut transactions)?;
    Ok(LedgerSnapshot {
        statement_through,
        active_projects: load_active_projects(conn)?,
        budgets: load_budgets(conn)?,
        rules: load_rules(conn)?,
        overrides: load_overrides(conn)?,
        transactions,
    })
}
