use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db::{self, schema_v20, seed};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[test]
fn v20_migration_is_safe_to_rerun_and_handles_partial_columns()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE para_items (
            id TEXT PRIMARY KEY, slug TEXT NOT NULL UNIQUE, title TEXT NOT NULL,
            type TEXT NOT NULL, original_type TEXT, status TEXT NOT NULL,
            parent_id TEXT, role TEXT, drive_folder_id TEXT,
            github_repos_json TEXT NOT NULL DEFAULT '[]', obsidian_path TEXT,
            review_cadence_days INTEGER NOT NULL DEFAULT 14, last_activity_at TEXT,
            last_reviewed_at TEXT, created_at TEXT NOT NULL, deleted_at TEXT,
            updated_at TEXT NOT NULL
         );
         INSERT INTO para_items (id, slug, title, type, status, created_at, updated_at)
         VALUES ('p1', 'alpha', 'Alpha', 'project', 'active', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z');
         PRAGMA user_version = 19;",
    )?;

    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 21);

    // Existing row has NULL start_date/target_date.
    let (s, t): (Option<String>, Option<String>) = conn.query_row(
        "SELECT start_date, target_date FROM para_items WHERE id = 'p1'",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    assert_eq!((s, t), (None, None));

    // Re-running migrations and forcing schema_v20 step on an already-migrated DB is safe.
    db::migrations::apply(&conn)?;
    schema_v20::apply_if_needed(&conn, 19)?;

    // Partial-column recovery: only start_date exists while user_version is 19.
    let partial = Connection::open_in_memory()?;
    partial.execute_batch(
        "CREATE TABLE para_items (id TEXT PRIMARY KEY, start_date TEXT);
         PRAGMA user_version = 19;",
    )?;
    schema_v20::apply_if_needed(&partial, 19)?;
    let pver: i64 = partial.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(pver, 20);
    partial.execute(
        "INSERT INTO para_items (id, start_date, target_date) VALUES ('p2', '2027-01-01', '2027-02-01')",
        [],
    )?;
    Ok(())
}

