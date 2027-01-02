use crate::error::AppError;
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};

#[derive(Debug)]
pub enum SkipOutcome {
    Skipped,
    NotFound,
    NotRepeating,
}

pub fn add_skip(
    conn: &mut Connection,
    id: &str,
    date: &str,
    now_iso: &str,
) -> Result<SkipOutcome, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let row: Option<Option<String>> = tx
        .query_row(
            "SELECT repeat_rule FROM plan_blocks WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    let Some(repeat_rule) = row else {
        tx.commit()?;
        return Ok(SkipOutcome::NotFound);
    };
    if repeat_rule.is_none() {
        tx.commit()?;
        return Ok(SkipOutcome::NotRepeating);
    }
    tx.execute(
        "INSERT OR IGNORE INTO plan_block_skips (block_id, date, created_at) VALUES (?1, ?2, ?3)",
        params![id, date, now_iso],
    )?;
    tx.commit()?;
    Ok(SkipOutcome::Skipped)
}
