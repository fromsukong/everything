use crate::error::AppError;
use chrono::{Duration, NaiveDate};
use everything_domain::{BlockPerson, BlockRepeatRule, PlanBlockSeries};
use rusqlite::{Connection, params};
use std::collections::{HashMap, HashSet};

const BLOCK_LOOKBACK_DAYS: i64 = 365;

fn load_people(conn: &Connection) -> Result<HashMap<String, Vec<BlockPerson>>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT bp.block_id, bp.contact_id, c.display_name
         FROM plan_block_people bp
         INNER JOIN contacts c ON c.id = bp.contact_id AND c.deleted_at IS NULL
         WHERE bp.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, bp.contact_id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            BlockPerson {
                contact_id: r.get(1)?,
                name: r.get(2)?,
            },
        ))
    })?;
    let mut map: HashMap<String, Vec<BlockPerson>> = HashMap::new();
    for row in rows {
        let (block_id, person) = row?;
        map.entry(block_id).or_default().push(person);
    }
    Ok(map)
}

fn load_skips(
    conn: &Connection,
    from_date: &str,
    to_date: &str,
) -> Result<HashMap<String, HashSet<String>>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT block_id, date FROM plan_block_skips WHERE date >= ?1 AND date <= ?2",
    )?;
    let rows = stmt.query_map(params![from_date, to_date], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?))
    })?;
    let mut map: HashMap<String, HashSet<String>> = HashMap::new();
    for row in rows {
        let (block_id, date) = row?;
        map.entry(block_id).or_default().insert(date);
    }
    Ok(map)
}

/// Loads block series including soft-removed repeating blocks and their live people.
pub fn load_block_series(
    conn: &Connection,
    today: NaiveDate,
) -> Result<Vec<PlanBlockSeries>, AppError> {
    let mut people = load_people(conn)?;
    let lookback = today
        .checked_sub_signed(Duration::days(BLOCK_LOOKBACK_DAYS))
        .unwrap_or(today);
    let scan_from = lookback
        .checked_sub_signed(Duration::days(1))
        .unwrap_or(lookback);
    let mut skips = load_skips(
        conn,
        &scan_from.format("%Y-%m-%d").to_string(),
        &today.format("%Y-%m-%d").to_string(),
    )?;
    let mut stmt = conn.prepare_cached(
        "SELECT id, title, task_id, para_item_id, start_iso, end_iso, repeat_rule, repeat_until, rev, deleted_at
         FROM plan_blocks
         WHERE deleted_at IS NULL OR repeat_rule IS NOT NULL
         ORDER BY start_iso ASC, id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, Option<String>>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, String>(4)?,
            r.get::<_, String>(5)?,
            r.get::<_, Option<String>>(6)?,
            r.get::<_, Option<String>>(7)?,
            r.get::<_, i64>(8)?,
            r.get::<_, Option<String>>(9)?,
        ))
    })?;
    let mut out = Vec::new();
    for row in rows {
        let (
            id,
            title,
            task_id,
            para_item_id,
            start_iso,
            end_iso,
            repeat_raw,
            repeat_until,
            rev,
            removed_at,
        ) = row?;
        let repeat = match repeat_raw.as_deref() {
            Some(raw) => Some(
                BlockRepeatRule::parse_str(raw)
                    .ok_or_else(|| AppError::Internal("invalid block repeat rule".to_string()))?,
            ),
            None => None,
        };
        let skipped_dates = if repeat.is_some() {
            skips.remove(&id).unwrap_or_default()
        } else {
            HashSet::new()
        };
        out.push(PlanBlockSeries {
            id: id.clone(),
            title,
            task_id,
            para_item_id,
            start_iso,
            end_iso,
            repeat,
            repeat_until,
            rev,
            skipped_dates,
            people: people.remove(&id).unwrap_or_default(),
            place: None,
            removed_at,
        });
    }
    Ok(out)
}