#[tokio::test]
async fn para_period_set_keep_clear_validation_and_mcp() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Unset dates are omitted on responses.
    let (st, list0) = http_json(&base, "GET", "/v1/para", Some(&tok), None).await?;
    assert_eq!(st, 200);
    let seed_item = &list0["items"][0];
    assert!(seed_item.get("startDate").is_none());
    assert!(seed_item.get("targetDate").is_none());

    // Create with startDate and targetDate.
    let secret_title = "Private-Sentinel-Title-99";
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "startDate": "2027-02-01",
            "targetDate": "2027-04-30"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(created["item"]["startDate"], "2027-02-01");
    assert_eq!(created["item"]["targetDate"], "2027-04-30");

    // Upsert without keys preserves both stored dates.
    let (st, kept) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(kept["item"]["startDate"], "2027-02-01");
    assert_eq!(kept["item"]["targetDate"], "2027-04-30");

    // GET /v1/para, GET /v1/para/{id}, and GET /v1/today all include the dates.
    let (st, one) = http_json(&base, "GET", "/v1/para/proj-period", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(one["item"]["startDate"], "2027-02-01");
    assert_eq!(one["item"]["targetDate"], "2027-04-30");

    let (st, list1) = http_json(&base, "GET", "/v1/para", Some(&tok), None).await?;
    assert_eq!(st, 200);
    let found = list1["items"]
        .as_array()
        .ok_or("items not array")?
        .iter()
        .find(|i| i["id"] == "proj-period")
        .ok_or("missing proj-period")?;
    assert_eq!(found["startDate"], "2027-02-01");
    assert_eq!(found["targetDate"], "2027-04-30");

    let (st, today) = http_json(&base, "GET", "/v1/today", Some(&tok), None).await?;
    assert_eq!(st, 200);
    let today_item = today["paraItems"]
        .as_array()
        .ok_or("paraItems not array")?
        .iter()
        .find(|i| i["id"] == "proj-period")
        .ok_or("missing proj-period in today")?;
    assert_eq!(today_item["startDate"], "2027-02-01");
    assert_eq!(today_item["targetDate"], "2027-04-30");

    // Reject invalid dates and never echo title.
    for bad in ["", "2027-2-1", "2027-02-29", "not-a-date"] {
        let (st, err) = http_json(
            &base,
            "POST",
            "/v1/para",
            Some(&tok),
            Some(&json!({
                "id": "proj-period",
                "slug": "period-demo",
                "title": secret_title,
                "type": "project",
                "startDate": bad
            })),
        )
        .await?;
        assert_eq!(st, 400, "expected 400 for startDate={bad:?}");
        assert!(!err.to_string().contains(secret_title));
    }

    // Reject target earlier than start on create.
    let (st, err_new) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "slug": "bad-range",
            "title": secret_title,
            "type": "project",
            "startDate": "2027-05-01",
            "targetDate": "2027-04-01"
        })),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_new.to_string().contains(secret_title));

    // Reject start after stored target when targetDate is absent.
    let (st, err_start) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "startDate": "2027-05-01"
        })),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_start.to_string().contains(secret_title));

    // Reject target before stored start when startDate is absent.
    let (st, err_target) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "targetDate": "2027-01-31"
        })),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_target.to_string().contains(secret_title));

    // Same-day period is allowed.
    let (st, same_day) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "startDate": "2027-03-15",
            "targetDate": "2027-03-15"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(same_day["item"]["startDate"], "2027-03-15");
    assert_eq!(same_day["item"]["targetDate"], "2027-03-15");

    // Explicit null clears only the specified key.
    let (st, cleared_target) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "targetDate": null
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(cleared_target["item"]["startDate"], "2027-03-15");
    assert!(cleared_target["item"].get("targetDate").is_none());

    // MCP para_upsert sets target, keeps start; para_list returns both; explicit null clears.
    let (st, mcp_set) = mcp_call(
        &base,
        &tok,
        1,
        "para_upsert",
        json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "targetDate": "2027-06-01"
        }),
    )
    .await?;
    assert_eq!(st, 200);
    let mcp_item: Value = serde_json::from_str(
        mcp_set["result"]["content"][0]["text"]
            .as_str()
            .ok_or("missing mcp text")?,
    )?;
    assert_eq!(mcp_item["item"]["startDate"], "2027-03-15");
    assert_eq!(mcp_item["item"]["targetDate"], "2027-06-01");

    let (st, mcp_list) = mcp_call(&base, &tok, 2, "para_list", json!({})).await?;
    assert_eq!(st, 200);
    let list_val: Value = serde_json::from_str(
        mcp_list["result"]["content"][0]["text"]
            .as_str()
            .ok_or("missing mcp list text")?,
    )?;
    let mcp_found = list_val
        .as_array()
        .ok_or("mcp list not array")?
        .iter()
        .find(|i| i["id"] == "proj-period")
        .ok_or("missing proj-period in mcp list")?;
    assert_eq!(mcp_found["startDate"], "2027-03-15");
    assert_eq!(mcp_found["targetDate"], "2027-06-01");

    let (st, mcp_clear) = mcp_call(
        &base,
        &tok,
        3,
        "para_upsert",
        json!({
            "id": "proj-period",
            "slug": "period-demo",
            "title": secret_title,
            "type": "project",
            "startDate": null,
            "targetDate": null
        }),
    )
    .await?;
    assert_eq!(st, 200);
    let cleared_val: Value = serde_json::from_str(
        mcp_clear["result"]["content"][0]["text"]
            .as_str()
            .ok_or("missing mcp clear text")?,
    )?;
    assert!(cleared_val["item"].get("startDate").is_none());
    assert!(cleared_val["item"].get("targetDate").is_none());

    // Stored dates stayed cleared after MCP clear; verify via GET.
    let (st, final_get) = http_json(&base, "GET", "/v1/para/proj-period", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert!(final_get["item"].get("startDate").is_none());
    assert!(final_get["item"].get("targetDate").is_none());

    handle.abort();
    Ok(())
}

async fn mcp_call(
    base: &str,
    tok: &str,
    id: i64,
    name: &str,
    arguments: Value,
) -> Result<(u16, Value), Box<dyn std::error::Error>> {
    http_json(
        base,
        "POST",
        "/mcp",
        Some(tok),
        Some(&json!({
            "jsonrpc": "2.0",
            "id": id,
            "method": "tools/call",
            "params": { "name": name, "arguments": arguments }
        })),
    )
    .await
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
    let (head, rest) = text.split_once("\r\n\r\n").ok_or("invalid http response")?;
    let status: u16 = head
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
