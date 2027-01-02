use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db;
use everything_server::features::activity::dto::{
    ActivityBatchBody, ActivityEventView, ValidatedActivityEvent,
};
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::middleware::tokens::grant_scopes;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

async fn spawn_test_server(
    state: AppState,
) -> Result<std::net::SocketAddr, Box<dyn std::error::Error>> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    tokio::spawn(async move {
        let _ = axum::serve(listener, app::build_router(state)).await;
    });
    Ok(addr)
}

async fn send_http(
    addr: std::net::SocketAddr,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&str>,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.unwrap_or("");
    let auth_header = token
        .map(|t| format!("Authorization: Bearer {t}\r\n"))
        .unwrap_or_default();
    let content_headers = if body.is_some() {
        format!(
            "Content-Type: application/json\r\nContent-Length: {}\r\n",
            payload.len()
        )
    } else {
        "Content-Length: 0\r\n".to_string()
    };
    let req = format!(
        "{method} {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n{auth_header}{content_headers}\r\n{payload}"
    );
    stream.write_all(req.as_bytes()).await?;
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).await?;
    let text = String::from_utf8(raw)?;
    let (head, resp_body) = text.split_once("\r\n\r\n").ok_or("invalid HTTP response")?;
    let status: u16 = head
        .lines()
        .next()
        .and_then(|line| line.split_whitespace().nth(1))
        .ok_or("missing status code")?
        .parse()?;
    Ok((status, resp_body.to_string()))
}

#[test]
fn v11_migration_from_v10_creates_table_and_indexes() -> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE money_budgets (
           space TEXT PRIMARY KEY,
           amount_satang INTEGER NOT NULL,
           updated_at TEXT NOT NULL
         );
         INSERT INTO money_budgets VALUES ('home', 100000, '2027-01-01T00:00:00Z');
         PRAGMA user_version = 10;",
    )?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 21);

    let budget_count: i64 =
        conn.query_row("SELECT COUNT(*) FROM money_budgets", [], |r| r.get(0))?;
    assert_eq!(budget_count, 1);

    let cols: Vec<(String, i64)> = {
        let mut stmt = conn.prepare("PRAGMA table_info(activity_events)")?;
        stmt.query_map([], |r| Ok((r.get::<_, String>(1)?, r.get::<_, i64>(5)?)))?
            .collect::<Result<Vec<_>, _>>()?
    };
    let names: Vec<&str> = cols.iter().map(|(n, _)| n.as_str()).collect();
    assert_eq!(
        names,
        vec![
            "device_id",
            "id",
            "kind",
            "occurred_at",
            "occurred_ms",
            "data_json",
            "received_at",
        ]
    );
    let pk_cols: Vec<(&str, i64)> = cols
        .iter()
        .filter(|(_, pk)| *pk > 0)
        .map(|(n, pk)| (n.as_str(), *pk))
        .collect();
    assert_eq!(pk_cols, vec![("device_id", 1), ("id", 2)]);

    let indexes: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT name FROM sqlite_master
             WHERE type = 'index' AND tbl_name = 'activity_events' AND name LIKE 'idx_%'
             ORDER BY name",
        )?;
        stmt.query_map([], |r| r.get(0))?
            .collect::<Result<Vec<_>, _>>()?
    };
    assert_eq!(
        indexes,
        vec!["idx_activity_events_kind_ms", "idx_activity_events_ms"]
    );
    Ok(())
}

#[test]
fn debug_redacts_activity_payloads() -> Result<(), Box<dyn std::error::Error>> {
    let body: ActivityBatchBody = serde_json::from_value(json!({
        "deviceId": "dev-a",
        "events": [{
            "id": "e1",
            "kind": "notification",
            "occurredAt": "2027-01-02T11:00:00+07:00",
            "data": { "title": "SECRET_TITLE", "text": "SECRET_TEXT", "lat": 12.3456 }
        }]
    }))?;
    let body_dbg = format!("{body:?}");
    assert!(!body_dbg.contains("SECRET_TITLE"));
    assert!(!body_dbg.contains("SECRET_TEXT"));
    assert!(!body_dbg.contains("12.3456"));

    let view = ActivityEventView {
        id: "e1".to_string(),
        kind: "notification".to_string(),
        occurred_at: "2027-01-02T11:00:00+07:00".to_string(),
        data: json!({ "title": "SECRET_VIEW", "lon": 98.7654 }),
    };
    let view_dbg = format!("{view:?}");
    assert!(!view_dbg.contains("SECRET_VIEW"));
    assert!(!view_dbg.contains("98.7654"));

    let validated = ValidatedActivityEvent {
        id: "e1".to_string(),
        kind: "location".to_string(),
        occurred_at: "2027-01-02T11:00:00+07:00".to_string(),
        occurred_ms: 0,
        data_json: r#"{"lat":12.3456,"lon":98.7654}"#.to_string(),
    };
    let val_dbg = format!("{validated:?}");
    assert!(!val_dbg.contains("12.3456"));
    assert!(!val_dbg.contains("98.7654"));
    Ok(())
}

