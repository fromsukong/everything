use crate::error::AppError;
use everything_domain::BodyMetric;
use rusqlite::{Connection, ErrorCode, OptionalExtension, Row, params};

const METRIC_COLS: &str = "id, device_id, metric, value_num, unit, measured_at, source";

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

fn map_metric_constraint(err: rusqlite::Error) -> AppError {
    if let rusqlite::Error::SqliteFailure(sqlite_err, _) = &err
        && sqlite_err.code == ErrorCode::ConstraintViolation
    {
        return AppError::Conflict("weight measurement conflicts with existing record".to_string());
    }
    AppError::Db(err)
}

pub fn list_weight(conn: &Connection, limit: i64) -> Result<Vec<BodyMetric>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {METRIC_COLS} FROM body_metrics
         WHERE metric = 'weight_kg' AND deleted_at IS NULL
         ORDER BY measured_at DESC, rowid DESC
         LIMIT ?1"
    ))?;
    let rows = stmt.query_map(params![limit], map_metric)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert_weight(
    conn: &mut Connection,
    metric: &BodyMetric,
    external_id: Option<&str>,
) -> Result<(BodyMetric, bool), AppError> {
    let tx = conn.transaction()?;
    let existing_id: Option<String> = match external_id {
        Some(ext_id) => tx
            .query_row(
                "SELECT id FROM body_metrics WHERE device_id = ?1 AND external_id = ?2",
                params![metric.device_id, ext_id],
                |r| r.get(0),
            )
            .optional()?,
        None => tx
            .query_row(
                "SELECT id FROM body_metrics WHERE device_id = ?1 AND metric = ?2 AND measured_at = ?3
                 ORDER BY external_id IS NULL DESC, deleted_at IS NULL DESC, rowid DESC LIMIT 1",
                params![metric.device_id, metric.metric, metric.measured_at],
                |r| r.get(0),
            )
            .optional()?,
    };
    let (id, created) = match existing_id {
        Some(id) => {
            tx.execute(
                "UPDATE body_metrics
                 SET value_num = ?1, unit = ?2, measured_at = ?3, source = ?4, deleted_at = NULL
                 WHERE id = ?5",
                params![
                    metric.value_num,
                    metric.unit,
                    metric.measured_at,
                    metric.source,
                    id,
                ],
            )
            .map_err(map_metric_constraint)?;
            (id, false)
        }
        None => {
            tx.execute(
                "INSERT INTO body_metrics (
                    id, device_id, metric, value_num, unit, measured_at, source, external_id, deleted_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, NULL)",
                params![
                    metric.id,
                    metric.device_id,
                    metric.metric,
                    metric.value_num,
                    metric.unit,
                    metric.measured_at,
                    metric.source,
                    external_id,
                ],
            )
            .map_err(map_metric_constraint)?;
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

pub fn soft_delete_weight(
    conn: &mut Connection,
    device_id: &str,
    external_id: Option<&str>,
    id: Option<&str>,
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "UPDATE body_metrics SET deleted_at = ?1
         WHERE device_id = ?2 AND (external_id = ?3 OR id = ?4)
           AND metric = 'weight_kg' AND deleted_at IS NULL",
        params![now_iso, device_id, external_id, id],
    )?;
    Ok(())
}
