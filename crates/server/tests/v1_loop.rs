use everything_domain::{TaskStatus, TokenScope};
use everything_server::app;
use everything_server::db::{self, seed};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[test]
fn v3_migration_and_seed_are_idempotent() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 23);

    let first = seed::seed_defaults(&mut conn)?;
    assert_eq!(first, 5);
    let second = seed::seed_defaults(&mut conn)?;
    assert_eq!(second, 0);

    let repos_json: String = conn.query_row(
        "SELECT github_repos_json FROM para_items WHERE id = 'proj-everything'",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(repos_json, r#"["fromsukong/everything"]"#);

    // Upgrade path from simulated V2 DB (including sleep_nights & body_metrics).
    let v2 = Connection::open_in_memory()?;
    v2.execute_batch(
        "CREATE TABLE tasks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, notes TEXT, status TEXT NOT NULL,
            priority INTEGER NOT NULL, estimate_minutes INTEGER, para_item_id TEXT,
            due_date TEXT, rev INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL,
            completed_at TEXT, deleted_at TEXT, updated_at TEXT NOT NULL
         );
         CREATE TABLE sleep_nights (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, sleep_date TEXT NOT NULL,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, duration_minutes INTEGER NOT NULL,
            deep_minutes INTEGER, rem_minutes INTEGER, source TEXT NOT NULL, updated_at TEXT NOT NULL
         );
         CREATE TABLE body_metrics (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, metric TEXT NOT NULL,
            value_num REAL NOT NULL, unit TEXT NOT NULL, measured_at TEXT NOT NULL, source TEXT NOT NULL
         );
         CREATE TABLE plan_blocks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, task_id TEXT, para_item_id TEXT,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, google_event_id TEXT,
            rev INTEGER NOT NULL DEFAULT 0, deleted_at TEXT, updated_at TEXT NOT NULL,
            CHECK (end_iso > start_iso)
         );
         PRAGMA user_version = 2;",
    )?;
    db::migrations::apply(&v2)?;
    let upgraded: i64 = v2.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(upgraded, 23);
    v2.execute(
        "INSERT INTO tasks (id, title, status, priority, rev, created_at, updated_at,
            external_source, external_id, external_url)
         VALUES ('t1', 'Issue', 'todo', 3, 0, '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z',
            'github', 'fromsukong/everything#1', 'https://github.com/fromsukong/everything/issues/1')",
        [],
    )?;
    Ok(())
}

