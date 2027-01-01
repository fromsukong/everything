use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db::{self, seed};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::collections::BTreeSet;
use std::fs;
use std::path::PathBuf;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

fn fixture_path() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../packages/api-contract/test/fixtures/server-responses.json")
}

fn collect_key_paths(value: &Value, prefix: &str, out: &mut BTreeSet<String>) {
    match value {
        Value::Object(map) => {
            for (k, v) in map {
                let next = if prefix.is_empty() {
                    k.clone()
                } else {
                    format!("{prefix}.{k}")
                };
                out.insert(next.clone());
                collect_key_paths(v, &next, out);
            }
        }
        Value::Array(items) => {
            let next = format!("{prefix}[]");
            for item in items {
                collect_key_paths(item, &next, out);
            }
        }
        _ => {}
    }
}

async fn capture_all() -> Result<Value, Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    conn.execute(
        "INSERT INTO calendar_layers (calendar_id, summary, layer, collapsible_banner, push_enabled, updated_at)
         VALUES ('cal-main', 'Primary', 'macro', 0, 0, '2026-12-30T00:00:00Z')",
        [],
    )?;
    conn.execute(
        "INSERT INTO calendar_events (id, calendar_id, title, start_iso, end_iso, all_day, source, updated_at)
         VALUES ('ev-1', 'cal-main', 'Sample Planning', '2026-12-30T02:00:00Z', '2026-12-30T03:00:00Z', 0, 'google', '2026-12-30T00:00:00Z')",
        [],
    )?;
    let state = AppState::new(conn);
    let (_, tok_admin) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (_, tok_tasks_only) = state
        .write(|c| issue_token(c, "tasks-only", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    let (_, health) = http_json(&base, "GET", "/health", None, None).await?;
    let (_, para_list) = http_json(&base, "GET", "/v1/para", Some(&tok_admin), None).await?;
    let (_, para_one) = http_json(
        &base,
        "GET",
        "/v1/para/proj-everything",
        Some(&tok_admin),
        None,
    )
    .await?;
    let (_, calendar_events) = http_json(
        &base,
        "GET",
        "/v1/calendar/events?view=macro",
        Some(&tok_admin),
        None,
    )
    .await?;

    let (st_create, task_created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_admin),
        Some(&json!({ "title": "Default inbox task" })),
    )
    .await?;
    assert_eq!(st_create, 201);
    let task_id = task_created["task"]["id"]
        .as_str()
        .ok_or("missing task id")?
        .to_string();

    let (st_done, task_completed) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/complete"),
        Some(&tok_admin),
        Some(&json!({})),
    )
    .await?;
    assert_eq!(st_done, 200);

    let (_, task_one) = http_json(
        &base,
        "GET",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok_admin),
        None,
    )
    .await?;

    let (_, sync_external) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok_admin),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#1",
            "externalUrl": "https://github.com/fromsukong/everything/issues/1",
            "title": "Sample linked issue",
            "notes": "Issue body",
            "status": "todo",
            "priority": 2,
            "paraItemId": "proj-everything"
        }]})),
    )
    .await?;

    let (_, task_list_default) =
        http_json(&base, "GET", "/v1/tasks", Some(&tok_admin), None).await?;
    let (_, task_list_all) =
        http_json(&base, "GET", "/v1/tasks?status=all", Some(&tok_admin), None).await?;

    let (_, sleep_post) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_admin),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "night-1",
            "startIso": "2026-12-29T16:00:00Z",
            "endIso": "2026-12-30T00:00:00Z",
            "awakeMinutes": 15,
            "deepMinutes": 90,
            "remMinutes": 100,
            "source": "health_connect"
        })),
    )
    .await?;
    let (_, _nap_post) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok_admin),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "nap-1",
            "startIso": "2026-12-30T07:00:00Z",
            "endIso": "2026-12-30T07:30:00Z",
            "source": "health_connect"
        })),
    )
    .await?;
    let (_, sleep_list) =
        http_json(&base, "GET", "/v1/health/sleep", Some(&tok_admin), None).await?;
    let (_, weight_post) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok_admin),
        Some(&json!({
            "deviceId": "scale",
            "externalId": "w-1",
            "valueNum": 70.5,
            "unit": "kg",
            "measuredAt": "2026-12-30T01:00:00Z",
            "source": "manual"
        })),
    )
    .await?;
    let (_, weight_list) =
        http_json(&base, "GET", "/v1/health/weight", Some(&tok_admin), None).await?;
    let (_, health_summary) =
        http_json(&base, "GET", "/v1/health/summary", Some(&tok_admin), None).await?;
    let (_, today_full) = http_json(&base, "GET", "/v1/today", Some(&tok_admin), None).await?;
    let (_, today_no_health) =
        http_json(&base, "GET", "/v1/today", Some(&tok_tasks_only), None).await?;
    let (st_mn_post, money_notifications_post) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_admin),
        Some(&json!({
            "deviceId": "pixel",
            "items": [{
                "externalId": "notif-sample-1",
                "package": "com.example.bank",
                "postedAt": "2026-12-30T03:00:00Z",
                "title": "Sample transfer",
                "text": "Received 100.00 THB from Example Account"
            }]
        })),
    )
    .await?;
    assert_eq!(st_mn_post, 200);
    let (_, money_notifications_list) = http_json(
        &base,
        "GET",
        "/v1/money/notifications?limit=10",
        Some(&tok_admin),
        None,
    )
    .await?;
    let (st_ms_post, money_statement_post) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_admin),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            "filename": "sample-statement-2026-12.pdf",
            "sourcePackage": "com.example.bank",
            "pageCount": 2,
            "text": "SAMPLE BANK STATEMENT\n2026-12-30 DEPOSIT 100.00 THB"
        })),
    )
    .await?;
    assert_eq!(st_ms_post, 201);
    let stmt_id = money_statement_post["statement"]["id"]
        .as_str()
        .ok_or("missing statement id")?
        .to_string();
    let (_, money_statements_list) =
        http_json(&base, "GET", "/v1/money/statements", Some(&tok_admin), None).await?;
    let (_, money_statement_detail) = http_json(
        &base,
        "GET",
        &format!("/v1/money/statements/{stmt_id}"),
        Some(&tok_admin),
        None,
    )
    .await?;
    let (_, money_summary) =
        http_json(&base, "GET", "/v1/money/summary", Some(&tok_admin), None).await?;

    let (_, mcp_tools) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_admin),
        Some(&json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;

    handle.abort();
    Ok(json!({
        "health": health,
        "paraList": para_list,
        "paraOne": para_one,
        "calendarEvents": calendar_events,
        "taskCreated": task_created,
        "taskCompleted": task_completed,
        "taskOne": task_one,
        "taskListDefault": task_list_default,
        "taskListAll": task_list_all,
        "syncExternal": sync_external,
        "sleepPost": sleep_post,
        "sleepList": sleep_list,
        "weightPost": weight_post,
        "weightList": weight_list,
        "healthSummary": health_summary,
        "todayFull": today_full,
        "todayNoHealth": today_no_health,
        "moneyNotificationsPost": money_notifications_post,
        "moneyNotificationsList": money_notifications_list,
        "moneyStatementPost": money_statement_post,
        "moneyStatementsList": money_statements_list,
        "moneyStatementDetail": money_statement_detail,
        "moneySummary": money_summary,
        "mcpTools": mcp_tools,
    }))
}

