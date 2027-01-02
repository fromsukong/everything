use everything_domain::{
    ActivityRecord, PlannedItem, PlannedSource, Signal, TimelineBlock, TimelineCategory,
    TimelineInput, derive_timeline, web_domain,
};
use serde_json::{Value, json};

const HOUR: i64 = 3_600_000;
const MINUTE: i64 = 60_000;
/// An arbitrary Bangkok midnight.
const DAY0: i64 = 1_000 * 24 * HOUR - 7 * HOUR;

fn at(hour: i64, minute: i64) -> i64 {
    DAY0 + hour * HOUR + minute * MINUTE
}

fn event(device: &str, at_ms: i64, kind: &str, data: Value) -> ActivityRecord {
    let signal = Signal::from_data(kind, &data);
    assert!(signal.is_some(), "payload of kind {kind} must parse");
    ActivityRecord {
        device_id: device.to_string(),
        at_ms,
        // Never reached after the assert; keeps the test free of `unwrap`.
        signal: signal.unwrap_or(Signal::Screen { on: false }),
    }
}

fn app(at_ms: i64, package: &str, label: &str, state: &str) -> ActivityRecord {
    let data = json!({ "package": package, "label": label, "event": state });
    event("phone", at_ms, "app", data)
}

fn open(at_ms: i64, package: &str, label: &str) -> ActivityRecord {
    app(at_ms, package, label, "foreground")
}

fn close(at_ms: i64, package: &str) -> ActivityRecord {
    app(at_ms, package, "ignored", "background")
}

fn screen(at_ms: i64, state: &str) -> ActivityRecord {
    event("phone", at_ms, "screen", json!({ "state": state }))
}

fn laptop(at_ms: i64, state: &str) -> ActivityRecord {
    event("laptop", at_ms, "laptop", json!({ "state": state }))
}

fn web(at_ms: i64, url: &str) -> ActivityRecord {
    let data = json!({ "url": url, "title": "Invented page", "browser": "firefox" });
    event("laptop", at_ms, "web", data)
}

/// A fix `north_m` metres north of an invented origin.
fn fix(at_ms: i64, north_m: f64, accuracy_m: f64, speed_mps: Option<f64>) -> ActivityRecord {
    let lat = 10.0 + north_m / 111_195.0;
    let data = json!({ "lat": lat, "lon": 20.0, "accuracyM": accuracy_m, "speedMps": speed_mps });
    event("phone", at_ms, "location", data)
}

fn plan(title: &str, start_ms: i64, end_ms: i64) -> PlannedItem {
    PlannedItem {
        title: title.to_string(),
        start_ms,
        end_ms,
        source: PlannedSource::Block,
    }
}

fn input(records: Vec<ActivityRecord>) -> TimelineInput {
    TimelineInput {
        day_start_ms: DAY0,
        now_ms: DAY0 + 72 * HOUR,
        records,
        sleep: Vec::new(),
        planned: Vec::new(),
    }
}

/// `(start minute, end minute, label)` of every block that is not unknown.
fn known(blocks: &[TimelineBlock]) -> Vec<(i64, i64, &str)> {
    blocks
        .iter()
        .filter(|b| b.category != TimelineCategory::Unknown)
        .map(|b| {
            let minute = |ms: i64| (ms - DAY0) / MINUTE;
            (minute(b.start_ms), minute(b.end_ms), b.label.as_str())
        })
        .collect()
}

#[test]
fn a_day_without_evidence_is_one_unknown_block() {
    let blocks = derive_timeline(&input(Vec::new()));
    assert_eq!(blocks.len(), 1);
    assert_eq!(blocks[0].category, TimelineCategory::Unknown);
    assert_eq!(
        (blocks[0].start_ms, blocks[0].end_ms),
        (DAY0, DAY0 + 24 * HOUR)
    );
    assert!(blocks[0].evidence.is_empty() && !blocks[0].likely);
}

#[test]
fn nothing_is_derived_for_the_future() {
    let mut day = input(Vec::new());
    day.planned = vec![plan("Later", at(15, 0), at(16, 0))];
    day.sleep = vec![(at(23, 0), at(31, 0))];
    day.now_ms = DAY0 - HOUR;
    assert!(derive_timeline(&day).is_empty());

    day.now_ms = at(10, 20) + 30_000;
    let blocks = derive_timeline(&day);
    assert_eq!(blocks.iter().map(|b| b.end_ms).max(), Some(at(10, 20)));
}

#[test]
fn a_short_current_slot_is_dropped_unless_it_extends_its_neighbour() {
    let records = vec![
        open(at(10, 0), "com.instagram.android", "Instagram"),
        screen(at(10, 15), "off"),
    ];
    let mut day = input(records);
    day.now_ms = at(10, 20);
    // 10:15-10:20 is unknown, differs from its neighbour and is under 10 minutes.
    let blocks = derive_timeline(&day);
    assert_eq!(blocks.last().map(|b| b.end_ms), Some(at(10, 15)));
    // The same five minutes are kept when they only extend an unknown block.
    day.records.clear();
    assert_eq!(
        derive_timeline(&day).last().map(|b| b.end_ms),
        Some(at(10, 20))
    );
}

