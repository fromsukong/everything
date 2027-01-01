use crate::error::AppError;
use everything_domain::{IngestBatchResponse, IngestEvent, IngestKind, local_day_bkk};
use rusqlite::{Connection, params};

fn kind_str(kind: IngestKind) -> &'static str {
    match kind {
        IngestKind::LinuxActivity => "linux_activity",
        IngestKind::AiUsage => "ai_usage",
        IngestKind::HealthSleep => "health_sleep",
        IngestKind::PhoneUsage => "phone_usage",
        IngestKind::BankNotification => "bank_notification",
        IngestKind::BankSlip => "bank_slip",
        IngestKind::GitCommit => "git_commit",
    }
}

pub fn parse_duration_sec(payload: &serde_json::Value) -> Result<Option<i64>, AppError> {
    let Some(value) = payload.get("durationSec") else {
        return Ok(None);
    };
    if value.is_null() {
        return Ok(None);
    }
    let Some(sec) = value.as_i64() else {
        return Err(AppError::BadRequest(
            "payload.durationSec must be a non-negative integer".to_string(),
        ));
    };
    if sec < 0 {
        return Err(AppError::BadRequest(
            "payload.durationSec must be non-negative".to_string(),
        ));
    }
    Ok(Some(sec))
}

/// Single atomic SQLite transaction:
/// `INSERT OR IGNORE` raw events keyed by `(device_id, idempotency_key)` AND bump
/// `telemetry_daily_rollup` ONLY for accepted rows, bucketed by Asia/Bangkok (UTC+7) day.
pub fn ingest_atomic(
    conn: &mut Connection,
    events: &[IngestEvent],
    received_at: &str,
) -> Result<IngestBatchResponse, AppError> {
    let tx = conn.transaction()?;
    let mut accepted = Vec::new();
    let mut duplicates = Vec::new();

    {
        let mut insert_event = tx.prepare_cached(
            "INSERT OR IGNORE INTO ingest_events
              (device_id, idempotency_key, kind, occurred_at, payload_json, received_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
        )?;
        let mut bump_events = tx.prepare_cached(
            "INSERT INTO telemetry_daily_rollup (day, kind, metric, value_int, samples, updated_at)
             VALUES (?1, ?2, 'events', 1, 1, ?3)
             ON CONFLICT(day, kind, metric) DO UPDATE SET
               value_int = telemetry_daily_rollup.value_int + 1,
               samples = telemetry_daily_rollup.samples + 1,
               updated_at = excluded.updated_at",
        )?;
        let mut bump_duration = tx.prepare_cached(
            "INSERT INTO telemetry_daily_rollup (day, kind, metric, value_int, samples, updated_at)
             VALUES (?1, ?2, 'duration_sec', ?3, 1, ?4)
             ON CONFLICT(day, kind, metric) DO UPDATE SET
               value_int = telemetry_daily_rollup.value_int + excluded.value_int,
               samples = telemetry_daily_rollup.samples + 1,
               updated_at = excluded.updated_at",
        )?;

        for event in events {
            let day = local_day_bkk(&event.occurred_at)
                .map_err(|err| AppError::BadRequest(format!("invalid occurredAt: {err}")))?;
            let duration = parse_duration_sec(&event.payload)?;
            let kind = kind_str(event.kind);
            let payload_json = serde_json::to_string(&event.payload)
                .map_err(|err| AppError::Internal(format!("serialize payload failed: {err}")))?;

            let changes = insert_event.execute(params![
                event.device_id,
                event.idempotency_key,
                kind,
                event.occurred_at,
                payload_json,
                received_at,
            ])?;

            if changes > 0 {
                bump_events.execute(params![day, kind, received_at])?;
                if let Some(duration_sec) = duration {
                    bump_duration.execute(params![day, kind, duration_sec, received_at])?;
                }
                accepted.push(event.idempotency_key.clone());
            } else {
                duplicates.push(event.idempotency_key.clone());
            }
        }
    }

    tx.commit()?;
    Ok(IngestBatchResponse {
        accepted,
        duplicates,
    })
}
