//! `GET/PUT/DELETE /v1/habits` and phone-estimated nights in `GET /v1/health/summary`.

use chrono::{Days, NaiveDate, Utc};
use everything_domain::local_day_bkk;
use everything_server::app;
use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

type TestResult = Result<(), Box<dyn std::error::Error>>;

const ALL_SCOPES: &str = "read:health,write:health,read:activity,write:activity";

async fn server() -> Result<(SocketAddr, String, String, String), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 22);
    let (_, full) = issue_token(&conn, "full", &parse_scopes_csv(ALL_SCOPES)?, None, None)?;
    let (_, reader) = issue_token(
        &conn,
        "reader",
        &parse_scopes_csv("read:health")?,
        None,
        None,
    )?;
    let (_, none) = issue_token(&conn, "none", &parse_scopes_csv("read:tasks")?, None, None)?;
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(AppState::new(conn));
    tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((addr, full, reader, none))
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

fn today_bkk() -> Result<NaiveDate, Box<dyn std::error::Error>> {
    let s = local_day_bkk(&Utc::now().to_rfc3339())?;
    Ok(NaiveDate::parse_from_str(&s, "%Y-%m-%d")?)
}

fn day_at(date: NaiveDate, hhmm: &str) -> String {
    format!("{date}T{hhmm}:00+07:00")
}

#[tokio::test]
async fn habits_crud_scopes_idempotency_and_privacy_safe_errors() -> TestResult {
    let (addr, full, reader, none) = server().await?;

    let (status, _) = call(addr, "GET", "/v1/habits", &none, None).await?;
    assert_eq!(status, 403);
    let (status, _) = call(
        addr,
        "PUT",
        "/v1/habits/h1",
        &reader,
        Some(json!({"name": "Sunscreen", "kind": "nfc", "params": {"tagIds": []}, "perWeek": 7})),
    )
    .await?;
    assert_eq!(status, 403);

    let (status, body) = call(
        addr,
        "PUT",
        "/v1/habits/bad-1",
        &full,
        Some(json!({"name": "SECRET_HABIT_NAME", "kind": "workout", "params": {"minMinutes": 0}, "perWeek": 7})),
    )
    .await?;
    assert_eq!(status, 400);
    assert!(!body.contains("SECRET_HABIT_NAME"));

    let (status, body) = call(
        addr,
        "PUT",
        "/v1/habits/h-sun",
        &full,
        Some(json!({"name": "Sunscreen", "kind": "nfc", "params": {"tagIds": []}, "perWeek": 7})),
    )
    .await?;
    assert_eq!(status, 201);
    let v: Value = serde_json::from_str(&body)?;
    assert_eq!(v["habit"]["id"], "h-sun");
    assert_eq!(v["habit"]["params"]["tagIds"], json!([]));
    assert_eq!(
        v["habit"]["days"].as_array().ok_or("missing days")?.len(),
        35
    );

    let (status, body) = call(
        addr,
        "PUT",
        "/v1/habits/h-sun",
        &full,
        Some(json!({"name": "Sunscreen", "kind": "nfc", "params": {"tagIds": ["tag-01"]}, "perWeek": 7})),
    )
    .await?;
    assert_eq!(status, 200);
    let v: Value = serde_json::from_str(&body)?;
    assert_eq!(v["habit"]["params"]["tagIds"], json!(["tag-01"]));

    let (status, _) = call(addr, "DELETE", "/v1/habits/h-sun", &full, None).await?;
    assert_eq!(status, 204);
    let (status, body) = call(addr, "GET", "/v1/habits?days=7", &reader, None).await?;
    assert_eq!(status, 200);
    let list: Value = serde_json::from_str(&body)?;
    assert_eq!(list["habits"], json!([]));

    let (status, _) = call(addr, "DELETE", "/v1/habits/h-sun", &full, None).await?;
    assert_eq!(status, 204);
    Ok(())
}

