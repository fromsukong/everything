//! One collection pass: sample, read history, queue, save the cursor, upload.

use crate::activity::history::{self, Profile, Visit};
use crate::activity::sanitize::{clean_title, clean_url};
use crate::activity::state::{Sample, transition};
use crate::activity::store::{ProfileCursor, Store};
use crate::activity::upload::{Uploaded, upload};
use chrono::{DateTime, Utc};
use everything_client::{ActivityEvent, ActivityPayload, EverythingClient, LaptopState};
use everything_domain::format_bkk_iso;
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::io;
use std::path::{Path, PathBuf};
use uuid::Uuid;

const FIRST_RUN_LOOKBACK_US: i64 = 7 * 24 * 60 * 60 * 1_000_000;

/// Everything a pass reads from the machine, so tests can point it at a temp dir.
#[derive(Debug)]
pub(crate) struct Dirs {
    pub(crate) home: PathBuf,
    pub(crate) config_home: PathBuf,
    /// Where the cursor and queue live.
    pub(crate) state: PathBuf,
    pub(crate) machine_id: Option<String>,
}

impl Dirs {
    pub(crate) fn from_env() -> Result<Self, String> {
        // XDG says relative values are to be ignored.
        let var = |key: &str| {
            std::env::var_os(key)
                .map(PathBuf::from)
                .filter(|path| path.is_absolute())
        };
        let home = var("HOME").ok_or("HOME is not set")?;
        Ok(Self {
            config_home: var("XDG_CONFIG_HOME").unwrap_or_else(|| home.join(".config")),
            state: var("XDG_STATE_HOME")
                .unwrap_or_else(|| home.join(".local/state"))
                .join("everything/activity"),
            machine_id: std::fs::read_to_string("/etc/machine-id").ok(),
            home,
        })
    }
}

/// Counts only: nothing here may carry a URL or a title.
#[derive(Debug, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Report {
    pub(crate) device_id: String,
    /// `None` when no GNOME session answered.
    pub(crate) state: Option<LaptopState>,
    pub(crate) state_changed: bool,
    pub(crate) web_new: usize,
    /// Browser names whose history could not be read this time.
    pub(crate) unreadable: Vec<&'static str>,
    #[serde(flatten)]
    pub(crate) uploaded: Uploaded,
}

/// A stable id that does not expose `/etc/machine-id`.
fn new_device_id(machine_id: Option<&str>) -> String {
    match machine_id.map(str::trim).filter(|id| !id.is_empty()) {
        Some(id) => {
            let digest = Sha256::digest(format!("everything-activity:{id}"));
            let hex = hex::encode(digest);
            format!("laptop-{}", hex.chars().take(16).collect::<String>())
        }
        None => format!("laptop-{}", Uuid::new_v4().simple()),
    }
}

fn event(seed: &str, time: DateTime<Utc>, payload: ActivityPayload) -> Option<ActivityEvent> {
    Some(ActivityEvent {
        id: Uuid::new_v5(&Uuid::NAMESPACE_URL, seed.as_bytes()).to_string(),
        occurred_at: format_bkk_iso(time.fixed_offset()).ok()?,
        payload,
    })
}

fn web_event(device: &str, key: &str, browser: &str, visit: &Visit) -> Option<ActivityEvent> {
    let url = clean_url(&visit.url)?;
    let title = clean_title(&visit.title, &visit.url);
    let seed = format!(
        "everything:web:{device}:{key}:{}:{}",
        visit.id, visit.time_us
    );
    let payload = ActivityPayload::Web {
        url,
        title,
        browser: browser.to_string(),
    };
    event(
        &seed,
        DateTime::from_timestamp_micros(visit.time_us)?,
        payload,
    )
}

type ProfileRead = (Vec<ActivityEvent>, ProfileCursor);

/// New events from one profile, or `None` when its database is unchanged.
fn read_profile(
    profile: &Profile,
    scratch: &Path,
    device: &str,
    key: &str,
    mut cursor: ProfileCursor,
    now_us: i64,
) -> Result<Option<ProfileRead>, Box<dyn std::error::Error>> {
    let stamp = history::stamp(&profile.db);
    if stamp == cursor.stamp {
        return Ok(None);
    }
    let copy = history::copy_snapshot(&profile.db, scratch)?;
    let (visits, max_id) = history::read_visits(
        &copy,
        profile.engine,
        cursor.floor_us,
        cursor.last_id,
        cursor.last_us,
    )?;
    let events = visits
        .iter()
        .filter_map(|visit| web_event(device, key, profile.browser, visit))
        .collect();
    cursor.last_id = max_id;
    // A future-dated visit must not hide the ones that follow it.
    let newest = visits.iter().map(|v| v.time_us.min(now_us)).max();
    cursor.last_us = newest.map_or(cursor.last_us, |t| t.max(cursor.last_us));
    cursor.stamp = stamp;
    Ok(Some((events, cursor)))
}

/// Runs one pass. The client is only needed when something is waiting to be sent.
pub(crate) fn run_pass(
    dirs: &Dirs,
    sample: Option<Sample>,
    now: DateTime<Utc>,
    client: impl FnOnce() -> Result<EverythingClient, String>,
) -> io::Result<Report> {
    let store = Store::open(&dirs.state)?;
    let mut cursor = store.load_cursor()?;
    if cursor.device_id.is_empty() {
        cursor.device_id = new_device_id(dirs.machine_id.as_deref());
    }
    let device = cursor.device_id.clone();
    let mut report = Report {
        device_id: device.clone(),
        ..Report::default()
    };
    let mut events = Vec::new();

    if let Some(sample) = sample {
        if let Some(next) = transition(cursor.laptop, sample, now.timestamp_millis())
            && let Some(time) = DateTime::from_timestamp_millis(next.occurred_ms)
            && let Some(event) = event(
                &format!(
                    "everything:laptop:{device}:{}:{:?}",
                    next.occurred_ms, next.state
                ),
                time,
                ActivityPayload::Laptop { state: next.state },
            )
        {
            events.push(event);
            report.state_changed = cursor.laptop.map(|c| c.state) != Some(next.state);
            cursor.laptop = Some(next);
        }
        report.state = cursor.laptop.map(|c| c.state);
    }

    let scratch = store.scratch()?;
    let now_us = now.timestamp_micros();
    for profile in history::discover(&dirs.home, &dirs.config_home) {
        let path = profile.db.strip_prefix(&dirs.home).unwrap_or(&profile.db);
        let key = format!("{}:{}", profile.browser, path.to_string_lossy());
        let known = cursor.profiles.get(&key).cloned();
        let start = known.unwrap_or_else(|| ProfileCursor {
            floor_us: now_us.saturating_sub(FIRST_RUN_LOOKBACK_US),
            ..ProfileCursor::default()
        });
        match read_profile(&profile, scratch.path(), &device, &key, start, now_us) {
            Ok(Some((found, next))) => {
                report.web_new += found.len();
                events.extend(found);
                cursor.profiles.insert(key, next);
            }
            Ok(None) => {}
            // The cursor stays put, so the next pass tries again.
            Err(_) => report.unreadable.push(profile.browser),
        }
    }
    drop(scratch);

    // Queue first: a crash in between only re-reads rows, and their ids repeat.
    store.enqueue(&events)?;
    store.save_cursor(&cursor)?;
    report.uploaded = upload(&store, &device, client)?;
    Ok(report)
}