#[test]
fn sleep_wins_over_phone_use() {
    let mut day = input(vec![
        open(at(1, 0), "com.google.android.youtube", "YouTube"),
        screen(at(1, 30), "off"),
    ]);
    day.sleep = vec![(at(-1, 0), at(6, 0))];
    let blocks = derive_timeline(&day);
    assert_eq!(known(&blocks), vec![(0, 360, "Sleep")]);
    assert_eq!(blocks[0].evidence, vec!["sleep record"]);
}

#[test]
fn phone_use_needs_half_a_slot_and_is_named_by_its_dominant_app() {
    let day = input(vec![
        // 7 minutes: not enough.
        open(at(9, 0), "com.instagram.android", "Instagram"),
        screen(at(9, 7), "off"),
        screen(at(9, 59), "on"),
        // 10:00-10:15 LINE for 9 minutes, Instagram for 3.
        open(at(10, 0), "jp.naver.line.android", "LINE"),
        open(at(10, 9), "com.instagram.android", "Instagram"),
        screen(at(10, 12), "off"),
        // 10:15-10:30 another chat app: same category, so the block continues.
        screen(at(10, 15), "on"),
        open(at(10, 15), "com.whatsapp", "WhatsApp"),
        screen(at(10, 30), "off"),
    ]);
    let blocks = derive_timeline(&day);
    assert_eq!(known(&blocks), vec![(600, 630, "Chat")]);
    let chat = blocks.iter().find(|b| b.category == TimelineCategory::Chat);
    assert_eq!(
        chat.map(|b| b.evidence.clone()),
        Some(vec![
            "WhatsApp 15 min".to_string(),
            "LINE 9 min".to_string(),
            "Instagram 3 min".to_string(),
        ])
    );
}

#[test]
fn an_unknown_app_keeps_its_label_and_closing_events_end_it() {
    let day = input(vec![
        open(at(8, 0), "com.example.sudoku", "Sudoku"),
        close(at(8, 30), "com.example.sudoku"),
        screen(at(12, 0), "off"),
    ]);
    let blocks = derive_timeline(&day);
    assert_eq!(known(&blocks), vec![(480, 510, "Sudoku")]);
    let block = blocks.iter().find(|b| b.label == "Sudoku");
    assert_eq!(block.map(|b| b.category), Some(TimelineCategory::Other));
}

#[test]
fn an_open_app_lasts_only_as_far_as_there_is_evidence() {
    // Nothing else was ever heard from the phone.
    let day = input(vec![open(at(8, 0), "com.android.chrome", "Chrome")]);
    assert!(known(&derive_timeline(&day)).is_empty());

    // A later fix shows the phone was alive until 08:30, and no longer.
    let day = input(vec![
        open(at(8, 0), "com.android.chrome", "Chrome"),
        fix(at(8, 30), 0.0, 10.0, None),
    ]);
    assert_eq!(known(&derive_timeline(&day)), vec![(480, 510, "Browsing")]);

    // A missing close does not fill the whole day.
    let day = input(vec![
        open(at(8, 0), "com.android.chrome", "Chrome"),
        screen(at(20, 0), "off"),
    ]);
    assert_eq!(known(&derive_timeline(&day)), vec![(480, 720, "Browsing")]);
}

#[test]
fn app_opened_before_midnight_carries_into_the_day() {
    let day = input(vec![
        open(at(-1, 30), "com.netflix.mediaclient", "Netflix"),
        screen(at(0, 30), "off"),
    ]);
    assert_eq!(known(&derive_timeline(&day)), vec![(0, 30, "Video")]);
}

#[test]
fn one_phone_does_not_close_another() {
    let other = |state: &str, at_ms| event("tablet", at_ms, "screen", json!({ "state": state }));
    let day = input(vec![
        open(at(8, 0), "com.google.android.youtube", "YouTube"),
        other("off", at(8, 1)),
        screen(at(9, 0), "off"),
    ]);
    assert_eq!(known(&derive_timeline(&day)), vec![(480, 540, "Video")]);
}

#[test]
fn laptop_activity_shows_the_dominant_domains() {
    let day = input(vec![
        laptop(at(13, 0), "active"),
        web(at(13, 1), "https://www.example.org/a"),
        web(at(13, 2), "https://docs.example.com/b"),
        web(at(13, 20), "https://docs.example.com/c"),
        laptop(at(13, 45), "locked"),
    ]);
    let blocks = derive_timeline(&day);
    assert_eq!(known(&blocks), vec![(780, 825, "Computer")]);
    let block = blocks
        .iter()
        .find(|b| b.category == TimelineCategory::Computer);
    assert_eq!(
        block.map(|b| b.evidence.clone()),
        Some(vec![
            "laptop active 45 min".to_string(),
            "docs.example.com".to_string(),
            "example.org".to_string(),
        ])
    );
}

