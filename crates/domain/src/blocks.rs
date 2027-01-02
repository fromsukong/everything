use chrono::{DateTime, Datelike, Duration, FixedOffset, NaiveDate, NaiveDateTime, Weekday};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;

pub const BKK_OFFSET_SECS: i32 = 7 * 3600;
pub const MAX_BLOCK_RANGE_DAYS: i64 = 62;
pub const MAX_BLOCK_DURATION_SECS: i64 = 24 * 3600;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum BlockRepeatRule {
    Daily,
    Weekdays,
    Weekly,
}

impl BlockRepeatRule {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Daily => "daily",
            Self::Weekdays => "weekdays",
            Self::Weekly => "weekly",
        }
    }

    pub fn parse_str(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "daily" => Some(Self::Daily),
            "weekdays" => Some(Self::Weekdays),
            "weekly" => Some(Self::Weekly),
            _ => None,
        }
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct BlockPerson {
    pub contact_id: String,
    pub name: String,
}

impl std::fmt::Debug for BlockPerson {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("BlockPerson")
            .field("contact_id", &self.contact_id)
            .field("name", &"<redacted>")
            .finish()
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BlockPlace {
    pub id: String,
    pub name: String,
    pub maps_url: Option<String>,
    pub lat: Option<f64>,
    pub lng: Option<f64>,
}

impl std::fmt::Debug for BlockPlace {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("BlockPlace")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("maps_url", &self.maps_url.as_ref().map(|_| "<redacted>"))
            .field("lat", &self.lat.as_ref().map(|_| "<redacted>"))
            .field("lng", &self.lng.as_ref().map(|_| "<redacted>"))
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct PlanBlockOccurrence {
    pub id: String,
    pub title: String,
    pub task_id: Option<String>,
    pub para_item_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub repeat: Option<BlockRepeatRule>,
    #[serde(default)]
    pub repeat_until: Option<String>,
    pub date: String,
    pub rev: i64,
    pub series_start_iso: String,
    pub people: Vec<BlockPerson>,
    #[serde(default)]
    pub place: Option<BlockPlace>,
}

#[derive(Debug, Clone)]
pub struct PlanBlockSeries {
    pub id: String,
    pub title: String,
    pub task_id: Option<String>,
    pub para_item_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub repeat: Option<BlockRepeatRule>,
    pub repeat_until: Option<String>,
    pub rev: i64,
    pub skipped_dates: HashSet<String>,
    pub people: Vec<BlockPerson>,
    pub place: Option<BlockPlace>,
    pub removed_at: Option<String>,
}

pub fn bkk_offset() -> Result<FixedOffset, String> {
    FixedOffset::east_opt(BKK_OFFSET_SECS).ok_or_else(|| "invalid UTC+7 offset".to_string())
}

/// Formats an instant in `Asia/Bangkok` (`+07:00`) as `YYYY-MM-DDTHH:MM:SS+07:00`.
pub fn format_bkk_iso(dt: DateTime<FixedOffset>) -> Result<String, String> {
    let bkk = bkk_offset()?;
    Ok(dt
        .with_timezone(&bkk)
        .format("%Y-%m-%dT%H:%M:%S+07:00")
        .to_string())
}

/// Parses any RFC3339 timestamp and normalizes it to `YYYY-MM-DDTHH:MM:SS+07:00`.
pub fn normalize_bkk_iso(raw: &str) -> Result<String, String> {
    let dt = DateTime::parse_from_rfc3339(raw.trim())
        .map_err(|_| "timestamp must be valid RFC3339".to_string())?;
    format_bkk_iso(dt)
}

/// Normalizes a `(start, end)` pair to Bangkok `+07:00` seconds and checks duration bounds.
pub fn normalize_block_bounds(start_raw: &str, end_raw: &str) -> Result<(String, String), String> {
    let start_dt = DateTime::parse_from_rfc3339(start_raw.trim())
        .map_err(|_| "startIso must be valid RFC3339".to_string())?;
    let end_dt = DateTime::parse_from_rfc3339(end_raw.trim())
        .map_err(|_| "endIso must be valid RFC3339".to_string())?;
    if end_dt <= start_dt {
        return Err("endIso must be after startIso".to_string());
    }
    if end_dt.signed_duration_since(start_dt) > Duration::seconds(MAX_BLOCK_DURATION_SECS) {
        return Err("block duration must be at most 24 hours".to_string());
    }
    let start_iso = format_bkk_iso(start_dt)?;
    let end_iso = format_bkk_iso(end_dt)?;
    if end_iso <= start_iso {
        return Err("endIso must be after startIso".to_string());
    }
    let norm_start = DateTime::parse_from_rfc3339(&start_iso)
        .map_err(|_| "invalid normalized startIso".to_string())?;
    let norm_end = DateTime::parse_from_rfc3339(&end_iso)
        .map_err(|_| "invalid normalized endIso".to_string())?;
    if norm_end.signed_duration_since(norm_start) > Duration::seconds(MAX_BLOCK_DURATION_SECS) {
        return Err("block duration must be at most 24 hours".to_string());
    }
    Ok((start_iso, end_iso))
}

fn day_start_bkk(date: NaiveDate) -> Result<DateTime<FixedOffset>, String> {
    let bkk = bkk_offset()?;
    let naive = date
        .and_hms_opt(0, 0, 0)
        .ok_or_else(|| "invalid midnight time".to_string())?;
    bkk.from_local_datetime(&naive)
        .single()
        .ok_or_else(|| "invalid Bangkok midnight instant".to_string())
}

use chrono::TimeZone;

fn rule_matches(rule: BlockRepeatRule, first_date: NaiveDate, candidate: NaiveDate) -> bool {
    if candidate < first_date {
        return false;
    }
    match rule {
        BlockRepeatRule::Daily => true,
        BlockRepeatRule::Weekdays => !matches!(candidate.weekday(), Weekday::Sat | Weekday::Sun),
        BlockRepeatRule::Weekly => (candidate - first_date).num_days() % 7 == 0,
    }
}

/// Expands a single block series over the inclusive Bangkok date range `[from, to]`.
pub fn expand_block_series(
    block: &PlanBlockSeries,
    from: NaiveDate,
    to: NaiveDate,
) -> Result<Vec<PlanBlockOccurrence>, String> {
    if to < from {
        return Err("to must be on or after from".to_string());
    }
    let bkk = bkk_offset()?;
    let start_bkk = DateTime::parse_from_rfc3339(&block.start_iso)
        .map_err(|_| "invalid block startIso".to_string())?
        .with_timezone(&bkk);
    let end_bkk = DateTime::parse_from_rfc3339(&block.end_iso)
        .map_err(|_| "invalid block endIso".to_string())?
        .with_timezone(&bkk);
    let duration = end_bkk.signed_duration_since(start_bkk);
    if duration <= Duration::zero() {
        return Ok(Vec::new());
    }

    let range_start = day_start_bkk(from)?;
    let range_end_excl = day_start_bkk(
        to.checked_add_signed(Duration::days(1))
            .ok_or_else(|| "to date overflow".to_string())?,
    )?;

    let Some(rule) = block.repeat else {
        if end_bkk > range_start && start_bkk < range_end_excl {
            let start_str = format_bkk_iso(start_bkk)?;
            return Ok(vec![PlanBlockOccurrence {
                id: block.id.clone(),
                title: block.title.clone(),
                task_id: block.task_id.clone(),
                para_item_id: block.para_item_id.clone(),
                start_iso: start_str.clone(),
                end_iso: format_bkk_iso(end_bkk)?,
                repeat: None,
                repeat_until: None,
                date: start_bkk.format("%Y-%m-%d").to_string(),
                rev: block.rev,
                series_start_iso: start_str,
                people: block.people.clone(),
                place: block.place.clone(),
            }]);
        }
        return Ok(Vec::new());
    };

    let effective_to = match block.repeat_until.as_deref() {
        Some(raw) => to.min(crate::repeat::parse_iso_date(raw)?),
        None => to,
    };
    let series_start_str = format_bkk_iso(start_bkk)?;
    let first_date = start_bkk.date_naive();
    let start_time = start_bkk.time();
    // Look back 1 day so overnight repeating blocks starting on `from - 1` still appear on `from`.
    let scan_from = from
        .checked_sub_signed(Duration::days(1))
        .unwrap_or(from)
        .max(first_date);
    if scan_from > effective_to {
        return Ok(Vec::new());
    }

    let mut out = Vec::new();
    let mut cursor = scan_from;
    while cursor <= effective_to {
        let date_str = cursor.format("%Y-%m-%d").to_string();
        if rule_matches(rule, first_date, cursor) && !block.skipped_dates.contains(&date_str) {
            let occ_naive = NaiveDateTime::new(cursor, start_time);
            let occ_start = bkk
                .from_local_datetime(&occ_naive)
                .single()
                .ok_or_else(|| "invalid occurrence timestamp".to_string())?;
            let occ_end = occ_start + duration;
            if occ_end > range_start && occ_start < range_end_excl {
                out.push(PlanBlockOccurrence {
                    id: block.id.clone(),
                    title: block.title.clone(),
                    task_id: block.task_id.clone(),
                    para_item_id: block.para_item_id.clone(),
                    start_iso: format_bkk_iso(occ_start)?,
                    end_iso: format_bkk_iso(occ_end)?,
                    repeat: Some(rule),
                    repeat_until: block.repeat_until.clone(),
                    date: date_str,
                    rev: block.rev,
                    series_start_iso: series_start_str.clone(),
                    people: block.people.clone(),
                    place: block.place.clone(),
                });
            }
        }
        match cursor.checked_add_signed(Duration::days(1)) {
            Some(next) => cursor = next,
            None => break,
        }
    }
    Ok(out)
}

/// Expands all given block series across `[from, to]` and sorts by `(start_iso, id)`.
pub fn expand_blocks(
    blocks: &[PlanBlockSeries],
    from: NaiveDate,
    to: NaiveDate,
) -> Result<Vec<PlanBlockOccurrence>, String> {
    if to < from {
        return Err("to must be on or after from".to_string());
    }
    if (to - from).num_days() >= MAX_BLOCK_RANGE_DAYS {
        return Err(format!(
            "date range must be at most {MAX_BLOCK_RANGE_DAYS} inclusive days"
        ));
    }
    let mut all = Vec::new();
    for block in blocks {
        all.extend(expand_block_series(block, from, to)?);
    }
    all.sort_by(|a, b| a.start_iso.cmp(&b.start_iso).then_with(|| a.id.cmp(&b.id)));
    Ok(all)
}
