//! `GET /v1/activity/timeline` over HTTP, with invented events on a past date.

use chrono::DateTime;
use everything_server::app;
use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

type TestResult = Result<(), Box<dyn std::error::Error>>;

const DATE: &str = "2020-03-02";
const ALL_SCOPES: &str =
    "read:activity,write:activity,write:plan,read:calendar,write:calendar,read:health,write:health";

/// Address, a token that may read everything, one without `read:activity`, and one with only that.
async fn server() -> Result<(SocketAddr, String, String, String), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let (_, writer) = issue_token(&conn, "seed", &parse_scopes_csv(ALL_SCOPES)?, None, None)?;
    let scopes = parse_scopes_csv("read:calendar,read:tasks")?;
    let (_, outsider) = issue_token(&conn, "outsider", &scopes, None, None)?;
    let scopes = parse_scopes_csv("read:activity")?;
    let (_, narrow) = issue_token(&conn, "narrow", &scopes, None, None)?;
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(AppState::new(conn));
    tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((addr, writer, outsider, narrow))
}

async fn call(
    addr: SocketAddr,
    method: &str,
    path: &str,
    token: &str,
    body: Option<Value>,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.map(|v| v.to_string()).unwrap_or_default();
    let request = format!(
        "{method} {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\
         Authorization: Bearer {token}\r\nContent-Type: application/json\r\n\
         Content-Length: {}\r\n\r\n{payload}",
        payload.len()
    );
    stream.write_all(request.as_bytes()).await?;
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).await?;
    let text = String::from_utf8(raw)?;
    let (head, body) = text.split_once("\r\n\r\n").ok_or("invalid HTTP response")?;
    let status = head.split_whitespace().nth(1).ok_or("missing status")?;
    Ok((status.parse()?, body.to_string()))
}

fn clock(hhmm: &str) -> String {
    format!("{DATE}T{hhmm}:00+07:00")
}

fn ms(hhmm: &str) -> Result<i64, chrono::ParseError> {
    Ok(DateTime::parse_from_rfc3339(&clock(hhmm))?.timestamp_millis())
}

fn event(kind: &str, hhmm: &str, data: Value) -> Value {
    json!({
        "id": format!("{kind}-{hhmm}"),
        "kind": kind,
        "occurredAt": clock(hhmm),
        "data": data,
    })
}

fn phone_events() -> Vec<Value> {
    let app =
        json!({ "package": "com.instagram.android", "label": "Instagram", "event": "foreground" });
    let note =
        json!({ "package": "x", "label": "x", "title": "marker-title", "text": "marker-text" });
    let mut events = vec![
        event("app", "08:00", app),
        event("screen", "08:30", json!({ "state": "off" })),
        event("notification", "08:40", note),
        event("screen", "13:55", json!({ "state": "off" })),
        event("screen", "15:05", json!({ "state": "on" })),
        event("screen", "15:50", json!({ "state": "off" })),
        event("screen", "16:40", json!({ "state": "on" })),
        event("screen", "16:45", json!({ "state": "off" })),
        event("screen", "18:00", json!({ "state": "on" })),
    ];
    for minute in 0..15 {
        let lat = 10.0 + f64::from(minute) * 0.001;
        let fix = json!({ "lat": lat, "lon": 20.0, "accuracyM": 8.0, "speedMps": 1.8 });
        events.push(event("location", &format!("10:{minute:02}"), fix));
    }
    events
}

fn laptop_events() -> Vec<Value> {
    let visit = json!({ "url": "https://docs.example.com/invented", "title": "Invented", "browser": "firefox" });
    vec![
        event("laptop", "09:00", json!({ "state": "active" })),
        event("web", "09:05", visit),
        event("laptop", "09:20", json!({ "state": "active" })),
        event("laptop", "09:45", json!({ "state": "locked" })),
    ]
}

async fn seed(addr: SocketAddr, token: &str) -> TestResult {
    for (device, events) in [("phone", phone_events()), ("laptop", laptop_events())] {
        let batch = json!({ "deviceId": device, "events": events });
        let (status, body) = call(addr, "POST", "/v1/activity/batch", token, Some(batch)).await?;
        assert_eq!(status, 200, "{body}");
    }
    let sleep = json!({ "startIso": "2020-03-01T23:00:00+07:00", "endIso": clock("06:30") });
    let (status, body) = call(addr, "POST", "/v1/health/sleep", token, Some(sleep)).await?;
    assert!(status == 200 || status == 201, "{status} {body}");
    let block = json!({
        "id": "block-review",
        "title": "Invented review",
        "startIso": clock("14:00"),
        "endIso": clock("15:00"),
    });
    let (status, body) = call(addr, "POST", "/v1/blocks", token, Some(block)).await?;
    assert_eq!(status, 201, "{body}");
    sync_calendar(addr, token, true).await
}

