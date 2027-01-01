use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db::{self, seed};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[tokio::test]
async fn task_create_client_uuid_is_idempotent_in_any_state()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    // Invalid UUID rejected.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "id": "not-a-uuid", "title": "Bad" })),
    )
    .await?;
    assert_eq!(st, 400);

    let client_id = "11111111-2222-4333-8444-555555555555";
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "id": client_id, "title": "Original", "priority": 2 })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(created["task"]["id"], client_id);
    assert_eq!(created["task"]["status"], "inbox");

    // Re-post with different title returns original unchanged with 200.
    let (st, dup) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "id": client_id, "title": "Different", "priority": 4 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(dup["task"]["title"], "Original");
    assert_eq!(dup["task"]["priority"], 2);

    // Soft-delete row; re-post STILL returns the existing row unchanged with 200.
    state
        .write(move |c| {
            c.execute(
                "UPDATE tasks SET deleted_at = '2026-12-30T00:00:00Z' WHERE id = ?1",
                [client_id],
            )?;
            Ok(())
        })
        .await?;
    let (st, dup_deleted) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "id": client_id, "title": "Resurrect?" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(dup_deleted["task"]["title"], "Original");

    // MCP task_create also accepts optional id UUID.
    let mcp_id = "22222222-2222-4333-8444-555555555555";
    let (st, m1) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok),
        Some(&json!({
            "jsonrpc": "2.0", "id": 1, "method": "tools/call",
            "params": { "name": "task_create", "arguments": { "id": mcp_id, "title": "Via MCP" } }
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let t1: Value = serde_json::from_str(
        m1["result"]["content"][0]["text"]
            .as_str()
            .ok_or("no text")?,
    )?;
    assert_eq!(t1["id"], mcp_id);
    let (_, m2) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok),
        Some(&json!({
            "jsonrpc": "2.0", "id": 2, "method": "tools/call",
            "params": { "name": "task_create", "arguments": { "id": mcp_id, "title": "Changed" } }
        })),
    )
    .await?;
    let t2: Value = serde_json::from_str(
        m2["result"]["content"][0]["text"]
            .as_str()
            .ok_or("no text")?,
    )?;
    assert_eq!(t2["title"], "Via MCP");

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn task_complete_is_idempotent_ignores_rev_and_guards_archived_deleted()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "title": "Finish me" })),
    )
    .await?;
    assert_eq!(st, 201);
    let id = created["task"]["id"].as_str().ok_or("no id")?.to_string();

    // Complete with wrong rev (accepted and ignored).
    let (st, c1) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{id}/complete"),
        Some(&tok),
        Some(&json!({ "rev": 99 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(c1["status"], "done");
    assert_eq!(c1["rev"], 1);

    // Already done with empty body returns 200 unchanged (rev stays 1).
    let (st, c2) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(c2["rev"], 1);

    // Also works with expectedRev ignored.
    let (st, c3) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{id}/complete"),
        Some(&tok),
        Some(&json!({ "expectedRev": 42 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(c3["rev"], 1);

    // Missing -> 404.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks/missing/complete",
        Some(&tok),
        Some(&json!({})),
    )
    .await?;
    assert_eq!(st, 404);

    // Soft-deleted -> 404.
    let (st, del_task) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "title": "Gone" })),
    )
    .await?;
    assert_eq!(st, 201);
    let del_id = del_task["task"]["id"].as_str().ok_or("no id")?.to_string();
    state
        .write({
            let del_id = del_id.clone();
            move |c| {
                c.execute(
                    "UPDATE tasks SET deleted_at = '2026-12-30T00:00:00Z' WHERE id = ?1",
                    [del_id],
                )?;
                Ok(())
            }
        })
        .await?;
    let (st, _) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{del_id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 404);

    // Archived -> 409.
    let (st, arch_task) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "title": "Archived", "status": "archived" })),
    )
    .await?;
    assert_eq!(st, 201);
    let arch_id = arch_task["task"]["id"].as_str().ok_or("no id")?.to_string();
    let (st, _) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{arch_id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 409);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn task_list_filters_comma_all_default_and_get_by_id()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    let mut ids = Vec::new();
    for status in ["inbox", "todo", "doing", "done", "archived"] {
        let (st, res) = http_json(
            &base,
            "POST",
            "/v1/tasks",
            Some(&tok),
            Some(&json!({ "title": format!("task-{status}"), "status": status })),
        )
        .await?;
        assert_eq!(st, 201);
        ids.push((
            status,
            res["task"]["id"].as_str().ok_or("no id")?.to_string(),
        ));
    }

    let collect_statuses = |body: &Value| -> Vec<String> {
        let mut out: Vec<String> = body["tasks"]
            .as_array()
            .into_iter()
            .flatten()
            .filter_map(|t| t["status"].as_str().map(ToOwned::to_owned))
            .collect();
        out.sort();
        out
    };

    // Default returns inbox, todo, doing only.
    let (st, def) = http_json(&base, "GET", "/v1/tasks", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(collect_statuses(&def), vec!["doing", "inbox", "todo"]);

    // Comma list.
    let (st, pair) = http_json(
        &base,
        "GET",
        "/v1/tasks?status=done,archived",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(collect_statuses(&pair), vec!["archived", "done"]);

    // `all` returns everything.
    let (st, all) = http_json(&base, "GET", "/v1/tasks?status=all", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        collect_statuses(&all),
        vec!["archived", "doing", "done", "inbox", "todo"]
    );

    // Invalid status value -> 400.
    let (st, _) = http_json(&base, "GET", "/v1/tasks?status=bogus", Some(&tok), None).await?;
    assert_eq!(st, 400);

    // GET /v1/tasks/{id} works for done/archived too, 404 for missing.
    let done_id = &ids[3].1;
    let (st, got) = http_json(
        &base,
        "GET",
        &format!("/v1/tasks/{done_id}"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(got["task"]["status"], "done");
    let (st, _) = http_json(&base, "GET", "/v1/tasks/missing", Some(&tok), None).await?;
    assert_eq!(st, 404);

    // MCP task_list default matches (no done/archived).
    let (st, mcp_res) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok),
        Some(&json!({
            "jsonrpc": "2.0", "id": 1, "method": "tools/call",
            "params": { "name": "task_list", "arguments": {} }
        })),
    )
    .await?;
    assert_eq!(st, 200);
    let parsed: Vec<Value> = serde_json::from_str(
        mcp_res["result"]["content"][0]["text"]
            .as_str()
            .ok_or("no text")?,
    )?;
    assert_eq!(parsed.len(), 3);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn github_sync_three_way_merge_rules() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    // 1. Insert new link with priority 1 and paraItemId null.
    let (st, s1) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "https://github.com/fromsukong/everything/issues/10",
            "title": "Title v1",
            "notes": "Notes v1",
            "status": "todo",
            "priority": 1
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s1["accepted"], 1);
    let id = s1["tasks"][0]["id"].as_str().ok_or("no id")?.to_string();

    // Local edits title + marks done + leaves notes matching snapshot.
    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{id}"),
        Some(&tok),
        Some(&json!({ "expectedRev": 0, "title": "Local title", "status": "done" })),
    )
    .await?;
    assert_eq!(st, 200);

    // 2. Remote changes title, notes, priority, fills paraItemId, updates URL, stays open.
    // Expected: local title wins, remote notes apply (local matched snapshot),
    // status stays done (remote closed didn't change), priority stays 1,
    // paraItemId fills from null, externalUrl updates.
    let (st, s2) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "https://github.com/fromsukong/everything/issues/10?v=2",
            "title": "Remote title v2",
            "notes": "Notes v2",
            "status": "todo",
            "priority": 4,
            "paraItemId": "proj-everything"
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    let t = &s2["tasks"][0];
    assert_eq!(t["title"], "Local title");
    assert_eq!(t["notes"], "Notes v2");
    assert_eq!(t["status"], "done");
    assert_eq!(t["priority"], 1);
    assert_eq!(t["paraItemId"], "proj-everything");
    assert_eq!(
        t["externalUrl"],
        "https://github.com/fromsukong/everything/issues/10?v=2"
    );
    assert_eq!(t["rev"], 2);

    // 3. Remote closes then reopens -> reopened moves local done to todo.
    // First close (local already done, so visible_changed = false -> rev stays 2!).
    let (st, s3) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "https://github.com/fromsukong/everything/issues/10?v=2",
            "title": "Remote title v2",
            "notes": "Notes v2",
            "status": "done",
            "paraItemId": "area-health"
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s3["updated"], 0);
    assert_eq!(s3["tasks"][0]["rev"], 2);
    // Existing non-null paraItemId must NOT be overwritten.
    assert_eq!(s3["tasks"][0]["paraItemId"], "proj-everything");

    // Reopen -> local was done, so becomes todo and rev bumps to 3.
    let (st, s4) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "https://github.com/fromsukong/everything/issues/10?v=2",
            "title": "Remote title v2",
            "notes": "Notes v2",
            "status": "todo"
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s4["updated"], 1);
    assert_eq!(s4["tasks"][0]["status"], "todo");
    assert_eq!(s4["tasks"][0]["rev"], 3);

    // 4. Archived task is never changed by close or reopen.
    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{id}"),
        Some(&tok),
        Some(&json!({ "expectedRev": 3, "status": "archived" })),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, s5) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#10",
            "externalUrl": "https://github.com/fromsukong/everything/issues/10?v=2",
            "title": "Remote title v2",
            "notes": "Notes v2",
            "status": "done"
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s5["tasks"][0]["status"], "archived");
    assert_eq!(s5["tasks"][0]["rev"], 4);

    // 5. Existing row with NO snapshot: keeps local values, marks done if closed, stores snapshot.
    state
        .write(|c| {
            c.execute(
                "INSERT INTO tasks (id, title, notes, status, priority, rev, created_at, updated_at,
                    external_source, external_id, external_url, external_snapshot)
                 VALUES ('legacy-gh', 'Legacy local', 'Keep me', 'todo', 2, 0,
                    '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z',
                    'github', 'fromsukong/everything#99', 'https://github.com/fromsukong/everything/issues/99', NULL)",
                [],
            )?;
            Ok(())
        })
        .await?;
    let (st, s6) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#99",
            "externalUrl": "https://github.com/fromsukong/everything/issues/99",
            "title": "Remote legacy",
            "notes": "Remote notes",
            "status": "done",
            "priority": 4
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s6["tasks"][0]["title"], "Legacy local");
    assert_eq!(s6["tasks"][0]["notes"], "Keep me");
    assert_eq!(s6["tasks"][0]["status"], "done");
    assert_eq!(s6["tasks"][0]["priority"], 2);
    assert_eq!(s6["tasks"][0]["rev"], 1);

    // 6. Soft-deleted linked task is skipped, never re-created.
    state
        .write(|c| {
            c.execute(
                "UPDATE tasks SET deleted_at = '2026-12-30T00:00:00Z' WHERE id = 'legacy-gh'",
                [],
            )?;
            Ok(())
        })
        .await?;
    let (st, s7) = http_json(
        &base,
        "POST",
        "/v1/tasks/sync-external",
        Some(&tok),
        Some(&json!({ "tasks": [{
            "externalSource": "github",
            "externalId": "fromsukong/everything#99",
            "externalUrl": "https://github.com/fromsukong/everything/issues/99",
            "title": "Should skip",
            "status": "todo"
        }]})),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s7["accepted"], 0);
    assert_eq!(s7["updated"], 0);
    assert_eq!(s7["tasks"], json!([]));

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
