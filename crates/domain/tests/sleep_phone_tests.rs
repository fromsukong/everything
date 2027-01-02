use chrono::{DateTime, NaiveDate};
use everything_domain::{
    SleepEvent, SleepNight, SleepSignal, estimate_sleep_night, merge_sleep_with_phone,
};
use serde_json::json;

type TestResult = Result<(), Box<dyn std::error::Error>>;

fn ms(rfc3339: &str) -> Result<i64, chrono::ParseError> {
    Ok(DateTime::parse_from_rfc3339(rfc3339)?.timestamp_millis())
}

fn ev(
    device: &str,
    at: &str,
    kind: &str,
    data: serde_json::Value,
) -> Result<SleepEvent, Box<dyn std::error::Error>> {
    let signal = SleepSignal::from_data(kind, &data).ok_or("invalid signal")?;
    Ok(SleepEvent {
        device_id: device.into(),
        at_ms: ms(at)?,
        signal,
    })
}

fn d(s: &str) -> Result<NaiveDate, chrono::ParseError> {
    NaiveDate::parse_from_str(s, "%Y-%m-%d")
}

#[test]
fn estimates_longest_quiet_stretch_between_phone_events() -> TestResult {
    let events = vec![
        ev(
            "phone",
            "2027-01-01T22:50:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
        ev(
            "phone",
            "2027-01-01T23:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T07:00:00+07:00",
            "screen",
            json!({"state": "unlocked"}),
        )?,
        ev(
            "phone",
            "2027-01-02T07:10:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
    ];
    let night = estimate_sleep_night(d("2027-01-02")?, &events).ok_or("expected night")?;
    assert_eq!(night.sleep_date, "2027-01-02");
    assert_eq!(night.source, "phone");
    assert_eq!(night.duration_minutes, 480);
    assert_eq!(night.start_iso, "2027-01-01T16:00:00.000Z");
    assert_eq!(night.end_iso, "2027-01-02T00:00:00.000Z");
    Ok(())
}

#[test]
fn bridges_wake_of_five_minutes_or_less_and_breaks_on_longer() -> TestResult {
    let short_wake = vec![
        ev(
            "phone",
            "2027-01-01T23:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:05:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T07:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    let n1 = estimate_sleep_night(d("2027-01-02")?, &short_wake).ok_or("expected bridged")?;
    assert_eq!(n1.duration_minutes, 475);
    assert_eq!(n1.start_iso, "2027-01-01T16:00:00.000Z");

    let long_wake = vec![
        ev(
            "phone",
            "2027-01-01T23:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:06:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T07:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    let n2 = estimate_sleep_night(d("2027-01-02")?, &long_wake).ok_or("expected split")?;
    assert_eq!(n2.duration_minutes, 294);
    assert_eq!(n2.start_iso, "2027-01-01T19:06:00.000Z");
    Ok(())
}

#[test]
fn requires_phone_tracking_events_both_before_and_after_and_ignores_notifications() -> TestResult {
    assert!(SleepSignal::from_data("notification", &json!({"title": "hi"})).is_none());

    let evening_only = vec![
        ev(
            "phone",
            "2027-01-01T22:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
        ev(
            "phone",
            "2027-01-01T22:10:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
    ];
    assert!(estimate_sleep_night(d("2027-01-02")?, &evening_only).is_none());

    let laptop_only = vec![
        ev(
            "laptop",
            "2027-01-01T23:00:00+07:00",
            "laptop",
            json!({"state": "idle"}),
        )?,
        ev(
            "laptop",
            "2027-01-02T08:00:00+07:00",
            "laptop",
            json!({"state": "active"}),
        )?,
    ];
    assert!(estimate_sleep_night(d("2027-01-02")?, &laptop_only).is_none());

    let too_short = vec![
        ev(
            "phone",
            "2027-01-02T03:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T05:59:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    assert!(estimate_sleep_night(d("2027-01-02")?, &too_short).is_none());
    Ok(())
}

#[test]
fn laptop_active_and_location_travel_count_as_awake_evidence() -> TestResult {
    let events = vec![
        ev(
            "phone",
            "2027-01-01T22:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "laptop",
            "2027-01-01T22:00:00+07:00",
            "laptop",
            json!({"state": "active"}),
        )?,
        ev(
            "laptop",
            "2027-01-01T23:30:00+07:00",
            "laptop",
            json!({"state": "idle"}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:00:00+07:00",
            "location",
            json!({"lat": 13.75, "lon": 100.50, "accuracyM": 15.0}),
        )?,
        ev(
            "phone",
            "2027-01-02T02:15:00+07:00",
            "location",
            json!({"lat": 13.76, "lon": 100.50, "accuracyM": 15.0}),
        )?,
        ev(
            "phone",
            "2027-01-02T07:30:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    let night = estimate_sleep_night(d("2027-01-02")?, &events).ok_or("expected night")?;
    assert_eq!(night.start_iso, "2027-01-01T19:15:00.000Z");
    assert_eq!(night.duration_minutes, 315);
    Ok(())
}

#[test]
fn recorded_sleep_always_wins_over_phone_estimate() -> TestResult {
    let recorded = vec![SleepNight {
        id: "rec-1".into(),
        device_id: "watch".into(),
        sleep_date: "2027-01-02".into(),
        start_iso: "2027-01-01T16:30:00.000Z".into(),
        end_iso: "2027-01-02T00:00:00.000Z".into(),
        duration_minutes: 450,
        nap_minutes: 0,
        deep_minutes: Some(90),
        rem_minutes: Some(100),
        source: "health_connect".into(),
        updated_at: "2027-01-02T00:05:00.000Z".into(),
    }];
    let events = vec![
        ev(
            "phone",
            "2027-01-01T22:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T08:00:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
        ev(
            "phone",
            "2026-12-31T23:00:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-01T06:30:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    let merged = merge_sleep_with_phone(recorded, &[d("2027-01-02")?, d("2027-01-01")?], &events);
    assert_eq!(merged.len(), 2);
    assert_eq!(merged[0].sleep_date, "2027-01-02");
    assert_eq!(merged[0].source, "health_connect");
    assert_eq!(merged[0].duration_minutes, 450);
    assert_eq!(merged[1].sleep_date, "2027-01-01");
    assert_eq!(merged[1].source, "phone");
    assert_eq!(merged[1].duration_minutes, 450);
    Ok(())
}

#[test]
fn location_alone_or_a_phone_left_all_day_gives_no_night() -> TestResult {
    let fix = json!({"lat": 13.75, "lon": 100.50, "accuracyM": 15.0});
    let location_only = vec![
        ev(
            "phone",
            "2027-01-01T18:30:00+07:00",
            "location",
            fix.clone(),
        )?,
        ev("phone", "2027-01-02T13:30:00+07:00", "location", fix)?,
    ];
    assert!(estimate_sleep_night(d("2027-01-02")?, &location_only).is_none());

    let left_alone = vec![
        ev(
            "phone",
            "2027-01-01T18:05:00+07:00",
            "screen",
            json!({"state": "off"}),
        )?,
        ev(
            "phone",
            "2027-01-02T13:55:00+07:00",
            "screen",
            json!({"state": "on"}),
        )?,
    ];
    assert!(estimate_sleep_night(d("2027-01-02")?, &left_alone).is_none());
    Ok(())
}