#[tokio::test]
async fn evaluates_nfc_workout_steps_dedupe_and_phone_sleep() -> TestResult {
    let (addr, full, reader, _) = server().await?;
    let today = today_bkk()?;
    let d1 = today.checked_sub_days(Days::new(1)).ok_or("d1")?;
    let d2 = today.checked_sub_days(Days::new(2)).ok_or("d2")?;

    let batch1 = json!({
        "deviceId": "phone-a",
        "events": [
            {
                "id": "nfc-d2",
                "kind": "nfc",
                "occurredAt": day_at(d2, "08:00"),
                "data": { "tagId": "sun-tag" }
            },
            {
                "id": "ex-d1",
                "kind": "exercise",
                "occurredAt": day_at(d1, "17:00"),
                "data": { "startAt": day_at(d1, "17:00"), "endAt": day_at(d1, "17:30"), "type": "running" }
            },
            {
                "id": "steps-same-id",
                "kind": "steps",
                "occurredAt": day_at(d1, "09:00"),
                "data": { "startAt": day_at(d1, "09:00"), "endAt": day_at(d1, "09:15"), "count": 4000 }
            },
            { "id": "s-off", "kind": "screen", "occurredAt": day_at(d2, "23:00"), "data": { "state": "off" } },
            { "id": "s-on", "kind": "screen", "occurredAt": day_at(d1, "07:00"), "data": { "state": "on" } }
        ]
    });
    let (st, _) = call(addr, "POST", "/v1/activity/batch", &full, Some(batch1)).await?;
    assert_eq!(st, 200);

    let batch2 = json!({
        "deviceId": "phone-b",
        "events": [
            {
                "id": "steps-same-id",
                "kind": "steps",
                "occurredAt": day_at(d1, "09:00"),
                "data": { "startAt": day_at(d1, "09:00"), "endAt": day_at(d1, "09:15"), "count": 4000 }
            }
        ]
    });
    let (st, _) = call(addr, "POST", "/v1/activity/batch", &full, Some(batch2)).await?;
    assert_eq!(st, 200);

    for (id, body) in [
        (
            "h-nfc",
            json!({"name": "Sun", "kind": "nfc", "params": {"tagIds": ["sun-tag"]}, "perWeek": 7}),
        ),
        (
            "h-ex",
            json!({"name": "Move", "kind": "workout", "params": {"minMinutes": 20}, "perWeek": 7}),
        ),
        (
            "h-st",
            json!({"name": "Walk", "kind": "steps", "params": {"minSteps": 6000}, "perWeek": 7}),
        ),
        (
            "h-sl",
            json!({"name": "Sleep", "kind": "sleep", "params": {"minHours": 7, "bedBefore": "00:30"}, "perWeek": 7}),
        ),
    ] {
        let (st, _) = call(addr, "PUT", &format!("/v1/habits/{id}"), &full, Some(body)).await?;
        assert_eq!(st, 201);
    }

    let (st, body) = call(addr, "GET", "/v1/habits?days=5", &reader, None).await?;
    assert_eq!(st, 200);
    let parsed: Value = serde_json::from_str(&body)?;
    let habits = parsed["habits"].as_array().ok_or("missing habits")?;
    let by_id = |id: &str| {
        habits
            .iter()
            .find(|h| h["id"] == id)
            .ok_or("habit not found")
    };
    assert_eq!(by_id("h-nfc")?["days"][2]["state"], "done");
    assert_eq!(by_id("h-ex")?["days"][3]["state"], "done");
    assert_eq!(by_id("h-st")?["days"][3]["state"], "before");
    assert_eq!(by_id("h-sl")?["days"][3]["state"], "before");

    let (st, sum_body) = call(addr, "GET", "/v1/health/summary", &reader, None).await?;
    assert_eq!(st, 200);
    let sum: Value = serde_json::from_str(&sum_body)?;
    let nights = sum["sleepNights"].as_array().ok_or("missing nights")?;
    let d1_night = nights
        .iter()
        .find(|n| n["sleepDate"] == d1.to_string())
        .ok_or("missing d1 night")?;
    assert_eq!(d1_night["source"], "phone");
    assert_eq!(d1_night["durationMinutes"], 480);

    let (st, _) = call(
        addr,
        "POST",
        "/v1/health/sleep",
        &full,
        Some(json!({
            "deviceId": "watch",
            "externalId": "rec-d1",
            "startIso": day_at(d2, "23:30"),
            "endIso": day_at(d1, "06:30"),
            "source": "health_connect"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, sum_body) = call(addr, "GET", "/v1/health/summary", &reader, None).await?;
    assert_eq!(st, 200);
    let sum: Value = serde_json::from_str(&sum_body)?;
    let d1_night = sum["sleepNights"]
        .as_array()
        .ok_or("missing nights")?
        .iter()
        .find(|n| n["sleepDate"] == d1.to_string())
        .ok_or("missing d1 night")?;
    assert_eq!(d1_night["source"], "health_connect");
    assert_eq!(d1_night["durationMinutes"], 420);
    Ok(())
}
