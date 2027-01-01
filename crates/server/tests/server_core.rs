use everything_domain::{CalendarSource, ParaStatus, ParaType, TaskStatus, TokenScope};
use everything_server::app;
use everything_server::db;
use everything_server::error::AppError;
use everything_server::features::tasks::service::{self as task_service, CreateTaskInput};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::params;
use serde_json::{Value, json};
use std::fs;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[tokio::test]
async fn tasks_default_inbox_ordering_and_404_vs_409() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let err_missing = task_service::complete_task(&state, "no-such-task", 0).await;
    assert!(matches!(err_missing, Err(AppError::NotFound(_))));

    let bad_title = task_service::create_task(
        &state,
        CreateTaskInput {
            title: "x".repeat(301),
            notes: None,
            priority: 2,
            estimate_minutes: None,
            para_item_id: None,
            due_date: None,
        },
    )
    .await;
    assert!(matches!(bad_title, Err(AppError::BadRequest(_))));

    let bad_prio = task_service::create_task(
        &state,
        CreateTaskInput {
            title: "Valid".to_string(),
            notes: None,
            priority: 5,
            estimate_minutes: None,
            para_item_id: None,
            due_date: None,
        },
    )
    .await;
    assert!(matches!(bad_prio, Err(AppError::BadRequest(_))));

    let no_due = task_service::create_task(
        &state,
        CreateTaskInput {
            title: "No due date".to_string(),
            notes: None,
            priority: 2,
            estimate_minutes: Some(15),
            para_item_id: None,
            due_date: None,
        },
    )
    .await?;
    let with_due = task_service::create_task(
        &state,
        CreateTaskInput {
            title: "Has due date".to_string(),
            notes: None,
            priority: 2,
            estimate_minutes: None,
            para_item_id: None,
            due_date: Some("2027-01-10".to_string()),
        },
    )
    .await?;
    assert_eq!(no_due.status, TaskStatus::Inbox);
    assert!(no_due.created_at.is_some());
    assert_ne!(no_due.updated_at, "2027-01-01T00:00:00Z");

    let listed = task_service::list_tasks(&state, 10).await?;
    assert_eq!(listed[0].id, with_due.id);
    assert_eq!(listed[1].id, no_due.id);

    assert_eq!(
        task_service::complete_task(&state, &with_due.id, 0).await?,
        1
    );
    let stale = task_service::complete_task(&state, &with_due.id, 0).await;
    assert!(matches!(stale, Err(AppError::Conflict(_))));
    Ok(())
}

