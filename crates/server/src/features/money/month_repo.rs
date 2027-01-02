use crate::error::AppError;
use crate::features::contacts::repo as contacts_repo;
use crate::features::money::month_tx_repo::{load_alert_txs, load_statement_txs};
use crate::features::money::owes_repo;
use everything_domain::{Contact, LedgerInputTx, MoneyOwe, PayeeRule, TxOverride, TxTreatment};
use rusqlite::Connection;
use std::collections::{HashMap, HashSet};

#[derive(Debug)]
pub struct LedgerSnapshot {
    pub statement_through: Option<String>,
    pub statement_cutoffs: HashMap<String, String>,
    pub active_projects: HashSet<String>,
    pub budgets: HashMap<String, i64>,
    pub rules: HashMap<String, PayeeRule>,
    pub overrides: HashMap<String, TxOverride>,
    pub contacts: Vec<Contact>,
    pub owes: Vec<MoneyOwe>,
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

pub fn load_ledger_snapshot(conn: &Connection) -> Result<LedgerSnapshot, AppError> {
    let statement_through: Option<String> = conn.query_row(
        "SELECT MAX(period_end) FROM money_statements
         WHERE deleted_at IS NULL AND parse_status = 'parsed' AND period_end IS NOT NULL",
        [],
        |r| r.get(0),
    )?;
    let mut transactions = Vec::new();
    let mut statement_cutoffs = HashMap::new();
    load_statement_txs(conn, &mut transactions, &mut statement_cutoffs)?;
    load_alert_txs(conn, &mut transactions)?;
    Ok(LedgerSnapshot {
        statement_through,
        statement_cutoffs,
        active_projects: load_active_projects(conn)?,
        budgets: load_budgets(conn)?,
        rules: load_rules(conn)?,
        overrides: load_overrides(conn)?,
        contacts: contacts_repo::list_active_contacts(conn)?,
        owes: owes_repo::list_active_owes(conn, None)?,
        transactions,
    })
}