#[tokio::test]
async fn activity_scopes_binding_and_grant_scope() -> Result<(), Box<dyn std::error::Error>> {
    let parsed = parse_scopes_csv("read:activity,write:activity")?;
    assert_eq!(
        parsed,
        vec![TokenScope::ReadActivity, TokenScope::WriteActivity]
    );

    let state = AppState::new(db::open_in_memory()?);
    let (_, other_tok) = state
        .write(|c| issue_token(c, "tasks-only", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (read_id, read_tok) = state
        .write(|c| issue_token(c, "act-read", &[TokenScope::ReadActivity], None, None))
        .await?;
    let (_, bound_tok) = state
        .write(|c| {
            issue_token(
                c,
                "phone-a",
                &[TokenScope::WriteActivity],
                Some("device-a"),
                None,
            )
        })
        .await?;
    let (_, unbound_tok) = state
        .write(|c| {
            issue_token(
                c,
                "desktop",
                &[TokenScope::WriteActivity, TokenScope::ReadActivity],
                None,
                None,
            )
        })
        .await?;

    let addr = spawn_test_server(state.clone()).await?;
    let sample_batch = json!({
        "deviceId": "device-a",
        "events": [{
            "id": "evt-1",
            "kind": "screen",
            "occurredAt": "2027-01-02T11:00:00+07:00",
            "data": { "state": "on" }
        }]
    })
    .to_string();

    // Unauthenticated -> 401.
    let (st, _) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        None,
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 401);
    let (st, _) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02",
        None,
        None,
    )
    .await?;
    assert_eq!(st, 401);

    // Wrong scopes -> 403.
    let (st, _) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&other_tok),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02",
        Some(&other_tok),
        None,
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&read_tok),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02",
        Some(&bound_tok),
        None,
    )
    .await?;
    assert_eq!(st, 403);

    // Device binding mismatch -> 403; matching deviceId -> 200.
    let wrong_device = json!({
        "deviceId": "device-b",
        "events": []
    })
    .to_string();
    let (st, _) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&bound_tok),
        Some(&wrong_device),
    )
    .await?;
    assert_eq!(st, 403);

    let (st, resp) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&bound_tok),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 200);
    let v: Value = serde_json::from_str(&resp)?;
    assert_eq!(
        v,
        json!({"accepted": 1, "duplicates": 0, "rejectedIds": []})
    );

    // Unbound token can upload for another device.
    let other_device = json!({
        "deviceId": "device-b",
        "events": [{
            "id": "evt-1",
            "kind": "screen",
            "occurredAt": "2027-01-02T11:01:00+07:00",
            "data": { "state": "off" }
        }]
    })
    .to_string();
    let (st, resp) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&unbound_tok),
        Some(&other_device),
    )
    .await?;
    assert_eq!(st, 200);
    let v: Value = serde_json::from_str(&resp)?;
    assert_eq!(
        v,
        json!({"accepted": 1, "duplicates": 0, "rejectedIds": []})
    );

    // grant-scope adds write:activity to read-only token.
    state
        .write(move |c| grant_scopes(c, &read_id, &[TokenScope::WriteActivity]))
        .await?;
    let (st, resp) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&read_tok),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 200);
    let v: Value = serde_json::from_str(&resp)?;
    assert_eq!(
        v,
        json!({"accepted": 0, "duplicates": 1, "rejectedIds": []})
    );

    // Ensure no MCP activity tool exists.
    let (_, admin_tok) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let mcp_req = json!({"jsonrpc": "2.0", "id": 1, "method": "tools/list"}).to_string();
    let (st, mcp_resp) = send_http(addr, "POST", "/mcp", Some(&admin_tok), Some(&mcp_req)).await?;
    assert_eq!(st, 200);
    let mcp_json: Value = serde_json::from_str(&mcp_resp)?;
    let tool_names: Vec<&str> = mcp_json["result"]["tools"]
        .as_array()
        .ok_or("mcp tools array")?
        .iter()
        .filter_map(|t| t["name"].as_str())
        .collect();
    assert!(!tool_names.is_empty());
    assert!(
        tool_names
            .iter()
            .all(|name| !name.to_ascii_lowercase().contains("activity"))
    );
    Ok(())
}

