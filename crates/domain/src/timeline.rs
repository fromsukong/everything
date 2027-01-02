//! What actually happened on a Bangkok day, worked out from activity events.
//!
//! The day is cut into 15-minute slots. For each, the first rule that matches wins:
//! sleep, phone in use, laptop active, travelling, a planned item with the phone
//! idle, otherwise unknown. Nothing is derived past `now_ms`.

use crate::timeline_apps::app_category;
use crate::timeline_events::ActivityRecord;
use crate::timeline_evidence::{Facts, absorb, evidence};
use crate::timeline_signals::{Signals, Span, build_signals, covered_ms, union};
use serde::Serialize;
use std::collections::BTreeMap;
use std::fmt;

const SLOT_MS: i64 = 15 * 60_000;
const SLOTS_PER_DAY: i64 = 96;
const MIN_BLOCK_MS: i64 = 10 * 60_000;
const MINUTE_MS: i64 = 60_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum TimelineCategory {
    Sleep,
    Social,
    Video,
    Chat,
    Work,
    Browser,
    Maps,
    Other,
    Computer,
    Travel,
    Planned,
    Unknown,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum PlannedSource {
    Block,
    CalendarEvent,
}

/// A time block or a timed calendar event. `Debug` leaves the title out.
#[derive(Clone)]
pub struct PlannedItem {
    pub title: String,
    pub start_ms: i64,
    pub end_ms: i64,
    pub source: PlannedSource,
}

impl fmt::Debug for PlannedItem {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PlannedItem")
            .field("source", &self.source)
            .finish_non_exhaustive()
    }
}

pub struct TimelineInput {
    /// Midnight in Bangkok at the start of the day.
    pub day_start_ms: i64,
    pub now_ms: i64,
    /// Events of the day, plus enough before and after to close open intervals.
    pub records: Vec<ActivityRecord>,
    /// `(start_ms, end_ms)` of recorded sleep sessions.
    pub sleep: Vec<(i64, i64)>,
    pub planned: Vec<PlannedItem>,
}

impl fmt::Debug for TimelineInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("TimelineInput")
            .field("day_start_ms", &self.day_start_ms)
            .finish_non_exhaustive()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TimelineBlock {
    pub start_ms: i64,
    pub end_ms: i64,
    pub label: String,
    pub category: TimelineCategory,
    /// True when it rests on the plan and not on something observed.
    pub likely: bool,
    pub evidence: Vec<String>,
}

struct Verdict {
    category: TimelineCategory,
    label: String,
    likely: bool,
    facts: Facts,
}

struct Segment {
    span: Span,
    verdict: Verdict,
}

fn verdict(category: TimelineCategory, label: &str, facts: Facts) -> Verdict {
    Verdict {
        category,
        label: label.to_string(),
        likely: false,
        facts,
    }
}

/// The largest total; ties go to the first name, so the result is stable.
fn dominant<K: Ord>(totals: &BTreeMap<K, i64>) -> Option<&K> {
    totals
        .iter()
        .max_by(|a, b| a.1.cmp(b.1).then_with(|| b.0.cmp(a.0)))
        .map(|(key, _)| key)
}

fn phone(signals: &Signals, start_ms: i64, end_ms: i64) -> Option<Verdict> {
    let mut per_app: BTreeMap<(&str, &str), i64> = BTreeMap::new();
    for used in &signals.app_use {
        let ms = used.span.overlap_ms(start_ms, end_ms);
        if ms > 0 {
            *per_app.entry((&used.package, &used.label)).or_default() += ms;
        }
    }
    let &(package, app_label) = dominant(&per_app)?;
    let category = app_category(package);
    let label = match category {
        TimelineCategory::Social => "Social",
        TimelineCategory::Video => "Video",
        TimelineCategory::Chat => "Chat",
        TimelineCategory::Work => "Work apps",
        TimelineCategory::Browser => "Browsing",
        TimelineCategory::Maps => "Maps",
        _ => app_label,
    };
    let mut facts = Facts::default();
    for ((_, name), ms) in &per_app {
        *facts.app_ms.entry((*name).to_string()).or_default() += ms;
    }
    Some(verdict(category, label, facts))
}

