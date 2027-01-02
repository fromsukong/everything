use crate::models::local_day_bkk;
use chrono::{DateTime, Duration, SecondsFormat, Utc};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashMap};

const EPISODE_MERGE_GAP_HOURS: i64 = 2;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SleepSession {
    pub id: String,
    pub device_id: String,
    pub external_id: String,
    pub start_iso: String,
    pub end_iso: String,
    pub awake_minutes: i64,
    pub deep_minutes: Option<i64>,
    pub rem_minutes: Option<i64>,
    pub source: String,
    pub updated_at: String,
    #[serde(default)]
    pub deleted_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SleepNight {
    pub id: String,
    pub device_id: String,
    pub sleep_date: String,
    pub start_iso: String,
    pub end_iso: String,
    pub duration_minutes: i64,
    #[serde(default)]
    pub nap_minutes: i64,
    pub deep_minutes: Option<i64>,
    pub rem_minutes: Option<i64>,
    pub source: String,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct BodyMetric {
    pub id: String,
    pub device_id: String,
    pub metric: String,
    pub value_num: f64,
    pub unit: String,
    pub measured_at: String,
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct HealthSummary {
    pub target_sleep_minutes: i64,
    pub latest_sleep: Option<SleepNight>,
    pub sleep_nights: Vec<SleepNight>,
    pub latest_weight: Option<BodyMetric>,
    pub weight_history: Vec<BodyMetric>,
}

struct ParsedSession<'a> {
    raw: &'a SleepSession,
    start: DateTime<Utc>,
    end: DateTime<Utc>,
}

struct Episode<'a> {
    start: DateTime<Utc>,
    end: DateTime<Utc>,
    sleep_date: String,
    asleep_minutes: i64,
    longest: &'a SleepSession,
    max_updated_at: &'a str,
}

fn fmt_millis(dt: DateTime<Utc>) -> String {
    dt.to_rfc3339_opts(SecondsFormat::Millis, true)
}

fn latest_updated<'a>(a: &'a str, b: &'a str) -> &'a str {
    match (
        DateTime::parse_from_rfc3339(a),
        DateTime::parse_from_rfc3339(b),
    ) {
        (Ok(da), Ok(db)) => {
            if db > da {
                b
            } else {
                a
            }
        }
        _ => {
            if b > a {
                b
            } else {
                a
            }
        }
    }
}

/// Awake time inside one episode. Overlapping sessions (two apps recording the same
/// night) share it: each adds its awake time only for the part that no earlier one
/// covers, starting with `longest`. Separate parts of a split night add up in full.
fn episode_awake_ms(group: &[ParsedSession<'_>], longest: &SleepSession) -> i64 {
    let mut order: Vec<&ParsedSession<'_>> = group.iter().collect();
    order.sort_by_key(|s| (s.raw.id != longest.id, s.start - s.end));
    let mut covered: Vec<(DateTime<Utc>, DateTime<Utc>)> = Vec::new();
    let mut total: i64 = 0;
    for item in order {
        let len = (item.end - item.start).num_milliseconds();
        let (mut low, mut high, mut fresh) = (item.start, item.end, len);
        covered.retain(|&(from, to)| {
            if from > item.end || to < item.start {
                return true;
            }
            fresh -= (item.end.min(to) - item.start.max(from)).num_milliseconds();
            (low, high) = (low.min(from), high.max(to));
            false
        });
        covered.push((low, high));
        let awake = item
            .raw
            .awake_minutes
            .max(0)
            .saturating_mul(60_000)
            .min(len);
        let share = i128::from(awake) * i128::from(fresh) / i128::from(len.max(1));
        total = total.saturating_add(i64::try_from(share).unwrap_or(0));
    }
    total
}

fn build_episode<'a>(group: &[ParsedSession<'a>]) -> Option<Episode<'a>> {
    let first = group.first()?;
    let ep_start = first.start;
    let mut ep_end = first.end;
    let mut longest = first;

    let mut cur_start = first.start;
    let mut cur_end = first.end;
    let mut union_ms: i64 = 0;
    let mut max_updated = first.raw.updated_at.as_str();

    for item in group.iter().skip(1) {
        if item.end > ep_end {
            ep_end = item.end;
        }
        if item.start <= cur_end {
            if item.end > cur_end {
                cur_end = item.end;
            }
        } else {
            union_ms = union_ms
                .saturating_add(cur_end.signed_duration_since(cur_start).num_milliseconds());
            cur_start = item.start;
            cur_end = item.end;
        }
        let item_dur = item.end.signed_duration_since(item.start);
        let best_dur = longest.end.signed_duration_since(longest.start);
        let is_better = item_dur > best_dur
            || (item_dur == best_dur
                && (latest_updated(
                    longest.raw.updated_at.as_str(),
                    item.raw.updated_at.as_str(),
                ) != longest.raw.updated_at.as_str()
                    || (item.raw.updated_at == longest.raw.updated_at
                        && item.raw.id > longest.raw.id)));
        if is_better {
            longest = item;
        }
        max_updated = latest_updated(max_updated, item.raw.updated_at.as_str());
    }
    union_ms = union_ms.saturating_add(cur_end.signed_duration_since(cur_start).num_milliseconds());
    let union_minutes = union_ms / 60_000;
    let asleep_minutes = union_minutes
        .saturating_sub(episode_awake_ms(group, longest.raw) / 60_000)
        .max(0);
    let end_iso = fmt_millis(ep_end);
    let sleep_date = local_day_bkk(&end_iso).ok()?;

    Some(Episode {
        start: ep_start,
        end: ep_end,
        sleep_date,
        asleep_minutes,
        longest: longest.raw,
        max_updated_at: max_updated,
    })
}

