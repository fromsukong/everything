use crate::error::AppError;
use crate::features::money::dto::ReparseResult;
use everything_domain::{is_kplus_statement, parse_kplus_statement};
use rusqlite::{Connection, Transaction, params};
use std::collections::HashMap;
use uuid::Uuid;

#[derive(Debug, Clone, Copy)]
pub enum ParseOutcome {
    Parsed,
    Failed,
    Unsupported,
}

pub fn parse_and_store_in_tx(
    tx: &Transaction<'_>,
    statement_id: &str,
    text: &str,
) -> Result<ParseOutcome, AppError> {
    if !is_kplus_statement(text) {
        tx.execute(
            "UPDATE money_statements
             SET parse_status = 'unsupported',
                 account = NULL,
                 period_start = NULL,
                 period_end = NULL,
                 closing_satang = NULL
             WHERE id = ?1",
            params![statement_id],
        )?;
        return Ok(ParseOutcome::Unsupported);
    }

    let parsed = match parse_kplus_statement(text) {
        Ok(p) => p,
        Err(_err) => {
            tx.execute(
                "UPDATE money_statements
                 SET parse_status = 'failed',
                     account = NULL,
                     period_start = NULL,
                     period_end = NULL,
                     closing_satang = NULL
                 WHERE id = ?1",
                params![statement_id],
            )?;
            return Ok(ParseOutcome::Failed);
        }
    };

    tx.execute(
        "UPDATE money_statements
         SET parse_status = 'parsed',
             account = ?2,
             period_start = ?3,
             period_end = ?4,
             closing_satang = ?5
         WHERE id = ?1",
        params![
            statement_id,
            parsed.account,
            parsed.period_start,
            parsed.period_end,
            parsed.closing_satang,
        ],
    )?;

    let mut seen: HashMap<(String, i64, i64), i64> = HashMap::new();
    let mut stmt = tx.prepare_cached(
        "INSERT OR IGNORE INTO money_transactions (
            id, account, occurred_at, amount_satang, balance_satang, occurrence,
            description, counterparty, details, kind, statement_id, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, NULL)",
    )?;
    for row in &parsed.transactions {
        let key = (
            row.occurred_at.clone(),
            row.amount_satang,
            row.balance_satang,
        );
        let occ = *seen.entry(key).and_modify(|n| *n += 1).or_insert(0);
        stmt.execute(params![
            Uuid::new_v4().to_string(),
            parsed.account,
            row.occurred_at,
            row.amount_satang,
            row.balance_satang,
            occ,
            row.description,
            row.counterparty,
            row.details,
            row.kind.as_str(),
            statement_id,
        ])?;
    }
    Ok(ParseOutcome::Parsed)
}

fn run_reparse(conn: &mut Connection, sql: &str) -> Result<ReparseResult, AppError> {
    let tx = conn.transaction()?;
    let pending: Vec<(String, String)> = {
        let mut stmt = tx.prepare(sql)?;
        let rows = stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?;
        rows.collect::<Result<Vec<_>, _>>()?
    };
    let mut result = ReparseResult::default();
    for (id, text) in pending {
        match parse_and_store_in_tx(&tx, &id, &text)? {
            ParseOutcome::Parsed => result.parsed += 1,
            ParseOutcome::Failed => result.failed += 1,
            ParseOutcome::Unsupported => result.unsupported += 1,
        }
    }
    tx.commit()?;
    Ok(result)
}

pub fn backfill_unparsed(conn: &mut Connection) -> Result<ReparseResult, AppError> {
    run_reparse(
        conn,
        "SELECT id, text FROM money_statements
         WHERE deleted_at IS NULL AND parse_status IS NULL
         ORDER BY received_at ASC, id ASC",
    )
}

pub fn reparse_non_parsed(conn: &mut Connection) -> Result<ReparseResult, AppError> {
    run_reparse(
        conn,
        "SELECT id, text FROM money_statements
         WHERE deleted_at IS NULL AND (parse_status IS NULL OR parse_status != 'parsed')
         ORDER BY received_at ASC, id ASC",
    )
}
