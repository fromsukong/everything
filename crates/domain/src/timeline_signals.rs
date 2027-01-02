//! Turns raw activity events into intervals the timeline can measure.
//!
//! An interval only lasts as long as there is evidence for it: a missing closing
//! event ends it at the last thing that device reported, or at a cap.

use crate::timeline_events::{ActivityRecord, Fix, Signal};
use std::collections::BTreeMap;

const HOUR_MS: i64 = 3_600_000;
/// Longest an app stays "on screen" with no closing event.
const APP_OPEN_CAP_MS: i64 = 4 * HOUR_MS;
/// Longest the laptop stays "active" after its last report or page visit. The collector
/// repeats "active" every quarter hour, so a longer silence means it stopped or slept.
const LAPTOP_TRUST_MS: i64 = HOUR_MS / 2;
/// Longest quiet stretch of usage events that still shows the phone was being recorded.
const PHONE_QUIET_CAP_MS: i64 = 4 * HOUR_MS;
const MAX_FIX_ACCURACY_M: f64 = 100.0;
const TRAVEL_DISPLACEMENT_M: f64 = 300.0;
const FAST_DISPLACEMENT_M: f64 = 100.0;
const FAST_SPEED_MPS: f64 = 2.5;
const EARTH_RADIUS_M: f64 = 6_371_000.0;

#[derive(Clone, Copy)]
pub(crate) struct Span {
    pub(crate) start_ms: i64,
    pub(crate) end_ms: i64,
}

impl Span {
    pub(crate) fn overlap_ms(&self, start_ms: i64, end_ms: i64) -> i64 {
        (self.end_ms.min(end_ms) - self.start_ms.max(start_ms)).max(0)
    }
}

/// Sorted, non-overlapping union, so time covered by two devices counts once.
pub(crate) fn union(mut spans: Vec<Span>) -> Vec<Span> {
    spans.retain(|s| s.end_ms > s.start_ms);
    spans.sort_by_key(|s| s.start_ms);
    let mut out: Vec<Span> = Vec::with_capacity(spans.len());
    for span in spans {
        match out.last_mut() {
            Some(last) if span.start_ms <= last.end_ms => {
                last.end_ms = last.end_ms.max(span.end_ms);
            }
            _ => out.push(span),
        }
    }
    out
}

pub(crate) fn covered_ms(spans: &[Span], start_ms: i64, end_ms: i64) -> i64 {
    spans.iter().map(|s| s.overlap_ms(start_ms, end_ms)).sum()
}

pub(crate) struct AppUse {
    pub(crate) span: Span,
    pub(crate) package: String,
    pub(crate) label: String,
}

#[derive(Default)]
pub(crate) struct Signals {
    pub(crate) app_use: Vec<AppUse>,
    pub(crate) phone_in_use: Vec<Span>,
    pub(crate) laptop_active: Vec<Span>,
    pub(crate) web_visits: Vec<(i64, String)>,
    /// Location fixes in time order, one list per device.
    fixes: Vec<Vec<(i64, Fix)>>,
    /// Times of app and screen events, in order.
    usage_seen: Vec<i64>,
}

impl Signals {
    /// Whether usage events on both sides, and no long silence between them, show the
    /// phone was recording all through.
    pub(crate) fn usage_covers(&self, start_ms: i64, end_ms: i64) -> bool {
        let before = self.usage_seen.partition_point(|&t| t <= start_ms);
        let after = self.usage_seen.partition_point(|&t| t < end_ms);
        before
            .checked_sub(1)
            .and_then(|first| self.usage_seen.get(first..=after))
            .is_some_and(|seen| {
                seen.windows(2)
                    .all(|pair| matches!(pair, [a, b] if b - a <= PHONE_QUIET_CAP_MS))
            })
    }

    /// Metres moved within the range when the fixes show travel.
    pub(crate) fn travel_m(&self, start_ms: i64, end_ms: i64) -> Option<f64> {
        self.fixes
            .iter()
            .filter_map(|device| {
                let from = device.partition_point(|(t, _)| *t < start_ms);
                let to = device.partition_point(|(t, _)| *t < end_ms);
                let window = device.get(from..to)?;
                let (_, first) = window.first()?;
                let moved = window
                    .iter()
                    .map(|(_, fix)| distance_m(first, fix))
                    .fold(0.0, f64::max);
                let fast = window
                    .iter()
                    .filter(|(_, fix)| fix.speed_mps.is_some_and(|v| v >= FAST_SPEED_MPS))
                    .count()
                    >= 2;
                let travelling =
                    moved >= TRAVEL_DISPLACEMENT_M || (fast && moved >= FAST_DISPLACEMENT_M);
                travelling.then_some(moved)
            })
            .reduce(f64::max)
    }
}

