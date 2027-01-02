//! Estimates a night of sleep from phone and laptop activity events when no
//! recorded sleep session exists for that Asia/Bangkok wake date.

use crate::health::SleepNight;
use crate::models::local_day_bkk;
pub use crate::sleep_phone_events::{SleepEvent, SleepSignal};
use crate::timeline_events::Fix;
use chrono::{Days, NaiveDate, NaiveTime, SecondsFormat, TimeZone, Utc};
use std::collections::{BTreeMap, HashSet};

const MINUTE_MS: i64 = 60_000;
const HOUR_MS: i64 = 3_600_000;
const MAX_BRIDGE_WAKE_MS: i64 = 5 * MINUTE_MS;
const MIN_SLEEP_MS: i64 = 3 * HOUR_MS;
/// A longer quiet stretch means the phone was left alone, not that its owner slept.
const MAX_SLEEP_MS: i64 = 14 * HOUR_MS;
const OPEN_EVENT_CAP_MS: i64 = 4 * HOUR_MS;
const LAPTOP_TRUST_MS: i64 = HOUR_MS / 2;
const MAX_FIX_ACCURACY_M: f64 = 100.0;
const MAX_TRAVEL_FIX_GAP_MS: i64 = 30 * MINUTE_MS;
const TRAVEL_DISPLACEMENT_M: f64 = 300.0;
const FAST_DISPLACEMENT_M: f64 = 100.0;
const FAST_SPEED_MPS: f64 = 2.5;
const EARTH_RADIUS_M: f64 = 6_371_000.0;

/// Window `[wake_date - 1 18:00+07:00, wake_date 14:00+07:00]` in epoch milliseconds.
pub fn sleep_window_ms(wake_date: NaiveDate) -> Option<(i64, i64)> {
    let bkk = crate::blocks::bkk_offset().ok()?;
    let prev = wake_date.checked_sub_days(Days::new(1))?;
    let start = bkk
        .from_local_datetime(&prev.and_time(NaiveTime::from_hms_opt(18, 0, 0)?))
        .single()?
        .timestamp_millis();
    let end = bkk
        .from_local_datetime(&wake_date.and_time(NaiveTime::from_hms_opt(14, 0, 0)?))
        .single()?
        .timestamp_millis();
    Some((start, end))
}

fn distance_m(a: &Fix, b: &Fix) -> f64 {
    let (lat_a, lat_b) = (a.lat.to_radians(), b.lat.to_radians());
    let half_lat = (lat_b - lat_a) / 2.0;
    let half_lon = (b.lon - a.lon).to_radians() / 2.0;
    let h = half_lat.sin().powi(2) + lat_a.cos() * lat_b.cos() * half_lon.sin().powi(2);
    2.0 * EARTH_RADIUS_M * h.sqrt().min(1.0).asin()
}

