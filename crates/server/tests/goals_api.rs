//! HTTP integration tests for `/v1/goals`: CRUD, scopes, validation, privacy, and live progress.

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

const ALL_SCOPES: &str = "read:health,write:health,read:money,write:money,read:para,write:para,write:plan,read:activity,write:activity";

struct Tokens {
    full: String,
    read_both: String,
    read_health_only: String,
    read_money_only: String,
    write_plan_only: String,
}

async fn server() -> Result<(SocketAddr, Tokens), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 20);
    let (_, full) = issue_token(&conn, "full", &parse_scopes_csv(ALL_SCOPES)?, None, None)?;
    let (_, read_both) = issue_token(
        &conn,
        "rb",
        &parse_scopes_csv("read:health,read:money")?,
        None,
        None,
    )?;
    let (_, read_health_only) =
        issue_token(&conn, "rh", &parse_scopes_csv("read:health")?, None, None)?;
    let (_, read_money_only) =
        issue_token(&conn, "rm", &parse_scopes_csv("read:money")?, None, None)?;
    let (_, write_plan_only) =
        issue_token(&conn, "wp", &parse_scopes_csv("write:plan")?, None, None)?;

    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(AppState::new(conn));
    tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((
        addr,
        Tokens {
            full,
            read_both,
            read_health_only,
            read_money_only,
            write_plan_only,
        },
    ))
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

#[tokio::test]
async fn goals_scopes_validation_and_privacy_safe_errors() -> TestResult {
    let (addr, t) = server().await?;

    // GET requires BOTH read:health and read:money.
    let (st, _) = call(addr, "GET", "/v1/goals", &t.read_health_only, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "GET", "/v1/goals", &t.read_money_only, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "GET", "/v1/goals", &t.write_plan_only, None).await?;
    assert_eq!(st, 403);
    let (st, body) = call(addr, "GET", "/v1/goals", &t.read_both, None).await?;
    assert_eq!(st, 200);
    assert_eq!(serde_json::from_str::<Value>(&body)?["goals"], json!([]));

    // Writes require write:plan.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/g1",
        &t.read_both,
        Some(json!({"title":"T","measure":{"kind":"none"},"steps":[]})),
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "POST", "/v1/goals/g1/complete", &t.read_both, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "DELETE", "/v1/goals/g1", &t.read_both, None).await?;
    assert_eq!(st, 403);

    // Validation errors never echo titles or amounts.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/bad-1",
        &t.full,
        Some(json!({
            "title": "SECRET_GOAL_TITLE",
            "measure": { "kind": "save", "targetSatang": -987654 },
            "steps": []
        })),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("SECRET_GOAL_TITLE"));
    assert!(!body.contains("987654"));

    // Weight range & date ordering checks.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/bad-w",
        &t.full,
        Some(json!({
            "title": "W",
            "measure": { "kind": "weight", "targetKg": 10.0 },
            "steps": []
        })),
    )
    .await?;
    assert_eq!(st, 400);
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/bad-d",
        &t.full,
        Some(json!({
            "title": "D",
            "startDate": "2027-02-01",
            "targetDate": "2027-01-01",
            "measure": { "kind": "none" },
            "steps": []
        })),
    )
    .await?;
    assert_eq!(st, 400);
    // Missing habitId / areaId rejected.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/bad-h",
        &t.full,
        Some(json!({
            "title": "H",
            "measure": { "kind": "habit", "habitId": "no-such-habit" },
            "steps": []
        })),
    )
    .await?;
    assert_eq!(st, 400);
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/bad-a",
        &t.full,
        Some(json!({
            "title": "A",
            "areaId": "no-such-area",
            "measure": { "kind": "none" },
            "steps": []
        })),
    )
    .await?;
    assert_eq!(st, 400);
    // >50 steps rejected.
    let too_many: Vec<Value> = (0..51)
        .map(|i| json!({"id": format!("s{i}"), "title": "step", "done": false}))
        .collect();
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/bad-s",
        &t.full,
        Some(json!({"title": "S", "measure": {"kind": "none"}, "steps": too_many})),
    )
    .await?;
    assert_eq!(st, 400);
    Ok(())
}

