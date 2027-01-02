use crate::error::AppError;
use crate::features::blocks::service::list_blocks;
use crate::features::calendar::device_dto::DeviceCalendarDto;
use crate::features::calendar::device_service::list_device_calendar_events;
use crate::features::timeline::repo::{self, SignalRow};
use crate::state::AppState;
use chrono::{DateTime, Days, NaiveDate, NaiveTime, TimeZone, Utc};
use everything_domain::{
    ActivityRecord, PlannedItem, PlannedSource, Signal, TimelineBlock, TimelineCategory,
    TimelineInput, bkk_offset, derive_timeline, format_bkk_iso, parse_iso_date,
};
use serde::Serialize;
use std::collections::HashSet;
use std::fmt;

const HOUR_MS: i64 = 3_600_000;
/// How far around the day events are read, to know what was already open.
const LOOKBACK_MS: i64 = 12 * HOUR_MS;
const LOOKAHEAD_MS: i64 = 4 * HOUR_MS;
/// Far above a real day; bounds the work of one request.
const MAX_EVENTS: i64 = 60_000;
/// Android's `CAL_ACCESS_CONTRIBUTOR`: the lowest level that can write events.
const WRITABLE_ACCESS: i64 = 500;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TimelineBlockView {
    pub start_iso: String,
    pub end_iso: String,
    pub label: String,
    pub category: TimelineCategory,
    pub likely: bool,
    pub evidence: Vec<String>,
}

impl fmt::Debug for TimelineBlockView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TimelineBlockView")
            .field("start_iso", &self.start_iso)
            .field("end_iso", &self.end_iso)
            .finish_non_exhaustive()
    }
}

fn instant_ms(raw: &str) -> Option<i64> {
    DateTime::parse_from_rfc3339(raw.trim())
        .ok()
        .map(|t| t.timestamp_millis())
}

fn iso(ms: i64) -> Result<String, AppError> {
    let instant = Utc
        .timestamp_millis_opt(ms)
        .single()
        .ok_or_else(|| AppError::Internal("timeline instant out of range".to_string()))?;
    format_bkk_iso(instant.fixed_offset()).map_err(AppError::Internal)
}

fn bkk_midnight_ms(date: NaiveDate) -> Result<i64, AppError> {
    bkk_offset()
        .map_err(AppError::Internal)?
        .from_local_datetime(&date.and_time(NaiveTime::MIN))
        .single()
        .map(|t| t.timestamp_millis())
        .ok_or_else(|| AppError::BadRequest("date out of range".to_string()))
}

fn record(row: SignalRow) -> Option<ActivityRecord> {
    let data = serde_json::from_str(&row.data_json).ok()?;
    Some(ActivityRecord {
        signal: Signal::from_data(&row.kind, &data)?,
        device_id: row.device_id,
        at_ms: row.at_ms,
    })
}

fn planned_item(
    title: String,
    start_iso: &str,
    end_iso: &str,
    source: PlannedSource,
) -> Option<PlannedItem> {
    if title.trim().is_empty() {
        return None;
    }
    Some(PlannedItem {
        start_ms: instant_ms(start_iso)?,
        end_ms: instant_ms(end_iso)?,
        title,
        source,
    })
}

/// The calendars whose events are the owner's own plan: those marked key or given to
/// a space, or with none marked, those they can write to. A holiday feed or a
/// colleague's calendar says nothing about what the owner did.
fn own_calendars(calendars: &[DeviceCalendarDto]) -> HashSet<&str> {
    let marked = |c: &DeviceCalendarDto| c.is_key || c.space_id.is_some();
    let any_marked = calendars.iter().any(marked);
    calendars
        .iter()
        .filter(|c| {
            if any_marked {
                marked(c)
            } else {
                c.access_level >= WRITABLE_ACCESS
            }
        })
        .map(|c| c.key.as_str())
        .collect()
}

/// Time blocks and timed phone events; all-day events say nothing about an hour.
async fn planned_items(state: &AppState, date: &str) -> Result<Vec<PlannedItem>, AppError> {
    let blocks = list_blocks(state, date, date).await?;
    let (calendars, events) = list_device_calendar_events(state, date, date).await?;
    let own = own_calendars(&calendars);
    let from_blocks = blocks
        .into_iter()
        .filter_map(|b| planned_item(b.title, &b.start_iso, &b.end_iso, PlannedSource::Block));
    let from_events = events
        .into_iter()
        .filter(|e| !e.all_day && own.contains(e.calendar_key.as_str()))
        .filter_map(|e| {
            let source = PlannedSource::CalendarEvent;
            planned_item(e.title, &e.start_iso, &e.end_iso, source)
        });
    Ok(from_blocks.chain(from_events).collect())
}

/// What the caller may read besides activity itself.
#[derive(Debug, Clone, Copy)]
pub struct Sources {
    pub plan: bool,
    pub sleep: bool,
}

/// What happened on a Bangkok date, up to now.
pub async fn day_timeline(
    state: &AppState,
    raw_date: &str,
    sources: Sources,
) -> Result<Vec<TimelineBlockView>, AppError> {
    let date = parse_iso_date(raw_date).map_err(AppError::BadRequest)?;
    let day_start_ms = bkk_midnight_ms(date)?;
    let now_ms = Utc::now().timestamp_millis();
    if day_start_ms >= now_ms {
        return Ok(Vec::new());
    }
    let (Some(sleep_from), Some(sleep_before)) = (
        date.checked_sub_days(Days::new(2)),
        date.checked_add_days(Days::new(3)),
    ) else {
        return Err(AppError::BadRequest("date out of range".to_string()));
    };
    let (sleep_from, sleep_before) = (sleep_from.to_string(), sleep_before.to_string());
    let from_ms = day_start_ms - LOOKBACK_MS;
    let to_ms = day_start_ms + 24 * HOUR_MS + LOOKAHEAD_MS;
    let (rows, sleep) = state
        .read(move |conn| {
            let rows = repo::list_signal_rows(conn, from_ms, to_ms, MAX_EVENTS)?;
            let sleep = if sources.sleep {
                repo::list_sleep_bounds(conn, &sleep_from, &sleep_before)?
            } else {
                Vec::new()
            };
            Ok((rows, sleep))
        })
        .await?;
    let planned = if sources.plan {
        planned_items(state, &date.to_string()).await?
    } else {
        Vec::new()
    };
    let input = TimelineInput {
        day_start_ms,
        now_ms,
        records: rows.into_iter().filter_map(record).collect(),
        sleep: sleep
            .iter()
            .filter_map(|(start, end)| Some((instant_ms(start)?, instant_ms(end)?)))
            .collect(),
        planned,
    };
    derive_timeline(&input)
        .into_iter()
        .map(view)
        .collect::<Result<Vec<_>, _>>()
}

fn view(block: TimelineBlock) -> Result<TimelineBlockView, AppError> {
    Ok(TimelineBlockView {
        start_iso: iso(block.start_ms)?,
        end_iso: iso(block.end_ms)?,
        label: block.label,
        category: block.category,
        likely: block.likely,
        evidence: block.evidence,
    })
}
