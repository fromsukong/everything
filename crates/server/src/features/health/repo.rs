use crate::error::AppError;
use everything_domain::{BodyMetric, SleepNight};
use rusqlite::{Connection, OptionalExtension, Row, params};

const SLEEP_COLS: &str = "id, device_id, sleep_date, start_iso, end_iso, \
    duration_minutes, deep_minutes, rem_minutes, source, updated_at";
const METRIC_COLS: &str = "id, device_id, metric, value_num, unit, measured_at, source";

fn map_sleep(r: &Row<'_>) -> Result<SleepNight, rusqlite::Error> {
    Ok(SleepNight {
        id: r.get(0)?,
        device_id: r.get(1)?,
        sleep_date: r.get(2)?,
        start_iso: r.get(3)?,
        end_iso: r.get(4)?,
        duration_minutes: r.get(5)?,
        deep_minutes: r.get(6)?,
        rem_minutes: r.get(7)?,
        source: r.get(8)?,
        updated_at: r.get(9)?,
    })
}

fn map_metric(r: &Row<'_>) -> Result<BodyMetric, rusqlite::Error> {
    Ok(BodyMetric {
        id: r.get(0)?,
        device_id: r.get(1)?,
        metric: r.get(2)?,
        value_num: r.get(3)?,
        unit: r.get(4)?,
        measured_at: r.get(5)?,
        source: r.get(6)?,
    })
}

pub fn list_sleep(conn: &Connection, limit: i64) -> Result<Vec<SleepNight>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {SLEEP_COLS} FROM sleep_nights
         ORDER BY sleep_date DESC, updated_at DESC
         LIMIT ?1"
    ))?;
    let rows = stmt.query_map(params![limit], map_sleep)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_sleep(
    conn: &mut Connection,
    night: &SleepNight,
) -> Result<(SleepNight, bool), AppError> {
    let tx = conn.transaction()?;
    let existing_id: Option<String> = tx
        .query_row(
            "SELECT id FROM sleep_nights WHERE device_id = ?1 AND sleep_date = ?2",
            params![night.device_id, night.sleep_date],
            |r| r.get(0),
        )
        .optional()?;
    let (id, created) = match existing_id {
        Some(id) => {
            tx.execute(
                "UPDATE sleep_nights
                 SET start_iso = ?1, end_iso = ?2, duration_minutes = ?3,
                     deep_minutes = ?4, rem_minutes = ?5, source = ?6, updated_at = ?7
                 WHERE id = ?8",
                params![
                    night.start_iso,
                    night.end_iso,
                    night.duration_minutes,
                    night.deep_minutes,
                    night.rem_minutes,
                    night.source,
                    night.updated_at,
                    id,
                ],
            )?;
            (id, false)
        }
        None => {
            tx.execute(
                "INSERT INTO sleep_nights (
                    id, device_id, sleep_date, start_iso, end_iso,
                    duration_minutes, deep_minutes, rem_minutes, source, updated_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
                params![
                    night.id,
                    night.device_id,
                    night.sleep_date,
                    night.start_iso,
                    night.end_iso,
                    night.duration_minutes,
                    night.deep_minutes,
                    night.rem_minutes,
                    night.source,
                    night.updated_at,
                ],
            )?;
            (night.id.clone(), true)
        }
    };
    let saved = tx.query_row(
        &format!("SELECT {SLEEP_COLS} FROM sleep_nights WHERE id = ?1"),
        params![id],
        map_sleep,
    )?;
    tx.commit()?;
    Ok((saved, created))
}

pub fn list_weight(conn: &Connection, limit: i64) -> Result<Vec<BodyMetric>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {METRIC_COLS} FROM body_metrics
         WHERE metric = 'weight_kg'
         ORDER BY measured_at DESC
         LIMIT ?1"
    ))?;
    let rows = stmt.query_map(params![limit], map_metric)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_weight(
    conn: &mut Connection,
    metric: &BodyMetric,
) -> Result<(BodyMetric, bool), AppError> {
    let tx = conn.transaction()?;
    let existing_id: Option<String> = tx
        .query_row(
            "SELECT id FROM body_metrics WHERE device_id = ?1 AND metric = ?2 AND measured_at = ?3",
            params![metric.device_id, metric.metric, metric.measured_at],
            |r| r.get(0),
        )
        .optional()?;
    let (id, created) = match existing_id {
        Some(id) => {
            tx.execute(
                "UPDATE body_metrics SET value_num = ?1, unit = ?2, source = ?3 WHERE id = ?4",
                params![metric.value_num, metric.unit, metric.source, id],
            )?;
            (id, false)
        }
        None => {
            tx.execute(
                "INSERT INTO body_metrics (id, device_id, metric, value_num, unit, measured_at, source)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                params![
                    metric.id,
                    metric.device_id,
                    metric.metric,
                    metric.value_num,
                    metric.unit,
                    metric.measured_at,
                    metric.source,
                ],
            )?;
            (metric.id.clone(), true)
        }
    };
    let saved = tx.query_row(
        &format!("SELECT {METRIC_COLS} FROM body_metrics WHERE id = ?1"),
        params![id],
        map_metric,
    )?;
    tx.commit()?;
    Ok((saved, created))
}