#[tokio::test]
async fn tasks_patch_reopen_filter_and_sync_external() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok_admin) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // POST /v1/tasks with optional status & external metadata.
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_admin),
        Some(&json!({
            "title": "Ship v1 loop",
            "status": "todo",
            "notes": "initial",
            "priority": 1,
            "estimateMinutes": 45,
            "paraItemId": "proj-everything",
            "dueDate": "2027-01-05"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let task_id = created["task"]["id"]
        .as_str()
        .ok_or("missing task id")?
        .to_string();
    assert_eq!(created["task"]["status"], json!(TaskStatus::Todo));

    // PATCH 404, 409, and 200 (clearing nullable notes, transitioning to done).
    let (st, _) = http_json(
        &base,
        "PATCH",
        "/v1/tasks/missing-id",
        Some(&tok_admin),
        Some(&json!({ "expectedRev": 0, "title": "Nope" })),
    )
    .await?;
    assert_eq!(st, 404);
    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok_admin),
        Some(&json!({ "expectedRev": 9, "title": "Stale" })),
    )
    .await?;
    assert_eq!(st, 409);
    let (st, patched) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok_admin),
        Some(&json!({ "expectedRev": 0, "notes": null, "status": "done", "priority": 2 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(patched["task"]["rev"], 1);
    assert!(patched["task"]["notes"].is_null());
    assert!(patched["task"]["completedAt"].is_string());

    // Reopen clears completedAt and bumps rev.
    let (st, reopened) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/reopen"),
        Some(&tok_admin),
        Some(&json!({ "expectedRev": 1 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(reopened["status"], "todo");
    assert_eq!(reopened["rev"], 2);

    // Filter by status & paraItemId.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_admin),
        Some(&json!({ "title": "Archived item", "status": "archived", "paraItemId": "arch-old" })),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, filtered) = http_json(
        &base,
        "GET",
        "/v1/tasks?status=todo&paraItemId=proj-everything",
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(filtered["tasks"].as_array().ok_or("not array")?.len(), 1);
    assert!(filtered["tasks"][0]["completedAt"].is_null());

    // sync-external rejects bad URL scheme.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok_admin),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "javascript:alert(1)",
            "title": "Bad",
            "status": "todo"
        }] })),
    )
    .await?;
    assert_eq!(st, 400);

    // sync-external idempotency, rev bump only on change, and completedAt tracking.
    let payload = json!({ "tasks": [
        {
            "externalSource": "github",
            "externalId": "fromsukong/everything#1",
            "externalUrl": "https://github.com/fromsukong/everything/issues/1",
            "title": "Issue 1",
            "status": "todo",
            "paraItemId": "proj-everything"
        },
        {
            "externalSource": "github",
            "externalId": "fromsukong/everything#2",
            "externalUrl": "https://github.com/fromsukong/everything/issues/2",
            "title": "Issue 2",
            "status": "done",
            "priority": 2,
            "paraItemId": "proj-everything"
        }
    ]});
    let (st, s1) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok_admin),
        Some(&payload),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s1["accepted"], 2);
    assert_eq!(s1["updated"], 0);
    let id1 = s1["tasks"][0]["id"]
        .as_str()
        .ok_or("missing id1")?
        .to_string();
    assert!(s1["tasks"][1]["completedAt"].is_string());

    let (st, s2) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok_admin),
        Some(&payload),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s2["accepted"], 0);
    assert_eq!(s2["updated"], 0);
    assert_eq!(s2["tasks"][0]["id"], id1);
    assert_eq!(s2["tasks"][0]["rev"], 0);

    let updated_payload = json!({ "tasks": [
        {
            "externalSource": "github",
            "externalId": "fromsukong/everything#1",
            "externalUrl": "https://github.com/fromsukong/everything/issues/1",
            "title": "Issue 1 renamed",
            "status": "done",
            "paraItemId": "proj-everything"
        }
    ]});
    let (st, s3) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok_admin),
        Some(&updated_payload),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s3["accepted"], 0);
    assert_eq!(s3["updated"], 1);
    assert_eq!(s3["tasks"][0]["id"], id1);
    assert_eq!(s3["tasks"][0]["rev"], 1);
    assert!(s3["tasks"][0]["completedAt"].is_string());

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn para_health_today_cors_and_mcp_v1_loop() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok_admin) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (_, tok_tasks_only) = state
        .write(|c| issue_token(c, "tasks", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (_, tok_bound_dev) = state
        .write(|c| {
            issue_token(
                c,
                "phone",
                &[TokenScope::IngestDevice],
                Some("pixel-1"),
                None,
            )
        })
        .await?;
    let (_, tok_health_write) = state
        .write(|c| issue_token(c, "hw", &[TokenScope::WriteHealth], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // PARA GET /v1/para/{id} + preserve omitted githubRepos/driveFolderId on upsert.
    let (st, _) = http_json(&base, "GET", "/v1/para/missing", Some(&tok_admin), None).await?;
    assert_eq!(st, 404);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok_admin),
        Some(&json!({
            "id": "proj-everything",
            "slug": "everything",
            "title": "Everything",
            "type": "project",
            "driveFolderId": "drive-folder-sample"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, got) = http_json(
        &base,
        "GET",
        "/v1/para/proj-everything",
        Some(&tok_admin),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(got["item"]["githubRepos"], json!(["fromsukong/everything"]));
    assert_eq!(got["item"]["driveFolderId"], "drive-folder-sample");

    // Health sleep crosses midnight UTC -> Asia/Bangkok wake date 2026-12-31.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_bound_dev),
        Some(&json!({
            "deviceId": "other-phone",
            "startIso": "2026-12-30T15:30:00Z",
            "endIso": "2026-12-30T23:30:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_health_write),
        Some(&json!({
            "startIso": "2026-12-31T00:00:00Z",
            "endIso": "2026-12-30T23:00:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 400);
    let (st, sl1) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_bound_dev),
        Some(&json!({
            "deviceId": "pixel-1",
            "externalId": "night-2026-12-31",
            "startIso": "2026-12-30T15:30:00Z",
            "endIso": "2026-12-30T23:30:00Z",
            "deepMinutes": 90,
            "remMinutes": 110,
            "source": "health_connect"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(sl1["sleepNight"]["sleepDate"], "2026-12-31");
    assert_eq!(sl1["sleepNight"]["durationMinutes"], 480);

    let (st, sl2) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_bound_dev),
        Some(&json!({
            "deviceId": "pixel-1",
            "externalId": "night-2026-12-31",
            "startIso": "2026-12-30T15:00:00Z",
            "endIso": "2026-12-30T23:30:00Z",
            "deepMinutes": 100
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(sl2["sleepNight"]["id"], sl1["sleepNight"]["id"]);
    assert_eq!(sl2["sleepNight"]["durationMinutes"], 510);

    // Health weight supports both valueNum and weightKg alias.
    let (st, w1) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok_health_write),
        Some(&json!({ "valueNum": 72.4, "measuredAt": "2026-12-30T01:00:00Z" })),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, w2) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok_health_write),
        Some(&json!({ "weightKg": 71.8, "measuredAt": "2026-12-31T01:00:00Z" })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(w2["metric"]["valueNum"], 71.8);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok_health_write),
        Some(&json!({ "valueNum": 401.0 })),
    )
    .await?;
    assert_eq!(st, 400);

    let (st, summary) =
        http_json(&base, "GET", "/v1/health/summary", Some(&tok_admin), None).await?;
    assert_eq!(st, 200);
    assert_eq!(summary["targetSleepMinutes"], 480);
    assert_eq!(summary["latestSleep"]["sleepDate"], "2026-12-31");
    assert_eq!(summary["latestWeight"]["id"], w2["metric"]["id"]);
    assert_eq!(
        summary["weightHistory"]
            .as_array()
            .ok_or("not array")?
            .len(),
        2
    );
    assert_ne!(w1["metric"]["id"], w2["metric"]["id"]);

    // /v1/today full vs least-privilege.
    let (st, t_full) = http_json(&base, "GET", "/v1/today", Some(&tok_admin), None).await?;
    assert_eq!(st, 200);
    assert_eq!(t_full["paraItems"].as_array().ok_or("not array")?.len(), 5);
    assert_eq!(t_full["health"]["targetSleepMinutes"], 480);

    let (st, t_min) = http_json(&base, "GET", "/v1/today", Some(&tok_tasks_only), None).await?;
    assert_eq!(st, 200);
    assert_eq!(t_min["paraItems"], json!([]));
    assert_eq!(t_min["staleParaCount"], 0);
    assert!(t_min["health"].is_null());

    // CORS preflight allows PATCH.
    let (st, head, _) = http_raw_headers(
        &base,
        "OPTIONS",
        "/v1/tasks/abc",
        &[
            ("Origin", "tauri://localhost"),
            ("Access-Control-Request-Method", "PATCH"),
            (
                "Access-Control-Request-Headers",
                "authorization,content-type",
            ),
        ],
        None,
    )
    .await?;
    assert!(st == 200 || st == 204);
    assert!(head.to_ascii_lowercase().contains("patch"));

    // MCP new tools.
    let (st, mcp_tools) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_admin),
        Some(&json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;
    assert_eq!(st, 200);
    let names: Vec<&str> = mcp_tools["result"]["tools"]
        .as_array()
        .ok_or("tools not array")?
        .iter()
        .filter_map(|t| t["name"].as_str())
        .collect();
    for expected in [
        "today_summary",
        "task_update",
        "para_upsert",
        "health_sleep_log",
        "health_weight_log",
    ] {
        assert!(names.contains(&expected), "missing MCP tool {expected}");
    }

    let (st, call_today) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_admin),
        Some(&json!({ "jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": { "name": "today_summary", "arguments": {} } })),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(call_today["result"]["isError"].is_null());

    handle.abort();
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
    let mut headers = Vec::new();
    let auth;
    if let Some(tok) = token {
        auth = format!("Bearer {tok}");
        headers.push(("Authorization", auth.as_str()));
    }
    if payload.is_some() {
        headers.push(("Content-Type", "application/json"));
    }
    let (status, _, raw) =
        http_raw_headers(addr, method, path, &headers, payload.as_deref()).await?;
    let parsed: Value = if raw.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&raw)?
    };
    Ok((status, parsed))
}

async fn http_raw_headers(
    addr: &str,
    method: &str,
    path: &str,
    headers: &[(&str, &str)],
    body: Option<&str>,
) -> Result<(u16, String, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let body_bytes = body.unwrap_or("").as_bytes();
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        body_bytes.len()
    );
    for (k, v) in headers {
        req.push_str(&format!("{k}: {v}\r\n"));
    }
    req.push_str("\r\n");
    stream.write_all(req.as_bytes()).await?;
    stream.write_all(body_bytes).await?;

    let mut resp = Vec::new();
    stream.read_to_end(&mut resp).await?;
    let text = String::from_utf8(resp)?;
    let (head, rest) = text.split_once("\r\n\r\n").ok_or("invalid http response")?;
    let status: u16 = head
        .lines()
        .next()
        .ok_or("missing status line")?
        .split_whitespace()
        .nth(1)
        .ok_or("missing status code")?
        .parse()?;
    Ok((status, head.to_string(), rest.to_string()))
}