#[tokio::test]
async fn contract_fixture_matches_real_server_responses() -> Result<(), Box<dyn std::error::Error>>
{
    let captured = capture_all().await?;
    let path = fixture_path();
    if std::env::var("UPDATE_CONTRACT_FIXTURES").as_deref() == Ok("1") {
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        fs::write(
            &path,
            format!("{}\n", serde_json::to_string_pretty(&captured)?),
        )?;
        return Ok(());
    }

    let existing: Value = serde_json::from_str(&fs::read_to_string(&path)?)?;
    let mut live_keys = BTreeSet::new();
    let mut fixture_keys = BTreeSet::new();
    collect_key_paths(&captured, "", &mut live_keys);
    collect_key_paths(&existing, "", &mut fixture_keys);
    assert_eq!(
        live_keys, fixture_keys,
        "contract fixture keys drifted from real server; rerun with UPDATE_CONTRACT_FIXTURES=1"
    );

    let tool_names = |v: &Value| -> Vec<String> {
        v["mcpTools"]["result"]["tools"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|t| t["name"].as_str().map(ToOwned::to_owned))
            .collect()
    };
    assert_eq!(tool_names(&captured), tool_names(&existing));
    assert!(captured["todayNoHealth"]["health"].is_null());
    assert!(existing["todayNoHealth"]["health"].is_null());
    assert_eq!(captured["taskCreated"]["task"]["status"], "inbox");
    assert_eq!(existing["taskCreated"]["task"]["status"], "inbox");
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
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.map(ToString::to_string).unwrap_or_default();
    let bytes = payload.as_bytes();
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        bytes.len()
    );
    if body.is_some() {
        req.push_str("Content-Type: application/json\r\n");
    }
    if let Some(tok) = token {
        req.push_str(&format!("Authorization: Bearer {tok}\r\n"));
    }
    req.push_str("\r\n");
    stream.write_all(req.as_bytes()).await?;
    stream.write_all(bytes).await?;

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
    let parsed: Value = if rest.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(rest)?
    };
    Ok((status, parsed))
}