fn computer(signals: &Signals, laptop_ms: i64, start_ms: i64, end_ms: i64) -> Verdict {
    let from = signals.web_visits.partition_point(|(t, _)| *t < start_ms);
    let mut facts = Facts {
        laptop_ms,
        ..Facts::default()
    };
    for (at_ms, domain) in signals.web_visits.iter().skip(from) {
        if *at_ms >= end_ms {
            break;
        }
        *facts.domain_visits.entry(domain.clone()).or_default() += 1;
    }
    verdict(TimelineCategory::Computer, "Computer", facts)
}

/// The planned item covering most of the slot, if it covers at least half; of two
/// equal ones, the shorter is the more specific.
fn planned(items: &[PlannedItem], start_ms: i64, end_ms: i64) -> Option<Verdict> {
    let item = items
        .iter()
        .map(|item| {
            let span = Span {
                start_ms: item.start_ms,
                end_ms: item.end_ms,
            };
            (span.overlap_ms(start_ms, end_ms), item)
        })
        .filter(|(overlap, _)| *overlap * 2 >= end_ms - start_ms)
        .max_by(|(a_ms, a), (b_ms, b)| {
            a_ms.cmp(b_ms)
                .then_with(|| (b.end_ms - b.start_ms).cmp(&(a.end_ms - a.start_ms)))
                .then_with(|| b.title.cmp(&a.title))
        })
        .map(|(_, item)| item)?;
    let mut facts = Facts::default();
    facts.planned.insert(item.source);
    Some(Verdict {
        likely: true,
        ..verdict(TimelineCategory::Planned, &item.title, facts)
    })
}

fn judge(
    signals: &Signals,
    sleep: &[Span],
    items: &[PlannedItem],
    start_ms: i64,
    end_ms: i64,
) -> Verdict {
    let half = |ms: i64| ms * 2 >= end_ms - start_ms;
    if half(covered_ms(sleep, start_ms, end_ms)) {
        return verdict(TimelineCategory::Sleep, "Sleep", Facts::default());
    }
    if half(covered_ms(&signals.phone_in_use, start_ms, end_ms))
        && let Some(found) = phone(signals, start_ms, end_ms)
    {
        return found;
    }
    let laptop_ms = covered_ms(&signals.laptop_active, start_ms, end_ms);
    if half(laptop_ms) {
        return computer(signals, laptop_ms, start_ms, end_ms);
    }
    if let Some(moved_m) = signals.travel_m(start_ms, end_ms) {
        let facts = Facts {
            moved_m,
            ..Facts::default()
        };
        return verdict(TimelineCategory::Travel, "Travelling", facts);
    }
    // "Idle" has to be seen: with no usage events around, the plan proves nothing.
    if signals.usage_covers(start_ms, end_ms)
        && let Some(found) = planned(items, start_ms, end_ms)
    {
        return found;
    }
    verdict(TimelineCategory::Unknown, "Unknown", Facts::default())
}

/// The day's blocks in order, equal neighbours merged and blocks under 10 minutes
/// dropped.
pub fn derive_timeline(input: &TimelineInput) -> Vec<TimelineBlock> {
    let signals = build_signals(&input.records);
    let sleep = union(
        input
            .sleep
            .iter()
            .map(|&(start_ms, end_ms)| Span { start_ms, end_ms })
            .collect(),
    );
    let now_ms = input.now_ms - input.now_ms.rem_euclid(MINUTE_MS);
    let mut segments: Vec<Segment> = Vec::new();
    for slot in 0..SLOTS_PER_DAY {
        let start_ms = input.day_start_ms + slot * SLOT_MS;
        let end_ms = (start_ms + SLOT_MS).min(now_ms);
        if end_ms <= start_ms {
            break;
        }
        let next = judge(&signals, &sleep, &input.planned, start_ms, end_ms);
        match segments.last_mut() {
            Some(last)
                if last.verdict.category == next.category
                    && last.verdict.label == next.label
                    && last.verdict.likely == next.likely =>
            {
                last.span.end_ms = end_ms;
                absorb(&mut last.verdict.facts, next.facts);
            }
            _ => segments.push(Segment {
                span: Span { start_ms, end_ms },
                verdict: next,
            }),
        }
    }
    segments
        .into_iter()
        .filter(|s| s.span.end_ms - s.span.start_ms >= MIN_BLOCK_MS)
        .map(|s| TimelineBlock {
            start_ms: s.span.start_ms,
            end_ms: s.span.end_ms,
            evidence: evidence(s.verdict.category, &s.verdict.facts),
            label: s.verdict.label,
            category: s.verdict.category,
            likely: s.verdict.likely,
        })
        .collect()
}
