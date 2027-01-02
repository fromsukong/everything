use crate::error::AppError;
use everything_domain::{
    MoneyNotification, MoneyStatement, MoneyStatementMeta, MoneyTransactionView, account_tail,
};
use rusqlite::{Connection, OptionalExtension, Row, params};

const NOTIF_COLS: &str = "id, device_id, external_id, package, posted_at, title, body, received_at";
const STMT_META_COLS: &str = "id, sha256, filename, source_package, page_count, received_at";
const STMT_DETAIL_COLS: &str =
    "id, sha256, filename, source_package, page_count, received_at, text";

fn map_notification(r: &Row<'_>) -> Result<MoneyNotification, rusqlite::Error> {
    Ok(MoneyNotification {
        id: r.get(0)?,
        device_id: r.get(1)?,
        external_id: r.get(2)?,
        package: r.get(3)?,
        posted_at: r.get(4)?,
        title: r.get(5)?,
        text: r.get(6)?,
        received_at: r.get(7)?,
    })
}

fn map_statement_meta(r: &Row<'_>) -> Result<MoneyStatementMeta, rusqlite::Error> {
    Ok(MoneyStatementMeta {
        id: r.get(0)?,
        sha256: r.get(1)?,
        filename: r.get(2)?,
        source_package: r.get(3)?,
        page_count: r.get(4)?,
        received_at: r.get(5)?,
    })
}

fn map_statement(r: &Row<'_>) -> Result<MoneyStatement, rusqlite::Error> {
    Ok(MoneyStatement {
        id: r.get(0)?,
        sha256: r.get(1)?,
        filename: r.get(2)?,
        source_package: r.get(3)?,
        page_count: r.get(4)?,
        received_at: r.get(5)?,
        text: r.get(6)?,
    })
}

pub fn insert_notifications(
    conn: &mut Connection,
    items: &[MoneyNotification],
) -> Result<(usize, usize), AppError> {
    let tx = conn.transaction()?;
    let mut accepted = 0usize;
    let mut duplicates = 0usize;
    {
        let mut stmt = tx.prepare_cached(
            "INSERT OR IGNORE INTO money_notifications (
                id, device_id, external_id, package, posted_at, title, body, received_at, deleted_at
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, NULL)",
        )?;
        for item in items {
            let changed = stmt.execute(params![
                item.id,
                item.device_id,
                item.external_id,
                item.package,
                item.posted_at,
                item.title,
                item.text,
                item.received_at,
            ])?;
            if changed == 1 {
                accepted += 1;
            } else {
                duplicates += 1;
            }
        }
    }
    tx.commit()?;
    Ok((accepted, duplicates))
}

pub fn list_notifications(
    conn: &Connection,
    since: Option<&str>,
    limit: i64,
) -> Result<Vec<MoneyNotification>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {NOTIF_COLS} FROM money_notifications
         WHERE deleted_at IS NULL AND (?1 IS NULL OR posted_at >= ?1)
         ORDER BY posted_at DESC, id ASC
         LIMIT ?2"
    ))?;
    let rows = stmt.query_map(params![since, limit], map_notification)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn insert_statement(
    conn: &mut Connection,
    record: &MoneyStatement,
) -> Result<(MoneyStatementMeta, bool), AppError> {
    let tx = conn.transaction()?;
    let changed = tx.execute(
        "INSERT OR IGNORE INTO money_statements (
            id, sha256, filename, source_package, page_count, text, received_at, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, NULL)",
        params![
            record.id,
            record.sha256,
            record.filename,
            record.source_package,
            record.page_count,
            record.text,
            record.received_at,
        ],
    )?;
    if changed == 1 {
        super::parse_repo::parse_and_store_in_tx(&tx, &record.id, &record.text)?;
        tx.commit()?;
        return Ok((
            MoneyStatementMeta {
                id: record.id.clone(),
                sha256: record.sha256.clone(),
                filename: record.filename.clone(),
                source_package: record.source_package.clone(),
                page_count: record.page_count,
                received_at: record.received_at.clone(),
            },
            true,
        ));
    }
    let existing = tx.query_row(
        &format!("SELECT {STMT_META_COLS} FROM money_statements WHERE sha256 = ?1 LIMIT 1"),
        params![record.sha256],
        map_statement_meta,
    )?;
    tx.commit()?;
    Ok((existing, false))
}

pub fn list_statements(conn: &Connection, limit: i64) -> Result<Vec<MoneyStatementMeta>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {STMT_META_COLS} FROM money_statements
         WHERE deleted_at IS NULL
         ORDER BY received_at DESC, id ASC
         LIMIT ?1"
    ))?;
    let rows = stmt.query_map(params![limit], map_statement_meta)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn get_statement(conn: &Connection, id: &str) -> Result<Option<MoneyStatement>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {STMT_DETAIL_COLS} FROM money_statements
         WHERE id = ?1 AND deleted_at IS NULL
         LIMIT 1"
    ))?;
    stmt.query_row(params![id], map_statement)
        .optional()
        .map_err(AppError::from)
}

pub fn list_transactions(
    conn: &Connection,
    from: Option<&str>,
    to: Option<&str>,
    limit: i64,
) -> Result<Vec<MoneyTransactionView>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT t.id, t.occurred_at, t.amount_satang, t.balance_satang,
                t.description, t.counterparty, t.kind, t.account
         FROM money_transactions t
         JOIN money_statements s ON s.id = t.statement_id
         WHERE t.deleted_at IS NULL
           AND s.deleted_at IS NULL
           AND (?1 IS NULL OR substr(t.occurred_at, 1, 10) >= ?1)
           AND (?2 IS NULL OR substr(t.occurred_at, 1, 10) <= ?2)
         ORDER BY t.occurred_at DESC, t.id ASC
         LIMIT ?3",
    )?;
    let rows = stmt.query_map(params![from, to, limit], |r| {
        let acct: String = r.get(7)?;
        Ok(MoneyTransactionView {
            id: r.get(0)?,
            occurred_at: r.get(1)?,
            amount_satang: r.get(2)?,
            balance_satang: r.get(3)?,
            description: r.get(4)?,
            counterparty: r.get(5)?,
            kind: r.get(6)?,
            account_tail: account_tail(&acct),
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
