//! The facts behind a block and the short lines shown for them.

use crate::timeline::{PlannedSource, TimelineCategory};
use std::collections::{BTreeMap, BTreeSet};

const MINUTE_MS: i64 = 60_000;
const EVIDENCE_ITEMS: usize = 3;

/// What backs a block, summed over its slots.
#[derive(Default)]
pub(crate) struct Facts {
    pub(crate) app_ms: BTreeMap<String, i64>,
    pub(crate) domain_visits: BTreeMap<String, i64>,
    pub(crate) laptop_ms: i64,
    pub(crate) moved_m: f64,
    pub(crate) planned: BTreeSet<PlannedSource>,
}

pub(crate) fn absorb(into: &mut Facts, from: Facts) {
    for (name, ms) in from.app_ms {
        *into.app_ms.entry(name).or_default() += ms;
    }
    for (domain, visits) in from.domain_visits {
        *into.domain_visits.entry(domain).or_default() += visits;
    }
    into.laptop_ms += from.laptop_ms;
    into.moved_m += from.moved_m;
    into.planned.extend(from.planned);
}

fn top(totals: &BTreeMap<String, i64>) -> impl Iterator<Item = (&String, i64)> {
    let mut sorted: Vec<(&String, i64)> = totals.iter().map(|(k, v)| (k, *v)).collect();
    sorted.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(b.0)));
    sorted.into_iter().take(EVIDENCE_ITEMS)
}

fn minutes(ms: i64) -> i64 {
    ((ms + MINUTE_MS / 2) / MINUTE_MS).max(1)
}

pub(crate) fn evidence(category: TimelineCategory, facts: &Facts) -> Vec<String> {
    match category {
        TimelineCategory::Sleep => vec!["sleep record".to_string()],
        TimelineCategory::Unknown => Vec::new(),
        TimelineCategory::Computer => {
            let active = format!("laptop active {} min", minutes(facts.laptop_ms));
            let domains = top(&facts.domain_visits).map(|(domain, _)| domain.clone());
            std::iter::once(active).chain(domains).collect()
        }
        TimelineCategory::Travel if facts.moved_m >= 1_000.0 => {
            vec![format!("moved {:.1} km", facts.moved_m / 1_000.0)]
        }
        TimelineCategory::Travel => {
            vec![format!(
                "moved {:.0} m",
                (facts.moved_m / 10.0).round() * 10.0
            )]
        }
        TimelineCategory::Planned => facts
            .planned
            .iter()
            .map(|source| match source {
                PlannedSource::Block => "planned block".to_string(),
                PlannedSource::CalendarEvent => "calendar event".to_string(),
            })
            .chain(std::iter::once("phone idle".to_string()))
            .collect(),
        _ => top(&facts.app_ms)
            .map(|(name, ms)| format!("{name} {} min", minutes(ms)))
            .collect(),
    }
}