#[test]
fn a_laptop_that_never_said_it_stopped_is_not_trusted_for_long() {
    // Suspended while active: the next report comes nine hours later.
    let day = input(vec![laptop(at(9, 0), "active"), laptop(at(18, 0), "idle")]);
    assert_eq!(known(&derive_timeline(&day)), vec![(540, 570, "Computer")]);

    // Page visits keep proving it was in use.
    let day = input(vec![
        laptop(at(9, 0), "active"),
        web(at(9, 20), "https://example.com/"),
        laptop(at(13, 0), "idle"),
    ]);
    assert_eq!(known(&derive_timeline(&day)), vec![(540, 585, "Computer")]);

    // A session still in progress counts up to its last heartbeat.
    let beats = (0..8).map(|i| laptop(at(9, i * 15), "active"));
    let day = input(beats.collect());
    assert_eq!(known(&derive_timeline(&day)), vec![(540, 645, "Computer")]);
}

#[test]
fn travel_needs_real_movement() {
    let moving = (0..15).map(|i| fix(at(7, i), i as f64 * 100.0, 10.0, Some(1.7)));
    let blocks = derive_timeline(&input(moving.collect()));
    assert_eq!(known(&blocks), vec![(420, 435, "Travelling")]);
    let block = blocks
        .iter()
        .find(|b| b.category == TimelineCategory::Travel);
    assert_eq!(
        block.map(|b| b.evidence.clone()),
        Some(vec!["moved 1.4 km".to_string()])
    );

    // GPS jitter around one spot.
    let jitter = (0..15).map(|i| fix(at(7, i), (i % 2) as f64 * 60.0, 30.0, Some(0.2)));
    assert!(known(&derive_timeline(&input(jitter.collect()))).is_empty());

    // Wildly inaccurate fixes are not movement.
    let vague = (0..15).map(|i| fix(at(7, i), i as f64 * 400.0, 900.0, Some(9.0)));
    assert!(known(&derive_timeline(&input(vague.collect()))).is_empty());

    // Two fast fixes count over a shorter distance.
    let fast = vec![
        fix(at(7, 0), 0.0, 10.0, Some(8.0)),
        fix(at(7, 1), 150.0, 10.0, Some(8.0)),
    ];
    assert_eq!(
        known(&derive_timeline(&input(fast))),
        vec![(420, 435, "Travelling")]
    );
}

#[test]
fn a_plan_is_only_likely_while_the_phone_is_seen_idle() {
    let mut day = input(vec![screen(at(13, 50), "off"), screen(at(15, 10), "on")]);
    day.planned = vec![plan("Invented review", at(14, 0), at(15, 0))];
    let blocks = derive_timeline(&day);
    assert_eq!(known(&blocks), vec![(840, 900, "Invented review")]);
    let block = blocks.iter().find(|b| b.likely);
    assert_eq!(
        block.map(|b| (b.category, b.evidence.clone())),
        Some((
            TimelineCategory::Planned,
            vec!["planned block".to_string(), "phone idle".to_string()]
        ))
    );

    // No usage data at all: the plan alone is not evidence.
    day.records.clear();
    assert!(known(&derive_timeline(&day)).is_empty());

    // Events inside the planned time show the phone was still recording.
    day.records = vec![
        screen(at(10, 0), "off"),
        screen(at(13, 5), "on"),
        screen(at(13, 6), "off"),
        screen(at(16, 30), "on"),
    ];
    day.planned = vec![plan("Invented review", at(13, 0), at(14, 0))];
    assert_eq!(
        known(&derive_timeline(&day)),
        vec![(780, 840, "Invented review")]
    );
    day.planned = vec![plan("Invented review", at(14, 0), at(15, 0))];

    // Tracking silent for hours on either side: idle cannot be told from off.
    day.records = vec![screen(at(9, 0), "off"), screen(at(19, 0), "on")];
    assert!(known(&derive_timeline(&day)).is_empty());
}

#[test]
fn observed_activity_beats_the_plan() {
    let mut day = input(vec![
        screen(at(13, 59), "on"),
        open(at(14, 0), "com.reddit.frontpage", "Reddit"),
        screen(at(14, 30), "off"),
        screen(at(15, 10), "on"),
    ]);
    day.planned = vec![plan("Invented review", at(14, 0), at(15, 0))];
    assert_eq!(
        known(&derive_timeline(&day)),
        vec![(840, 870, "Social"), (870, 900, "Invented review")]
    );
}

#[test]
fn payloads_outside_the_contract_are_ignored() {
    let note = json!({ "package": "a", "label": "A", "title": "x", "text": "y" });
    assert!(Signal::from_data("notification", &note).is_none());
    assert!(Signal::from_data("app", &json!({ "package": "a", "event": "paused" })).is_none());
    assert!(Signal::from_data("location", &json!({ "lat": "1", "lon": 2 })).is_none());
    assert!(Signal::from_data("web", &json!({ "url": "file:///tmp/a" })).is_none());
    assert_eq!(
        web_domain("https://user@WWW.Example.com:8443/a?b#c").as_deref(),
        Some("example.com")
    );
    assert_eq!(web_domain("http://[::1]:80/x").as_deref(), Some("::1"));
    assert_eq!(web_domain("about:blank"), None);
}