#[tokio::test]
async fn activity_idempotency_partial_rejection_and_limits()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "writer",
                &[TokenScope::WriteActivity, TokenScope::ReadActivity],
                None,
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state).await?;

    let oversized = "x".repeat(8 * 1024);
    let mixed_batch = json!({
        "deviceId": "dev-1",
        "events": [
            {
                "id": "good-loc",
                "kind": "location",
                "occurredAt": "2027-01-02T04:00:00Z",
                "data": {
                    "lat": 10.5,
                    "lon": 20.25,
                    "accuracyM": 8.0,
                    "altitudeM": 12.0,
                    "speedMps": 0.0,
                    "bearingDeg": 90.0,
                    "batteryPct": 85,
                    "charging": false
                }
            },
            {
                "id": "good-app",
                "kind": "app",
                "occurredAt": "2027-01-02T11:05:00+07:00",
                "data": { "package": "com.example.reader", "label": "Reader", "event": "foreground" }
            },
            {
                "id": "good-screen",
                "kind": "screen",
                "occurredAt": "2027-01-02T11:06:00+07:00",
                "data": { "state": "unlock" }
            },
            {
                "id": "good-notif",
                "kind": "notification",
                "occurredAt": "2027-01-02T11:07:00+07:00",
                "data": {
                    "package": "com.example.chat",
                    "label": "Chat",
                    "title": "Sample Title",
                    "text": "Sample body text",
                    "category": "msg"
                }
            },
            // Duplicate of good-screen within same batch.
            {
                "id": "good-screen",
                "kind": "screen",
                "occurredAt": "2027-01-02T11:06:00+07:00",
                "data": { "state": "unlock" }
            },
            // Custom valid kind matching [a-z_]{1,32}.
            {
                "id": "good-custom",
                "kind": "audio_route",
                "occurredAt": "2027-01-02T11:08:00+07:00",
                "data": {}
            },
            // Rejections:
            { "id": "bad-kind-upper", "kind": "Location", "occurredAt": "2027-01-02T11:00:00+07:00", "data": {} },
            { "id": "bad-kind-len", "kind": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "occurredAt": "2027-01-02T11:00:00+07:00", "data": {} },
            { "id": "bad-time", "kind": "screen", "occurredAt": "not-rfc3339", "data": {} },
            { "id": "bad-data-arr", "kind": "screen", "occurredAt": "2027-01-02T11:00:00+07:00", "data": [1, 2, 3] },
            { "id": "bad-data-size", "kind": "note", "occurredAt": "2027-01-02T11:00:00+07:00", "data": { "blob": oversized } },
            { "id": "bad-loc-missing", "kind": "location", "occurredAt": "2027-01-02T11:00:00+07:00", "data": { "lat": 10.0 } },
            { "id": "bad-loc-lat", "kind": "location", "occurredAt": "2027-01-02T11:00:00+07:00", "data": { "lat": 91.0, "lon": 0.0 } },
            { "id": "bad-loc-lon", "kind": "location", "occurredAt": "2027-01-02T11:00:00+07:00", "data": { "lat": 0.0, "lon": -181.0 } },
            { "id": "bad-loc-type", "kind": "location", "occurredAt": "2027-01-02T11:00:00+07:00", "data": { "lat": "10.0", "lon": 0.0 } },
            { "id": "", "kind": "screen", "occurredAt": "2027-01-02T11:00:00+07:00", "data": {} }
        ]
    })
    .to_string();

    let (st, resp) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&tok),
        Some(&mixed_batch),
    )
    .await?;
    assert_eq!(st, 200);
    let res: Value = serde_json::from_str(&resp)?;
    assert_eq!(res["accepted"], 5);
    assert_eq!(res["duplicates"], 1);
    assert_eq!(
        res["rejectedIds"],
        json!([
            "bad-kind-upper",
            "bad-kind-len",
            "bad-time",
            "bad-data-arr",
            "bad-data-size",
            "bad-loc-missing",
            "bad-loc-lat",
            "bad-loc-lon",
            "bad-loc-type",
            ""
        ])
    );

    // Resend identical batch -> all valid events become duplicates.
    let (st, resp2) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&tok),
        Some(&mixed_batch),
    )
    .await?;
    assert_eq!(st, 200);
    let res2: Value = serde_json::from_str(&resp2)?;
    assert_eq!(res2["accepted"], 0);
    assert_eq!(res2["duplicates"], 6);

    // Malformed JSON error must not echo sensitive payload strings.
    let (st, err_body) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&tok),
        Some(r#"{"deviceId":"dev-1","events":"SECRET_MARKER_NOT_ECHOED""#),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_body.contains("SECRET_MARKER_NOT_ECHOED"));

    // Over 500 events -> 400.
    let too_many: Vec<Value> = (0..501)
        .map(|i| {
            json!({
                "id": format!("e-{i}"),
                "kind": "screen",
                "occurredAt": "2027-01-02T11:00:00+07:00",
                "data": {}
            })
        })
        .collect();
    let over_batch = json!({ "deviceId": "dev-1", "events": too_many }).to_string();
    let (st, _) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&tok),
        Some(&over_batch),
    )
    .await?;
    assert_eq!(st, 400);

    // Large batch > 1 MiB default body limit succeeds (200 x ~6 KiB = ~1.2 MiB).
    let pad = "p".repeat(6000);
    let large_events: Vec<Value> = (0..200)
        .map(|i| {
            json!({
                "id": format!("big-{i}"),
                "kind": "app",
                "occurredAt": "2027-01-03T10:00:00+07:00",
                "data": { "pad": pad }
            })
        })
        .collect();
    let large_batch = json!({ "deviceId": "dev-1", "events": large_events }).to_string();
    assert!(large_batch.len() > 1_048_576);
    let (st, resp) = send_http(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&tok),
        Some(&large_batch),
    )
    .await?;
    assert_eq!(st, 200);
    let large_res: Value = serde_json::from_str(&resp)?;
    assert_eq!(large_res["accepted"], 200);
    Ok(())
}