#[tokio::test]
async fn goals_crud_status_idempotency_and_live_progress() -> TestResult {
    let (addr, t) = server().await?;
    let today = today_bkk()?;
    let start = today.checked_sub_days(Days::new(10)).ok_or("start")?;
    let target = today.checked_add_days(Days::new(20)).ok_or("target")?;

    // Seed an area, a habit, and weight readings.
    let (st, _) = call(
        addr,
        "POST",
        "/v1/para",
        &t.full,
        Some(json!({"id": "area-health", "slug": "health", "title": "Health", "type": "area"})),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/habits/h-guitar",
        &t.full,
        Some(
            json!({"name": "Guitar", "kind": "nfc", "params": {"tagIds": ["tag-g"]}, "perWeek": 3}),
        ),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = call(
        addr,
        "POST",
        "/v1/health/weight",
        &t.full,
        Some(json!({"deviceId": "scale", "metric": "weight", "valueNum": 72.0, "unit": "kg", "measuredAt": format!("{start}T08:00:00+07:00"), "source": "manual"})),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = call(
        addr,
        "POST",
        "/v1/health/weight",
        &t.full,
        Some(json!({"deviceId": "scale", "metric": "weight", "valueNum": 70.0, "unit": "kg", "measuredAt": format!("{today}T08:00:00+07:00"), "source": "manual"})),
    )
    .await?;
    assert_eq!(st, 201);

    // Create weight goal, spend goal, habit goal, and steps goal.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-w",
        &t.full,
        Some(json!({
            "title": "Reach 68",
            "note": "steady",
            "areaId": "area-health",
            "startDate": start.to_string(),
            "targetDate": target.to_string(),
            "measure": {"kind": "weight", "targetKg": 68.0},
            "steps": [{"id": "s1", "title": "Buy scale", "done": true}]
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let gw: Value = serde_json::from_str(&body)?;
    assert_eq!(gw["goal"]["status"], "active");
    assert_eq!(gw["goal"]["progress"]["percent"], 50);
    assert_eq!(gw["goal"]["progress"]["current"], 70.0);
    assert_eq!(gw["goal"]["progress"]["start"], 72.0);
    assert_eq!(gw["goal"]["progress"]["target"], 68.0);
    assert_eq!(gw["goal"]["progress"]["pace"], "on_track");

    // Complete -> PUT does NOT reset status -> reopen -> drop -> delete.
    let (st, body) = call(addr, "POST", "/v1/goals/g-w/complete", &t.full, None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?["goal"]["status"],
        "done"
    );
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-w",
        &t.full,
        Some(json!({
            "title": "Reach 68 edited",
            "areaId": "area-health",
            "startDate": start.to_string(),
            "targetDate": target.to_string(),
            "measure": {"kind": "weight", "targetKg": 68.0},
            "steps": [{"id": "s1", "title": "Buy scale", "done": true}]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?["goal"]["status"],
        "done"
    );

    let (st, body) = call(addr, "POST", "/v1/goals/g-w/drop", &t.full, None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?["goal"]["status"],
        "dropped"
    );
    let (st, body) = call(addr, "POST", "/v1/goals/g-w/reopen", &t.full, None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?["goal"]["status"],
        "active"
    );

    // Habit goal evaluates via habits service; deleting habit yields no_data.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/g-h",
        &t.full,
        Some(json!({"title": "Practice guitar", "measure": {"kind": "habit", "habitId": "h-guitar"}, "steps": []})),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = call(addr, "DELETE", "/v1/habits/h-guitar", &t.full, None).await?;
    assert_eq!(st, 204);

    // Spend goal matches money month endpoint.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/g-sp",
        &t.full,
        Some(json!({"title": "Monthly cap", "measure": {"kind": "spend", "limitSatang": 1_500_000, "space": "all"}, "steps": []})),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, m_body) = call(addr, "GET", "/v1/money/month?space=all", &t.read_both, None).await?;
    assert_eq!(st, 200);
    let month_spent = serde_json::from_str::<Value>(&m_body)?["spentSatang"]
        .as_i64()
        .ok_or("missing spentSatang")?;

    let (st, list_body) = call(addr, "GET", "/v1/goals", &t.read_both, None).await?;
    assert_eq!(st, 200);
    let goals = serde_json::from_str::<Value>(&list_body)?["goals"]
        .as_array()
        .cloned()
        .ok_or("missing goals")?;
    let gh = goals.iter().find(|g| g["id"] == "g-h").ok_or("g-h")?;
    assert_eq!(gh["progress"]["pace"], "no_data");
    let gsp = goals.iter().find(|g| g["id"] == "g-sp").ok_or("g-sp")?;
    assert_eq!(gsp["progress"]["current"], month_spent);
    assert_eq!(gsp["progress"]["target"], 1_500_000);

    // Soft delete hides goal from list.
    let (st, _) = call(addr, "DELETE", "/v1/goals/g-w", &t.full, None).await?;
    assert_eq!(st, 204);
    let (st, list_body) = call(addr, "GET", "/v1/goals", &t.read_both, None).await?;
    assert_eq!(st, 200);
    let goals = serde_json::from_str::<Value>(&list_body)?["goals"]
        .as_array()
        .cloned()
        .ok_or("missing goals")?;
    assert!(goals.iter().all(|g| g["id"] != "g-w"));
    Ok(())
}

#[tokio::test]
async fn goal_step_due_dates_preserve_on_omit_clear_on_null_and_drive_pace() -> TestResult {
    let (addr, t) = server().await?;
    let today = today_bkk()?;
    let start = today.checked_sub_days(Days::new(10)).ok_or("start")?;
    let yesterday = today.checked_sub_days(Days::new(1)).ok_or("yesterday")?;
    let next_week = today.checked_add_days(Days::new(7)).ok_or("next_week")?;

    // Invalid step dueDate returns 400 without echoing title or invalid date.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-bad-step",
        &t.full,
        Some(json!({
            "title": "SECRET_STEP_GOAL",
            "measure": { "kind": "none" },
            "steps": [{ "id": "s1", "title": "SECRET_STEP_TITLE", "done": false, "dueDate": "2027-02-30" }]
        })),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("SECRET_STEP_GOAL"));
    assert!(!body.contains("SECRET_STEP_TITLE"));
    assert!(!body.contains("2027-02-30"));

    // Empty string is invalid, not a clear.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/goals/g-bad-step",
        &t.full,
        Some(json!({
            "title": "G",
            "measure": { "kind": "none" },
            "steps": [{ "id": "s1", "title": "Step", "done": false, "dueDate": "" }]
        })),
    )
    .await?;
    assert_eq!(st, 400);

    // Create with due dates on both undone steps (future & today) -> on_track even past linear midpoint.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-steps",
        &t.full,
        Some(json!({
            "title": "Ship release",
            "startDate": start.to_string(),
            "targetDate": next_week.to_string(),
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "Spec", "done": false, "dueDate": today.to_string() },
                { "id": "s2", "title": "Launch", "done": false, "dueDate": next_week.to_string() }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let created: Value = serde_json::from_str(&body)?;
    assert_eq!(created["goal"]["steps"][0]["dueDate"], today.to_string());
    assert_eq!(
        created["goal"]["steps"][1]["dueDate"],
        next_week.to_string()
    );
    assert_eq!(created["goal"]["progress"]["pace"], "on_track");

    // Older client omits `dueDate` key on s1 and s2 -> stored dates preserved!
    // Explicit null on s3 (or new step without key) -> omitted in response.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-steps",
        &t.full,
        Some(json!({
            "title": "Ship release",
            "startDate": start.to_string(),
            "targetDate": next_week.to_string(),
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "Spec updated", "done": false },
                { "id": "s2", "title": "Launch", "done": false }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let kept: Value = serde_json::from_str(&body)?;
    assert_eq!(kept["goal"]["steps"][0]["dueDate"], today.to_string());
    assert_eq!(kept["goal"]["steps"][1]["dueDate"], next_week.to_string());

    // Set s1 overdue -> behind.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-steps",
        &t.full,
        Some(json!({
            "title": "Ship release",
            "startDate": start.to_string(),
            "targetDate": next_week.to_string(),
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "Spec updated", "done": false, "dueDate": yesterday.to_string() },
                { "id": "s2", "title": "Launch", "done": false }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let overdue: Value = serde_json::from_str(&body)?;
    assert_eq!(overdue["goal"]["progress"]["pace"], "behind");

    // Explicit null clears dueDate (and key is omitted in JSON output).
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/goals/g-steps",
        &t.full,
        Some(json!({
            "title": "Ship release",
            "startDate": start.to_string(),
            "targetDate": next_week.to_string(),
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "Spec updated", "done": false, "dueDate": null },
                { "id": "s2", "title": "Launch", "done": false }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let cleared: Value = serde_json::from_str(&body)?;
    assert!(cleared["goal"]["steps"][0].get("dueDate").is_none());
    assert_eq!(
        cleared["goal"]["steps"][1]["dueDate"],
        next_week.to_string()
    );
    // s1 now undated, 0/2 done past start -> linear fallback => behind.
    assert_eq!(cleared["goal"]["progress"]["pace"], "behind");
    Ok(())
}
