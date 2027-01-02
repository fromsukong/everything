//! Pure contact time-together computation over blocks, synced calendar events, and manual logs.

use crate::blocks::{PlanBlockSeries, bkk_offset, expand_block_series};
pub use crate::contact_time_types::*;
use crate::contact_time_types::{bkk_date_from_ms, bkk_iso_from_ms, parse_bkk_ts};
use chrono::{Duration, NaiveDate};
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};

const BLOCK_LOOKBACK_DAYS: i64 = 365;
const MINUTES_WINDOW_DAYS: i64 = 90;
const EVENT_ID_PREFIX: &str = "";

fn add_block_entries(
    block_series: &[PlanBlockSeries],
    today: NaiveDate,
    now_ms: i64,
    out: &mut Vec<ContactTimeEntry>,
) -> Result<(), String> {
    let lookback = today
        .checked_sub_signed(Duration::days(BLOCK_LOOKBACK_DAYS))
        .unwrap_or(today);
    let lookback_str = lookback.format("%Y-%m-%d").to_string();
    for series in block_series {
        if series.people.is_empty() {
            continue;
        }
        let removed_ms = match series.removed_at.as_deref() {
            Some(raw) => Some(parse_bkk_ts(raw)?.timestamp_millis()),
            None => None,
        };
        if removed_ms.is_some() && series.repeat.is_none() {
            continue;
        }
        let occurrences = expand_block_series(series, lookback, today)?;
        for occ in occurrences {
            if occ.date.as_str() < lookback_str.as_str() {
                continue;
            }
            let start_dt = parse_bkk_ts(&occ.start_iso)?;
            let end_dt = parse_bkk_ts(&occ.end_iso)?;
            let end_ms = end_dt.timestamp_millis();
            if end_ms > now_ms {
                continue;
            }
            if removed_ms.is_some_and(|removed| end_ms > removed) {
                continue;
            }
            let minutes = end_dt.signed_duration_since(start_dt).num_minutes().max(0);
            let mut seen: HashSet<&str> = HashSet::new();
            for person in &series.people {
                if !seen.insert(person.contact_id.as_str()) {
                    continue;
                }
                out.push(ContactTimeEntry {
                    contact_id: person.contact_id.clone(),
                    id: series.id.clone(),
                    date: occ.date.clone(),
                    start_iso: Some(occ.start_iso.clone()),
                    minutes: Some(minutes),
                    title: series.title.clone(),
                    source: ContactTimeSource::Block,
                });
            }
        }
    }
    Ok(())
}

fn add_event_entries(
    events: &[ContactEventInstance],
    links: &[ContactEventPersonLink],
    today: NaiveDate,
    now_ms: i64,
    out: &mut Vec<ContactTimeEntry>,
) -> Result<(), String> {
    let bkk = bkk_offset()?;
    let today_str = today.format("%Y-%m-%d").to_string();
    let mut begin_counts: HashMap<(String, i64), HashSet<i64>> = HashMap::new();
    for ev in events {
        begin_counts
            .entry((ev.calendar_key.clone(), ev.event_id))
            .or_default()
            .insert(ev.begin_ms);
    }
    let mut exact: HashMap<(String, i64, i64), Vec<&str>> = HashMap::new();
    let mut latest: HashMap<(String, i64), usize> = HashMap::new();
    for (idx, link) in links.iter().enumerate() {
        exact
            .entry((link.calendar_key.clone(), link.event_id, link.begin_ms))
            .or_default()
            .push(link.contact_id.as_str());
        let key = (link.calendar_key.clone(), link.event_id);
        let replace = latest
            .get(&key)
            .map(|cur| link.updated_at >= links[*cur].updated_at)
            .unwrap_or(true);
        if replace {
            latest.insert(key, idx);
        }
    }
    for ev in events {
        let (date, start_iso, minutes, started) = if ev.all_day {
            let date = match ev.start_date.as_deref() {
                Some(d) if d.len() == 10 => d.to_string(),
                _ => bkk_date_from_ms(ev.begin_ms, &bkk)?,
            };
            (date.clone(), None, Some(0), date <= today_str)
        } else {
            let date = bkk_date_from_ms(ev.begin_ms, &bkk)?;
            let start_iso = if ev.start_iso.trim().is_empty() {
                bkk_iso_from_ms(ev.begin_ms, &bkk)?
            } else {
                ev.start_iso.clone()
            };
            let minutes = (ev.end_ms.saturating_sub(ev.begin_ms) / 60_000).max(0);
            (date, Some(start_iso), Some(minutes), ev.begin_ms <= now_ms)
        };
        if !started {
            continue;
        }
        let key = (ev.calendar_key.clone(), ev.event_id);
        let matched: Vec<&str> =
            if let Some(people) = exact.get(&(ev.calendar_key.clone(), ev.event_id, ev.begin_ms)) {
                people.clone()
            } else if begin_counts.get(&key).map(HashSet::len) == Some(1)
                && let Some(idx) = latest.get(&key)
            {
                let fallback_begin = links[*idx].begin_ms;
                links
                    .iter()
                    .filter(|l| {
                        l.calendar_key == ev.calendar_key
                            && l.event_id == ev.event_id
                            && l.begin_ms == fallback_begin
                    })
                    .map(|l| l.contact_id.as_str())
                    .collect()
            } else {
                Vec::new()
            };
        let mut seen: HashSet<&str> = HashSet::new();
        for contact_id in matched {
            if !seen.insert(contact_id) {
                continue;
            }
            out.push(ContactTimeEntry {
                contact_id: contact_id.to_string(),
                id: format!("{EVENT_ID_PREFIX}{}", ev.event_id),
                date: date.clone(),
                start_iso: start_iso.clone(),
                minutes,
                title: ev.title.clone(),
                source: ContactTimeSource::Event,
            });
        }
    }
    Ok(())
}