#[tokio::test]
async fn http_auth_para_calendar_and_mcp() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok_admin) = state
        .write(|conn| issue_token(conn, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (_, tok_tasks_read) = state
        .write(|conn| issue_token(conn, "reader", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (_, tok_expired) = state
        .write(|conn| {
            issue_token(
                conn,
                "expired",
                &[TokenScope::Admin],
                None,
                Some("2020-01-01T00:00:00Z"),
            )
        })
        .await?;
    let (revoked_id, tok_revoked) = state
        .write(|conn| issue_token(conn, "revoked", &[TokenScope::Admin], None, None))
        .await?;
    state
        .write(move |conn| {
            conn.execute(
                "UPDATE api_tokens SET revoked_at = '2026-01-01T00:00:00Z' WHERE id = ?1",
                params![revoked_id],
            )?;
            Ok(())
        })
        .await?;

    let (base, handle) = spawn_server(state.clone()).await?;

    let (st, _) = http_raw(&base, "GET", "/health", None, None).await?;
    assert_eq!(st, 200);
    // Auth runs BEFORE JSON extraction.
    let (st, _) = http_raw(&base, "POST", "/v1/tasks", None, Some("{not-json")).await?;
    assert_eq!(st, 401);
    let (st, _) = http_json(&base, "GET", "/v1/tasks", Some(&tok_expired), None).await?;
    assert_eq!(st, 401);
    let (st, _) = http_json(&base, "GET", "/v1/tasks", Some(&tok_revoked), None).await?;
    assert_eq!(st, 401);

    // PARA create, review, double-archive preserves original_type.
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok_admin),
        Some(&json!({ "slug": "sample-proj", "title": "Sample Project", "type": "project" })),
    )
    .await?;
    assert_eq!(st, 201);
    let para_id = created["item"]["id"]
        .as_str()
        .ok_or("missing para id")?
        .to_string();
    let (st, rev_body) = http_json(
        &base,
        "POST",
        &format!("/v1/para/{para_id}/review"),
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert!(rev_body["lastReviewedAt"].is_string());
    let (st, _) = http_json(
        &base,
        "POST",
        &format!("/v1/para/{para_id}/archive"),
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let (st, _) = http_json(
        &base,
        "POST",
        &format!("/v1/para/{para_id}/archive"),
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let (_, list_body) = http_json(&base, "GET", "/v1/para", Some(&tok_admin), None).await?;
    assert_eq!(list_body["items"][0]["type"], json!(ParaType::Archive));
    assert_eq!(list_body["items"][0]["status"], json!(ParaStatus::Archived));
    assert_eq!(
        list_body["items"][0]["originalType"],
        json!(ParaType::Project)
    );

    // Calendar JOIN calendar_layers + CalendarSource enum.
    state
        .write(|conn| {
            conn.execute(
                "INSERT INTO calendar_layers (calendar_id, summary, layer, collapsible_banner, push_enabled, updated_at)
                 VALUES ('cal-main', 'Primary', 'macro', 0, 0, '2027-01-01T00:00:00Z')",
                [],
            )?;
            conn.execute(
                "INSERT INTO calendar_events (id, calendar_id, title, start_iso, end_iso, all_day, source, updated_at)
                 VALUES ('ev-1', 'cal-main', 'Planning', '2027-01-02T01:00:00Z', '2027-01-02T02:00:00Z', 0, 'google', '2027-01-01T00:00:00Z')",
                [],
            )?;
            Ok(())
        })
        .await?;
    let (st, cal_body) = http_json(
        &base,
        "GET",
        "/v1/calendar/events?view=macro",
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(cal_body["events"][0]["calendarSummary"], "Primary");
    assert_eq!(
        cal_body["events"][0]["source"],
        json!(CalendarSource::Google)
    );
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/calendar/events?view=macro&from=2027-01-03T00:00:00Z&to=2027-01-02T00:00:00Z",
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 400);

    // Valid token request records last_used_at.
    let last_used: Option<String> = state
        .read(|conn| {
            let v: Option<String> = conn.query_row(
                "SELECT last_used_at FROM api_tokens WHERE label = 'admin'",
                [],
                |r| r.get(0),
            )?;
            Ok(v)
        })
        .await?;
    assert!(last_used.is_some());

    // MCP notifications/initialized, scope filtering, -32602 invalid view, isError on failure.
    let (st, raw_notif) = http_raw(
        &base,
        "POST",
        "/mcp",
        Some(&tok_tasks_read),
        Some(&json!({ "jsonrpc": "2.0", "method": "notifications/initialized" }).to_string()),
    )
    .await?;
    assert_eq!(st, 202);
    assert!(raw_notif.is_empty());

    let (st, init_body) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_tasks_read),
        Some(&json!({ "jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {} })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(
        init_body["result"]["serverInfo"]["version"],
        env!("CARGO_PKG_VERSION")
    );

    let (st, tools_body) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_tasks_read),
        Some(&json!({ "jsonrpc": "2.0", "id": 2, "method": "tools/list" })),
    )
    .await?;
    assert_eq!(st, 200);
    let tool_names: Vec<&str> = tools_body["result"]["tools"]
        .as_array()
        .ok_or("tools not array")?
        .iter()
        .filter_map(|t| t["name"].as_str())
        .collect();
    assert_eq!(tool_names, vec!["task_list", "today_summary"]);

    let (st, bad_view) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_admin),
        Some(&json!({
            "jsonrpc": "2.0",
            "id": 3,
            "method": "tools/call",
            "params": { "name": "calendar_list", "arguments": { "view": "bogus" } }
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(bad_view["error"]["code"], -32602);

    let (st, denied_tool) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_tasks_read),
        Some(&json!({
            "jsonrpc": "2.0",
            "id": 4,
            "method": "tools/call",
            "params": { "name": "task_create", "arguments": { "title": "blocked" } }
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(denied_tool["result"]["isError"], true);

    handle.abort();
    Ok(())
}

#[test]
fn file_pool_sets_user_version_permissions_and_read_only_reader()
-> Result<(), Box<dyn std::error::Error>> {
    let dir = std::env::temp_dir().join(format!("everything-srv-test-{}", uuid::Uuid::new_v4()));
    let db_path = dir.join("test.db");
    let (writer, reader) = db::open_pool(&db_path)?;

    let user_version: i64 = writer.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(user_version, 3);

    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mode = fs::metadata(&db_path)?.permissions().mode() & 0o777;
        assert_eq!(mode, 0o600);
    }

    writer.execute(
        "INSERT INTO sync_cursors (source, cursor, updated_at) VALUES ('s1', 'c1', '2027-01-01T00:00:00Z')",
        [],
    )?;
    let cur: String = reader.query_row(
        "SELECT cursor FROM sync_cursors WHERE source = 's1'",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(cur, "c1");
    assert!(
        reader
            .execute(
                "INSERT INTO sync_cursors (source, cursor, updated_at) VALUES ('s2', 'c2', '2027-01-01T00:00:00Z')",
                [],
            )
            .is_err()
    );

    db::checkpoint_wal(&writer)?;
    drop(reader);
    drop(writer);
    let _ = fs::remove_dir_all(&dir);
    Ok(())
}

async fn spawn_server(
    state: AppState,
) -> Result<(String, tokio::task::JoinHandle<()>), Box<dyn std::error::Error>> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(state);
    let handle = tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((format!("{addr}"), handle))
}

async fn http_json(
    addr: &str,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&Value>,
) -> Result<(u16, Value), Box<dyn std::error::Error>> {
    let payload = body.map(ToString::to_string);
    let (status, raw) = http_raw(addr, method, path, token, payload.as_deref()).await?;
    let parsed: Value = if raw.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&raw)?
    };
    Ok((status, parsed))
}

async fn http_raw(
    addr: &str,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&str>,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let body_bytes = body.unwrap_or("").as_bytes();
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        body_bytes.len()
    );
    if body.is_some() {
        req.push_str("Content-Type: application/json\r\n");
    }
    if let Some(tok) = token {
        req.push_str(&format!("Authorization: Bearer {tok}\r\n"));
    }
    req.push_str("\r\n");
    stream.write_all(req.as_bytes()).await?;
    stream.write_all(body_bytes).await?;

    let mut resp = Vec::new();
    stream.read_to_end(&mut resp).await?;
    let text = String::from_utf8(resp)?;
    let (_, rest) = text.split_once("\r\n\r\n").ok_or("invalid http response")?;
    let status: u16 = text
        .lines()
        .next()
        .ok_or("missing status line")?
        .split_whitespace()
        .nth(1)
        .ok_or("missing status code")?
        .parse()?;
    Ok((status, rest.to_string()))
}