#[tokio::test]
async fn activity_day_bucketing_ordering_filtering_and_truncation()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "both",
                &[TokenScope::WriteActivity, TokenScope::ReadActivity],
                None,
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state).await?;

    let batch = json!({
        "deviceId": "dev-1",
        "events": [
            // 2027-01-01T23:59:59+07:00 -> belongs to 2027-01-01
            { "id": "jan1-end", "kind": "screen", "occurredAt": "2027-01-01T16:59:59Z", "data": { "state": "off" } },
            // 2027-01-02T00:00:00+07:00 -> belongs to 2027-01-02
            { "id": "jan2-start", "kind": "screen", "occurredAt": "2027-01-01T17:00:00Z", "data": { "state": "on" } },
            // Out-of-order upload: 2027-01-02T12:30:00+07:00
            { "id": "jan2-mid", "kind": "location", "occurredAt": "2027-01-02T05:30:00Z", "data": { "lat": 1.0, "lon": 2.0 } },
            // 2027-01-02T23:59:59+07:00 -> belongs to 2027-01-02
            { "id": "jan2-end", "kind": "app", "occurredAt": "2027-01-02T16:59:59Z", "data": { "package": "pkg", "label": "App", "event": "bg" } },
            // 2027-01-03T00:00:00+07:00 -> belongs to 2027-01-03
            { "id": "jan3-start", "kind": "screen", "occurredAt": "2027-01-02T17:00:00Z", "data": { "state": "on" } }
        ]
    })
    .to_string();

    let (st, _) = send_http(addr, "POST", "/v1/activity/batch", Some(&tok), Some(&batch)).await?;
    assert_eq!(st, 200);

    let (st, body) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let res: Value = serde_json::from_str(&body)?;
    assert_eq!(res["truncated"], false);
    let events = res["events"].as_array().ok_or("events array")?;
    let ids: Vec<&str> = events.iter().filter_map(|e| e["id"].as_str()).collect();
    assert_eq!(ids, vec!["jan2-start", "jan2-mid", "jan2-end"]);
    // Normalized to +07:00.
    assert_eq!(events[0]["occurredAt"], "2027-01-02T00:00:00+07:00");
    assert_eq!(events[1]["occurredAt"], "2027-01-02T12:30:00+07:00");
    assert_eq!(events[2]["occurredAt"], "2027-01-02T23:59:59+07:00");

    // Filter by kind.
    let (st, body) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02&kind=location",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let res: Value = serde_json::from_str(&body)?;
    assert_eq!(res["truncated"], false);
    let events = res["events"].as_array().ok_or("events array")?;
    assert_eq!(events.len(), 1);
    assert_eq!(events[0]["id"], "jan2-mid");

    // Limit + truncated flag.
    let (st, body) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02&limit=2",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let res: Value = serde_json::from_str(&body)?;
    assert_eq!(res["truncated"], true);
    let events = res["events"].as_array().ok_or("events array")?;
    let ids: Vec<&str> = events.iter().filter_map(|e| e["id"].as_str()).collect();
    assert_eq!(ids, vec!["jan2-start", "jan2-mid"]);

    // Invalid date or kind -> 400.
    let (st, _) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-13-02",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 400);
    let (st, _) = send_http(
        addr,
        "GET",
        "/v1/activity/events?date=2027-01-02&kind=BAD",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 400);
    Ok(())
}
