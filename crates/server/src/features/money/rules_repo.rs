use crate::error::AppError;
use everything_domain::TxTreatment;
use rusqlite::{Connection, OptionalExtension, params};

pub fn is_active_project(conn: &Connection, id: &str) -> Result<bool, AppError> {
    let found: Option<i64> = conn
        .query_row(
            "SELECT 1 FROM para_items
             WHERE id = ?1 AND deleted_at IS NULL AND type = 'project' AND status = 'active'
             LIMIT 1",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    Ok(found.is_some())
}

pub fn transaction_exists(conn: &Connection, tx_id: &str) -> Result<bool, AppError> {
    let found: Option<i64> = if let Some(notif_id) = tx_id.strip_prefix("notif:") {
        conn.query_row(
            "SELECT 1 FROM money_notifications WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![notif_id],
            |r| r.get(0),
        )
        .optional()?
    } else {
        conn.query_row(
            "SELECT 1 FROM money_transactions t
             JOIN money_statements s ON s.id = t.statement_id
             WHERE t.id = ?1 AND t.deleted_at IS NULL AND s.deleted_at IS NULL
             LIMIT 1",
            params![tx_id],
            |r| r.get(0),
        )
        .optional()?
    };
    Ok(found.is_some())
}

pub fn set_budget(
    conn: &Connection,
    space: &str,
    amount_satang: i64,
    now_iso: &str,
) -> Result<(), AppError> {
    if amount_satang == 0 {
        conn.execute("DELETE FROM money_budgets WHERE space = ?1", params![space])?;
    } else {
        conn.execute(
            "INSERT INTO money_budgets (space, amount_satang, updated_at)
             VALUES (?1, ?2, ?3)
             ON CONFLICT (space) DO UPDATE SET
               amount_satang = excluded.amount_satang,
               updated_at = excluded.updated_at",
            params![space, amount_satang, now_iso],
        )?;
    }
    Ok(())
}

pub fn set_payee_rule(
    conn: &Connection,
    payee_norm: &str,
    space: Option<&str>,
    treatment: TxTreatment,
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO money_payee_rules (payee_norm, space, treatment, updated_at)
         VALUES (?1, ?2, ?3, ?4)
         ON CONFLICT (payee_norm) DO UPDATE SET
           space = excluded.space,
           treatment = excluded.treatment,
           updated_at = excluded.updated_at",
        params![payee_norm, space, treatment.as_str(), now_iso],
    )?;
    Ok(())
}

pub fn set_tx_override(
    conn: &Connection,
    tx_id: &str,
    space: Option<&str>,
    treatment: Option<TxTreatment>,
    now_iso: &str,
) -> Result<(), AppError> {
    if space.is_none() && treatment.is_none() {
        conn.execute(
            "DELETE FROM money_tx_overrides WHERE tx_id = ?1",
            params![tx_id],
        )?;
    } else {
        conn.execute(
            "INSERT INTO money_tx_overrides (tx_id, space, treatment, updated_at)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT (tx_id) DO UPDATE SET
               space = excluded.space,
               treatment = excluded.treatment,
               updated_at = excluded.updated_at",
            params![tx_id, space, treatment.map(TxTreatment::as_str), now_iso],
        )?;
    }
    Ok(())
}