fn collect_awake_spans(events: &[SleepEvent], win_start: i64, win_end: i64) -> Vec<(i64, i64)> {
    let mut by_device: BTreeMap<&str, Vec<&SleepEvent>> = BTreeMap::new();
    for ev in events {
        if ev.at_ms >= win_start && ev.at_ms <= win_end {
            by_device.entry(&ev.device_id).or_default().push(ev);
        }
    }
    let mut spans = Vec::new();
    for list in by_device.values_mut() {
        list.sort_by_key(|e| (e.at_ms, e.signal.order()));
        let last_seen = list.last().map_or(win_end, |e| e.at_ms);
        let mut screen_since: Option<i64> = None;
        let mut app_since: Option<(&str, i64)> = None;
        let mut laptop_since: Option<(i64, i64)> = None;
        let mut prev_fix: Option<(i64, Fix)> = None;

        for ev in list.iter() {
            match &ev.signal {
                SleepSignal::Screen { on: true } => {
                    screen_since.get_or_insert(ev.at_ms);
                }
                SleepSignal::Screen { on: false } => {
                    if let Some(s) = screen_since.take() {
                        spans.push((s, ev.at_ms.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
                    }
                    if let Some((_, s)) = app_since.take() {
                        spans.push((s, ev.at_ms.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
                    }
                }
                SleepSignal::App {
                    package,
                    foreground: true,
                } => {
                    if let Some((_, s)) = app_since.replace((package.as_str(), ev.at_ms)) {
                        spans.push((s, ev.at_ms.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
                    }
                }
                SleepSignal::App {
                    package,
                    foreground: false,
                } => {
                    if app_since.is_some_and(|(open, _)| open == package.as_str())
                        && let Some((_, s)) = app_since.take()
                    {
                        spans.push((s, ev.at_ms.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
                    }
                }
                SleepSignal::Laptop { active } => {
                    if let Some((s, trust)) = laptop_since.take() {
                        spans.push((s, ev.at_ms.min(trust)));
                    }
                    if *active {
                        laptop_since = Some((ev.at_ms, ev.at_ms.saturating_add(LAPTOP_TRUST_MS)));
                    }
                }
                SleepSignal::Web => {
                    if let Some((_, trust)) = laptop_since.as_mut()
                        && ev.at_ms <= *trust
                    {
                        *trust = ev.at_ms.saturating_add(LAPTOP_TRUST_MS);
                    }
                }
                SleepSignal::Nfc => spans.push((ev.at_ms, ev.at_ms)),
                SleepSignal::Location(fix)
                    if fix.accuracy_m.is_none_or(|a| a <= MAX_FIX_ACCURACY_M) =>
                {
                    if let Some((pt, pf)) = prev_fix
                        && ev.at_ms - pt <= MAX_TRAVEL_FIX_GAP_MS
                    {
                        let moved = distance_m(&pf, fix);
                        let fast = fix.speed_mps.is_some_and(|v| v >= FAST_SPEED_MPS)
                            || pf.speed_mps.is_some_and(|v| v >= FAST_SPEED_MPS);
                        if moved >= TRAVEL_DISPLACEMENT_M || (fast && moved >= FAST_DISPLACEMENT_M)
                        {
                            spans.push((pt, ev.at_ms));
                        }
                    }
                    if fix.speed_mps.is_some_and(|v| v >= FAST_SPEED_MPS) {
                        spans.push((ev.at_ms, ev.at_ms));
                    }
                    prev_fix = Some((ev.at_ms, *fix));
                }
                SleepSignal::Location(_) => {}
            }
        }
        if let Some(s) = screen_since {
            spans.push((s, last_seen.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
        }
        if let Some((_, s)) = app_since {
            spans.push((s, last_seen.min(s.saturating_add(OPEN_EVENT_CAP_MS))));
        }
        if let Some((s, trust)) = laptop_since {
            spans.push((s, last_seen.min(trust)));
        }
    }
    spans
}

fn merge_spans(mut spans: Vec<(i64, i64)>) -> Vec<(i64, i64)> {
    spans.sort_by_key(|&(s, e)| (s, e));
    let mut out: Vec<(i64, i64)> = Vec::with_capacity(spans.len());
    for (s, e) in spans {
        let e = e.max(s);
        match out.last_mut() {
            Some(last) if s <= last.1 => last.1 = last.1.max(e),
            _ => out.push((s, e)),
        }
    }
    out
}

fn fmt_utc_ms(ms: i64) -> Option<String> {
    Utc.timestamp_millis_opt(ms)
        .single()
        .map(|dt| dt.to_rfc3339_opts(SecondsFormat::Millis, true))
}

/// Estimates a single night of sleep for `wake_date` from events in `[D-1 18:00, D 14:00]` BKK.
/// Returns `None` if phone use does not bracket the night or no stretch is 3 to 14 hours long.
pub fn estimate_sleep_night(wake_date: NaiveDate, events: &[SleepEvent]) -> Option<SleepNight> {
    let (win_start, win_end) = sleep_window_ms(wake_date)?;
    let (mut min_phone, mut max_phone): (Option<i64>, Option<i64>) = (None, None);
    for ev in events {
        if ev.at_ms >= win_start && ev.at_ms <= win_end && ev.signal.is_phone_use() {
            min_phone = Some(min_phone.map_or(ev.at_ms, |m| m.min(ev.at_ms)));
            max_phone = Some(max_phone.map_or(ev.at_ms, |m| m.max(ev.at_ms)));
        }
    }
    let (bound_start, bound_end) = (min_phone?, max_phone?);
    if bound_end - bound_start < MIN_SLEEP_MS {
        return None;
    }

    let awake = merge_spans(collect_awake_spans(events, win_start, win_end));
    let mut quiets: Vec<(i64, i64)> = Vec::new();
    let mut cursor = bound_start;
    for (s, e) in awake {
        if e < bound_start {
            continue;
        }
        if s > bound_end {
            break;
        }
        let cs = s.max(bound_start);
        let ce = e.min(bound_end);
        if cs > cursor {
            quiets.push((cursor, cs));
        }
        cursor = cursor.max(ce);
    }
    if bound_end > cursor {
        quiets.push((cursor, bound_end));
    }

    let mut best: Option<(i64, i64, i64)> = None;
    let mut i = 0;
    while i < quiets.len() {
        let start = quiets[i].0;
        let mut end = quiets[i].1;
        let mut quiet_ms = end - start;
        while i + 1 < quiets.len() && quiets[i + 1].0 - end <= MAX_BRIDGE_WAKE_MS {
            i += 1;
            quiet_ms += quiets[i].1 - quiets[i].0;
            end = quiets[i].1;
        }
        if (MIN_SLEEP_MS..=MAX_SLEEP_MS).contains(&quiet_ms)
            && best.is_none_or(|(_, be, bq)| quiet_ms > bq || (quiet_ms == bq && end > be))
        {
            best = Some((start, end, quiet_ms));
        }
        i += 1;
    }

    let (start_ms, end_ms, quiet_ms) = best?;
    let start_iso = fmt_utc_ms(start_ms)?;
    let end_iso = fmt_utc_ms(end_ms)?;
    let sleep_date = local_day_bkk(&end_iso).unwrap_or_else(|_| wake_date.to_string());
    Some(SleepNight {
        id: format!("phone-sleep:{sleep_date}"),
        device_id: "phone".to_string(),
        sleep_date,
        start_iso,
        end_iso: end_iso.clone(),
        duration_minutes: quiet_ms / MINUTE_MS,
        nap_minutes: 0,
        deep_minutes: None,
        rem_minutes: None,
        source: "phone".to_string(),
        updated_at: end_iso,
    })
}

/// Fills missing dates among `dates` (recorded always wins) with phone-estimated nights.
pub fn merge_sleep_with_phone(
    recorded: Vec<SleepNight>,
    dates: &[NaiveDate],
    events: &[SleepEvent],
) -> Vec<SleepNight> {
    let seen: HashSet<String> = recorded.iter().map(|n| n.sleep_date.clone()).collect();
    let mut merged = recorded;
    for &date in dates {
        let key = date.to_string();
        if !seen.contains(&key)
            && let Some(est) = estimate_sleep_night(date, events)
        {
            merged.push(est);
        }
    }
    merged.sort_by(|a, b| b.sleep_date.cmp(&a.sleep_date));
    merged
}