/// Computes all time-together entries for blocks, events, and manual logs.
pub fn compute_contact_time_entries(
    block_series: &[PlanBlockSeries],
    events: &[ContactEventInstance],
    links: &[ContactEventPersonLink],
    logs: &[ContactLog],
    today: NaiveDate,
    now_ms: i64,
) -> Result<Vec<ContactTimeEntry>, String> {
    let mut out = Vec::new();
    add_block_entries(block_series, today, now_ms, &mut out)?;
    add_event_entries(events, links, today, now_ms, &mut out)?;
    let today_str = today.format("%Y-%m-%d").to_string();
    for log in logs {
        let valid = NaiveDate::parse_from_str(&log.date, "%Y-%m-%d")
            .ok()
            .filter(|_| log.date.len() == 10 && log.date.as_str() <= today_str.as_str());
        if valid.is_none() {
            continue;
        }
        out.push(ContactTimeEntry {
            contact_id: log.contact_id.clone(),
            id: log.id.clone(),
            date: log.date.clone(),
            start_iso: None,
            minutes: None,
            title: log.title.clone(),
            source: ContactTimeSource::Log,
        });
    }
    Ok(out)
}

pub fn contact_time_summary(
    entries: &[ContactTimeEntry],
    contact_id: &str,
    today: NaiveDate,
) -> ContactTimeSummary {
    let cutoff = today
        .checked_sub_signed(Duration::days(MINUTES_WINDOW_DAYS))
        .unwrap_or(today)
        .format("%Y-%m-%d")
        .to_string();
    let mut last_met_on: Option<&str> = None;
    let mut minutes_together_90d = 0i64;
    for entry in entries.iter().filter(|e| e.contact_id == contact_id) {
        if last_met_on.is_none_or(|cur| entry.date.as_str() > cur) {
            last_met_on = Some(entry.date.as_str());
        }
        if matches!(
            entry.source,
            ContactTimeSource::Block | ContactTimeSource::Event
        ) && entry.date.as_str() >= cutoff.as_str()
        {
            minutes_together_90d =
                minutes_together_90d.saturating_add(entry.minutes.unwrap_or(0).max(0));
        }
    }
    ContactTimeSummary {
        last_met_on: last_met_on.map(ToOwned::to_owned),
        minutes_together_90d,
    }
}

fn compare_newest(a: &ContactTimeEntry, b: &ContactTimeEntry) -> Ordering {
    b.date
        .cmp(&a.date)
        .then_with(|| b.start_iso.cmp(&a.start_iso))
        .then_with(|| b.id.cmp(&a.id))
        .then_with(|| b.source.as_str().cmp(a.source.as_str()))
}

pub fn contact_history(
    entries: &[ContactTimeEntry],
    contact_id: &str,
    limit: usize,
) -> Vec<ContactTimeEntry> {
    let mut out: Vec<ContactTimeEntry> = entries
        .iter()
        .filter(|e| e.contact_id == contact_id)
        .cloned()
        .collect();
    out.sort_by(compare_newest);
    out.truncate(limit);
    out
}