/// Haversine distance.
fn distance_m(a: &Fix, b: &Fix) -> f64 {
    let (lat_a, lat_b) = (a.lat.to_radians(), b.lat.to_radians());
    let half_lat = (lat_b - lat_a) / 2.0;
    let half_lon = (b.lon - a.lon).to_radians() / 2.0;
    let h = half_lat.sin().powi(2) + lat_a.cos() * lat_b.cos() * half_lon.sin().powi(2);
    2.0 * EARTH_RADIUS_M * h.sqrt().min(1.0).asin()
}

/// Which app was on screen, from one device's events.
fn app_use(events: &[&ActivityRecord], last_seen_ms: i64, out: &mut Vec<AppUse>) {
    let mut current: Option<(&str, &str)> = None;
    let mut since: Option<i64> = None;
    let mut screen_off = false;
    let mut close = |app: Option<(&str, &str)>, since: &mut Option<i64>, at_ms: i64| {
        if let (Some((package, label)), Some(start_ms)) = (app, since.take()) {
            let end_ms = at_ms.min(start_ms.saturating_add(APP_OPEN_CAP_MS));
            if end_ms > start_ms {
                out.push(AppUse {
                    span: Span { start_ms, end_ms },
                    package: package.to_string(),
                    label: label.to_string(),
                });
            }
        }
    };
    for event in events {
        match &event.signal {
            Signal::App {
                package,
                label,
                foreground: true,
            } => {
                close(current, &mut since, event.at_ms);
                current = Some((package, label));
                since = (!screen_off).then_some(event.at_ms);
            }
            Signal::App { package, .. } => {
                if current.is_some_and(|(open, _)| open == package) {
                    close(current, &mut since, event.at_ms);
                    current = None;
                }
            }
            Signal::Screen { on: false } => {
                close(current, &mut since, event.at_ms);
                current = None;
                screen_off = true;
            }
            Signal::Screen { on: true } => {
                screen_off = false;
                if since.is_none() && current.is_some() {
                    since = Some(event.at_ms);
                }
            }
            _ => {}
        }
    }
    close(current, &mut since, last_seen_ms);
}

fn laptop_active(events: &[&ActivityRecord], last_seen_ms: i64, out: &mut Vec<Span>) {
    let mut since: Option<i64> = None;
    let mut trusted_ms = 0;
    for event in events {
        match &event.signal {
            Signal::Laptop { active } => {
                if let Some(start_ms) = since.take() {
                    let end_ms = event.at_ms.min(trusted_ms);
                    out.push(Span { start_ms, end_ms });
                }
                if *active {
                    since = Some(event.at_ms);
                    trusted_ms = event.at_ms.saturating_add(LAPTOP_TRUST_MS);
                }
            }
            Signal::Web { .. } if since.is_some() && event.at_ms <= trusted_ms => {
                trusted_ms = event.at_ms.saturating_add(LAPTOP_TRUST_MS);
            }
            _ => {}
        }
    }
    if let Some(start_ms) = since {
        let end_ms = last_seen_ms.min(trusted_ms);
        out.push(Span { start_ms, end_ms });
    }
}

pub(crate) fn build_signals(records: &[ActivityRecord]) -> Signals {
    let mut devices: BTreeMap<&str, Vec<&ActivityRecord>> = BTreeMap::new();
    for record in records {
        devices.entry(&record.device_id).or_default().push(record);
    }
    let mut signals = Signals::default();
    let mut laptop = Vec::new();
    for events in devices.values_mut() {
        events.sort_by_key(|e| (e.at_ms, e.signal.order()));
        let Some(last_seen_ms) = events.last().map(|e| e.at_ms) else {
            continue;
        };
        app_use(events, last_seen_ms, &mut signals.app_use);
        laptop_active(events, last_seen_ms, &mut laptop);
        let mut fixes = Vec::new();
        for event in events.iter() {
            match &event.signal {
                Signal::App { .. } | Signal::Screen { .. } => signals.usage_seen.push(event.at_ms),
                Signal::Web { domain } => signals.web_visits.push((event.at_ms, domain.clone())),
                Signal::Location(fix) if fix.accuracy_m.is_none_or(|a| a <= MAX_FIX_ACCURACY_M) => {
                    fixes.push((event.at_ms, *fix));
                }
                _ => {}
            }
        }
        if !fixes.is_empty() {
            signals.fixes.push(fixes);
        }
    }
    signals.usage_seen.sort_unstable();
    signals.web_visits.sort();
    signals.phone_in_use = union(signals.app_use.iter().map(|a| a.span).collect());
    signals.laptop_active = union(laptop);
    signals
}
