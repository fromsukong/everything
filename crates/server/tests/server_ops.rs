use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db::{self, seed};
use everything_server::error::AppError;
use everything_server::middleware::auth::issue_token;
use everything_server::middleware::tokens::{list_tokens, revoke_token};
use everything_server::state::AppState;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[test]
fn parse_loopback_bind_accepts_only_loopback_addresses() {
    assert!(app::parse_loopback_bind("127.0.0.1:8788").is_ok());
    assert!(app::parse_loopback_bind("[::1]:8788").is_ok());
    assert!(app::parse_loopback_bind("127.0.0.2:8788").is_ok());

    assert!(app::parse_loopback_bind("0.0.0.0:8788").is_err());
    assert!(app::parse_loopback_bind("[::]:8788").is_err());
    assert!(app::parse_loopback_bind("192.0.2.1:8788").is_err());
    assert!(app::parse_loopback_bind("[::ffff:127.0.0.1]:8788").is_err());
    assert!(app::parse_loopback_bind("not-an-addr").is_err());
}

#[tokio::test]
async fn list_and_revoke_tokens_cli_helpers() -> Result<(), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let state = AppState::new(conn);
    let (id1, tok1) = state
        .write(|c| issue_token(c, "phone", &[TokenScope::ReadTasks], Some("pixel"), None))
        .await?;
    let (id2, tok2) = state
        .write(|c| issue_token(c, "dup-label", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (id3, _tok3) = state
        .write(|c| issue_token(c, "dup-label", &[TokenScope::ReadTasks], None, None))
        .await?;

    let listed = state.read(list_tokens).await?;
    assert_eq!(listed.len(), 3);
    let json_out = serde_json::to_string(&listed)?;
    assert!(!json_out.contains(&tok1));
    assert!(!json_out.contains(&tok2));
    assert!(!json_out.contains("tokenSha256"));

    // Ambiguous label refuses revocation.
    let err = state.write(|c| revoke_token(c, "dup-label")).await;
    assert!(matches!(err, Err(AppError::Conflict(_))));

    // Unknown target returns NotFound.
    let err = state.write(|c| revoke_token(c, "does-not-exist")).await;
    assert!(matches!(err, Err(AppError::NotFound(_))));

    // Revoking by unique label succeeds, second call reports already_revoked.
    let r1 = state.write(|c| revoke_token(c, "phone")).await?;
    assert_eq!(r1.id, id1);
    assert!(!r1.already_revoked);
    let r1_again = state.write(|c| revoke_token(c, "phone")).await?;
    assert!(r1_again.already_revoked);

    // Revoking one duplicate by exact id succeeds; then label is unambiguous!
    let r2 = state
        .write({
            let id2 = id2.clone();
            move |c| revoke_token(c, &id2)
        })
        .await?;
    assert_eq!(r2.id, id2);
    let r3 = state.write(|c| revoke_token(c, "dup-label")).await?;
    assert_eq!(r3.id, id3);

    // Revoked token is rejected with 401 over HTTP.
    let (base, handle) = spawn_server(state).await?;
    let (st, _) = http_json(&base, "GET", "/v1/tasks", Some(&tok1), None).await?;
    assert_eq!(st, 401);
    let (st, _) = http_json(&base, "GET", "/v1/tasks", Some(&tok2), None).await?;
    assert_eq!(st, 401);
    handle.abort();
    Ok(())
}

#[tokio::test]
async fn para_upsert_without_id_updates_existing_slug() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| issue_token(c, "cli", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Existing seeded slug "everything" (id = "proj-everything", repos = ["fromsukong/everything"]).
    let (st, updated) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "slug": "everything",
            "title": "Everything OS",
            "type": "project"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(updated["item"]["id"], "proj-everything");
    assert_eq!(updated["item"]["title"], "Everything OS");
    assert_eq!(
        updated["item"]["githubRepos"],
        json!(["fromsukong/everything"])
    );

    // Providing githubRepos replaces it cleanly.
    let (st, updated_repos) = http_json(
        &base,
        "POST",
        "/v1/para",
        Some(&tok),
        Some(&json!({
            "slug": "everything",
            "title": "Everything OS",
            "type": "project",
            "githubRepos": ["fromsukong/everything", "example/other"]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(
        updated_repos["item"]["githubRepos"],
        json!(["fromsukong/everything", "example/other"])
    );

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