/// One calendar of the owner's and one more at `other_access`, each with an event.
async fn sync_calendar(addr: SocketAddr, token: &str, mark_own_key: bool) -> TestResult {
    let other_access = if mark_own_key { 700 } else { 200 };
    let calendar = json!({
        "deviceId": "phone",
        "from": DATE,
        "to": DATE,
        "calendars": [
            { "calendarId": 1, "name": "Invented", "color": "#123456", "accessLevel": 700,
              "isKey": mark_own_key },
            { "calendarId": 2, "name": "Colleague", "color": "#654321",
              "accessLevel": other_access },
        ],
        "events": [
            { "calendarId": 1, "eventId": 1, "begin": ms("16:00")?, "end": ms("16:30")?,
              "title": "Invented call" },
            { "calendarId": 2, "eventId": 2, "begin": ms("17:00")?, "end": ms("17:30")?,
              "title": "Someone else" },
        ],
    });
    let path = "/v1/calendar/device-sync";
    let (status, body) = call(addr, "POST", path, token, Some(calendar)).await?;
    assert_eq!(status, 200, "{body}");
    Ok(())
}

#[tokio::test]
async fn timeline_is_derived_from_stored_events_and_plan() -> TestResult {
    let (addr, token, _, _) = server().await?;
    seed(addr, &token).await?;
    let path = format!("/v1/activity/timeline?date={DATE}");
    let (status, body) = call(addr, "GET", &path, &token, None).await?;
    assert_eq!(status, 200, "{body}");
    assert!(
        !body.contains("marker-"),
        "notifications must not be used: {body}"
    );

    let parsed: Value = serde_json::from_str(&body)?;
    let blocks = parsed["blocks"].as_array().ok_or("blocks is not a list")?;
    let known: Vec<(&str, &str, &str, &str, bool)> = blocks
        .iter()
        .filter(|b| b["category"] != "unknown")
        .filter_map(|b| {
            Some((
                b["startIso"].as_str()?.get(11..16)?,
                b["endIso"].as_str()?.get(11..16)?,
                b["category"].as_str()?,
                b["label"].as_str()?,
                b["likely"].as_bool()?,
            ))
        })
        .collect();
    assert_eq!(
        known,
        vec![
            ("00:00", "06:30", "sleep", "Sleep", false),
            ("08:00", "08:30", "social", "Social", false),
            ("09:00", "09:45", "computer", "Computer", false),
            ("10:00", "10:15", "travel", "Travelling", false),
            ("14:00", "15:00", "planned", "Invented review", true),
            ("16:00", "16:30", "planned", "Invented call", true),
        ]
    );
    assert_eq!(blocks[0]["startIso"], clock("00:00"));
    assert_eq!(
        blocks.last().map(|b| b["endIso"].clone()),
        Some(json!("2020-03-03T00:00:00+07:00"))
    );
    let computer = blocks.iter().find(|b| b["category"] == "computer");
    assert_eq!(
        computer.map(|b| b["evidence"].clone()),
        Some(json!(["laptop active 45 min", "docs.example.com"]))
    );

    // With no calendar marked key, writable ones count and read-only ones do not.
    sync_calendar(addr, &token, false).await?;
    let (status, body) = call(addr, "GET", &path, &token, None).await?;
    assert_eq!(status, 200, "{body}");
    assert!(body.contains("Invented call") && !body.contains("Someone else"));
    Ok(())
}

#[tokio::test]
async fn timeline_shows_only_what_the_token_may_read() -> TestResult {
    let (addr, token, _, narrow) = server().await?;
    seed(addr, &token).await?;
    let path = format!("/v1/activity/timeline?date={DATE}");
    let (status, full) = call(addr, "GET", &path, &token, None).await?;
    assert_eq!(status, 200);
    let (status, partial) = call(addr, "GET", &path, &narrow, None).await?;
    assert_eq!(status, 200);
    for category in ["sleep", "planned"] {
        let needle = format!("\"category\":\"{category}\"");
        assert!(full.contains(&needle), "{category} missing: {full}");
        assert!(!partial.contains(&needle), "{category} shown: {partial}");
    }
    Ok(())
}

#[tokio::test]
async fn timeline_needs_read_activity_and_a_valid_date() -> TestResult {
    let (addr, token, outsider, _) = server().await?;
    let path = format!("/v1/activity/timeline?date={DATE}");
    let (status, body) = call(addr, "GET", &path, &outsider, None).await?;
    assert_eq!(status, 403);
    assert!(body.contains("read:activity"), "{body}");

    for bad in ["2020-3-2", "yesterday", "2020-02-30"] {
        let path = format!("/v1/activity/timeline?date={bad}");
        let (status, _) = call(addr, "GET", &path, &token, None).await?;
        assert_eq!(status, 400, "date {bad}");
    }
    let (status, _) = call(addr, "GET", "/v1/activity/timeline", &token, None).await?;
    assert_eq!(status, 400);

    let (status, body) = call(
        addr,
        "GET",
        "/v1/activity/timeline?date=2999-01-01",
        &token,
        None,
    )
    .await?;
    assert_eq!(status, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?,
        json!({ "blocks": [] })
    );
    Ok(())
}