fn derive_with_index(sessions: &[SleepSession]) -> (Vec<SleepNight>, HashMap<String, String>) {
    let mut parsed: Vec<ParsedSession<'_>> = sessions
        .iter()
        .filter(|s| s.deleted_at.is_none())
        .filter_map(|s| {
            let start = DateTime::parse_from_rfc3339(s.start_iso.trim())
                .ok()?
                .with_timezone(&Utc);
            let end = DateTime::parse_from_rfc3339(s.end_iso.trim())
                .ok()?
                .with_timezone(&Utc);
            (end > start).then_some(ParsedSession { raw: s, start, end })
        })
        .collect();

    if parsed.is_empty() {
        return (Vec::new(), HashMap::new());
    }
    parsed.sort_by(|a, b| {
        a.start
            .cmp(&b.start)
            .then_with(|| a.end.cmp(&b.end))
            .then_with(|| a.raw.id.cmp(&b.raw.id))
    });

    let merge_gap = Duration::hours(EPISODE_MERGE_GAP_HOURS);
    let mut groups: Vec<Vec<ParsedSession<'_>>> = Vec::new();
    let mut current_end = parsed[0].end;
    let mut current_group = vec![parsed.remove(0)];

    for item in parsed {
        if item.start <= current_end + merge_gap {
            if item.end > current_end {
                current_end = item.end;
            }
            current_group.push(item);
        } else {
            groups.push(current_group);
            current_end = item.end;
            current_group = vec![item];
        }
    }
    groups.push(current_group);

    let mut by_date: BTreeMap<String, Vec<Episode<'_>>> = BTreeMap::new();
    let mut session_to_date: HashMap<String, String> = HashMap::new();

    for group in &groups {
        if let Some(ep) = build_episode(group) {
            for item in group {
                session_to_date.insert(item.raw.id.clone(), ep.sleep_date.clone());
            }
            by_date.entry(ep.sleep_date.clone()).or_default().push(ep);
        }
    }

    let mut nights = Vec::with_capacity(by_date.len());
    for (sleep_date, episodes) in by_date.into_iter().rev() {
        let Some((main_idx, _)) = episodes.iter().enumerate().max_by(|(_, a), (_, b)| {
            a.asleep_minutes
                .cmp(&b.asleep_minutes)
                .then_with(|| a.end.cmp(&b.end))
                .then_with(|| {
                    a.end
                        .signed_duration_since(a.start)
                        .cmp(&b.end.signed_duration_since(b.start))
                })
                .then_with(|| a.longest.id.cmp(&b.longest.id))
        }) else {
            continue;
        };
        let main = &episodes[main_idx];
        let nap_minutes: i64 = episodes
            .iter()
            .enumerate()
            .filter(|(idx, _)| *idx != main_idx)
            .map(|(_, ep)| ep.asleep_minutes)
            .fold(0i64, i64::saturating_add);
        let updated_at = episodes
            .iter()
            .fold(main.max_updated_at, |acc, ep| {
                latest_updated(acc, ep.max_updated_at)
            })
            .to_string();
        nights.push(SleepNight {
            id: main.longest.id.clone(),
            device_id: main.longest.device_id.clone(),
            sleep_date,
            start_iso: fmt_millis(main.start),
            end_iso: fmt_millis(main.end),
            duration_minutes: main.asleep_minutes.saturating_add(nap_minutes),
            nap_minutes,
            deep_minutes: main.longest.deep_minutes,
            rem_minutes: main.longest.rem_minutes,
            source: main.longest.source.clone(),
            updated_at,
        });
    }

    (nights, session_to_date)
}

/// Derives sleep nights (sorted newest `sleep_date` first) from raw sessions.
pub fn derive_sleep_nights(sessions: &[SleepSession]) -> Vec<SleepNight> {
    derive_with_index(sessions).0
}

/// Derives the `SleepNight` containing `session_id` after merging episodes and naps.
pub fn derive_sleep_night_for_session(
    sessions: &[SleepSession],
    session_id: &str,
) -> Option<SleepNight> {
    let (nights, index) = derive_with_index(sessions);
    let date = index.get(session_id)?;
    nights.into_iter().find(|n| &n.sleep_date == date)
}
