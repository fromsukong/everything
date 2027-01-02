use crate::error::AppError;
use everything_domain::{BlockRepeatRule, PlanBlock, PlanBlockSeries};
use rusqlite::types::Type;
use rusqlite::{Connection, OptionalExtension, Row, TransactionBehavior, params};
use std::collections::{HashMap, HashSet};

pub(super) const BLOCK_COLS: &str =
    "id, title, task_id, para_item_id, start_iso, end_iso, repeat_rule, rev, updated_at";

#[derive(Debug)]
pub enum SkipOutcome {
    Skipped,
    NotFound,
    NotRepeating,
}

fn parse_repeat(raw: &str, col: usize) -> Result<BlockRepeatRule, rusqlite::Error> {
    BlockRepeatRule::parse_str(raw).ok_or_else(|| {
        rusqlite::Error::FromSqlConversionFailure(
            col,
            Type::Text,
            Box::new(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                format!("invalid block repeat rule: {raw}"),
            )),
        )
    })
}

pub(super) fn map_block_row(r: &Row<'_>) -> Result<PlanBlock, rusqlite::Error> {
    let repeat_raw: Option<String> = r.get(6)?;
    let repeat = repeat_raw
        .as_deref()
        .map(|s| parse_repeat(s, 6))
        .transpose()?;
    Ok(PlanBlock {
        id: r.get(0)?,
        title: r.get(1)?,
        task_id: r.get(2)?,
        para_item_id: r.get(3)?,
        start_iso: r.get(4)?,
        end_iso: r.get(5)?,
        repeat,
        rev: r.get(7)?,
        updated_at: r.get(8)?,
    })
}

pub(super) fn ensure_refs_exist(
    conn: &Connection,
    task_id: Option<&str>,
    para_item_id: Option<&str>,
) -> Result<(), AppError> {
    if let Some(tid) = task_id {
        let exists = conn
            .query_row(
                "SELECT 1 FROM tasks WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
                params![tid],
                |r| r.get::<_, i64>(0),
            )
            .optional()?;
        if exists.is_none() {
            return Err(AppError::BadRequest("taskId does not exist".to_string()));
        }
    }
    if let Some(pid) = para_item_id {
        let exists = conn
            .query_row(
                "SELECT 1 FROM para_items WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
                params![pid],
                |r| r.get::<_, i64>(0),
            )
            .optional()?;
        if exists.is_none() {
            return Err(AppError::BadRequest(
                "paraItemId does not exist".to_string(),
            ));
        }
    }
    Ok(())
}

pub fn list_series(
    conn: &Connection,
    range_start_bound: &str,
    range_end_bound: &str,
    skip_from: &str,
    skip_to: &str,
) -> Result<Vec<PlanBlockSeries>, AppError> {
    let mut skip_map: HashMap<String, HashSet<String>> = HashMap::new();
    let mut skip_stmt = conn.prepare_cached(
        "SELECT block_id, date FROM plan_block_skips WHERE date >= ?1 AND date <= ?2",
    )?;
    let skip_rows = skip_stmt.query_map(params![skip_from, skip_to], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?))
    })?;
    for row in skip_rows {
        let (block_id, date) = row?;
        skip_map.entry(block_id).or_default().insert(date);
    }

    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {BLOCK_COLS} FROM plan_blocks
         WHERE deleted_at IS NULL
           AND ((repeat_rule IS NOT NULL AND start_iso < ?2)
             OR (repeat_rule IS NULL AND end_iso > ?1 AND start_iso < ?2))
         ORDER BY start_iso ASC, id ASC"
    ))?;
    let rows = stmt
        .query_map(params![range_start_bound, range_end_bound], map_block_row)?
        .collect::<Result<Vec<_>, _>>()?;
    Ok(rows
        .into_iter()
        .map(|b| {
            let skipped_dates = if b.repeat.is_some() {
                skip_map.remove(&b.id).unwrap_or_default()
            } else {
                HashSet::new()
            };
            PlanBlockSeries {
                id: b.id,
                title: b.title,
                task_id: b.task_id,
                para_item_id: b.para_item_id,
                start_iso: b.start_iso,
                end_iso: b.end_iso,
                repeat: b.repeat,
                rev: b.rev,
                skipped_dates,
            }
        })
        .collect())
}

pub fn insert_or_get(
    conn: &mut Connection,
    block: &PlanBlock,
) -> Result<(PlanBlock, bool), AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    if let Some(existing) = tx
        .query_row(
            &format!("SELECT {BLOCK_COLS} FROM plan_blocks WHERE id = ?1 LIMIT 1"),
            params![block.id],
            map_block_row,
        )
        .optional()?
    {
        tx.commit()?;
        return Ok((existing, false));
    }
    ensure_refs_exist(&tx, block.task_id.as_deref(), block.para_item_id.as_deref())?;
    tx.execute(
        "INSERT INTO plan_blocks (
            id, title, task_id, para_item_id, start_iso, end_iso, repeat_rule, rev, updated_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, 0, ?8)",
        params![
            block.id,
            block.title,
            block.task_id,
            block.para_item_id,
            block.start_iso,
            block.end_iso,
            block.repeat.map(BlockRepeatRule::as_str),
            block.updated_at,
        ],
    )?;
    tx.commit()?;
    Ok((block.clone(), true))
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
