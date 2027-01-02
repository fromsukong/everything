//! HTTP integration tests for `/v1/profile`: scopes, validation, privacy, idempotency, and v19 migration.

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

struct Tokens {
    both: String,
    read_health: String,
    write_plan: String,
    unrelated: String,
}

async fn server() -> Result<(SocketAddr, Tokens), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 23);
    let (_, both) = issue_token(
        &conn,
        "both",
        &parse_scopes_csv("read:health,write:plan")?,
        None,
        None,
    )?;
    let (_, read_health) = issue_token(&conn, "rh", &parse_scopes_csv("read:health")?, None, None)?;
    let (_, write_plan) = issue_token(&conn, "wp", &parse_scopes_csv("write:plan")?, None, None)?;
    let (_, unrelated) = issue_token(&conn, "other", &parse_scopes_csv("read:money")?, None, None)?;

    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(AppState::new(conn));
    tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((
        addr,
        Tokens {
            both,
            read_health,
            write_plan,
            unrelated,
        },
    ))
}

async fn call(
    addr: SocketAddr,
    method: &str,
    path: &str,
    token: &str,
    body: Option<String>,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.unwrap_or_default();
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
    let (head, resp_body) = text.split_once("\r\n\r\n").ok_or("invalid HTTP response")?;
    let status = head.split_whitespace().nth(1).ok_or("missing status")?;
    Ok((status.parse()?, resp_body.to_string()))
}

fn today_bkk() -> Result<NaiveDate, Box<dyn std::error::Error>> {
    let s = local_day_bkk(&Utc::now().to_rfc3339())?;
    Ok(NaiveDate::parse_from_str(&s, "%Y-%m-%d")?)
}

#[tokio::test]
async fn profile_scopes_and_privacy_safe_validation() -> TestResult {
    let (addr, t) = server().await?;
    let today = today_bkk()?;
    let tomorrow = today
        .checked_add_days(Days::new(1))
        .ok_or("tomorrow overflow")?
        .to_string();

    // GET requires read:health.
    let (st, _) = call(addr, "GET", "/v1/profile", &t.unrelated, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "GET", "/v1/profile", &t.write_plan, None).await?;
    assert_eq!(st, 403);
    let (st, body) = call(addr, "GET", "/v1/profile", &t.read_health, None).await?;
    assert_eq!(st, 200);
    let empty: Value = serde_json::from_str(&body)?;
    assert_eq!(
        empty,
        json!({
            "birthDate": null,
            "periods": null,
            "name": null,
            "phone": null,
            "email": null,
            "location": null,
            "purpose": null,
            "hasPhoto": false,
            "photoUpdatedAt": null
        })
    );

    // PUT requires write:plan BEFORE parsing body (malformed JSON returns 403, not 400).
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.read_health,
        Some("{bad-json-2000-03-15".to_string()),
    )
    .await?;
    assert_eq!(st, 403);
    assert!(!body.contains("2000-03-15"));

    // Validation errors reject invalid/out-of-range dates without echoing input.
    for payload in [
        json!({ "birthDate": "1899-12-31" }).to_string(),
        json!({ "birthDate": tomorrow.clone() }).to_string(),
        json!({ "birthDate": "2001-02-29" }).to_string(),
        json!({ "birthDate": "2000-3-15" }).to_string(),
        json!({ "birthDate": 20000315 }).to_string(),
        "{not-valid-1999-07-04".to_string(),
    ] {
        let (st, body) = call(addr, "PUT", "/v1/profile", &t.both, Some(payload)).await?;
        assert_eq!(st, 400);
        assert!(!body.contains("1899-12-31"));
        assert!(!body.contains(&tomorrow));
        assert!(!body.contains("2001-02-29"));
        assert!(!body.contains("2000-3-15"));
        assert!(!body.contains("20000315"));
        assert!(!body.contains("1999-07-04"));
    }

    // Profile is NOT exposed via MCP tools/list.
    let (st, body) = call(
        addr,
        "POST",
        "/mcp",
        &t.both,
        Some(json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(!body.to_lowercase().contains("profile"));
    assert!(!body.to_lowercase().contains("birth"));
    assert!(!body.to_lowercase().contains("purpose"));
    Ok(())
}

#[tokio::test]
async fn profile_put_is_idempotent_and_clears_with_null() -> TestResult {
    let (addr, t) = server().await?;

    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "birthDate": "2000-03-15" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    let first: Value = serde_json::from_str(&body)?;
    assert_eq!(first["birthDate"], "2000-03-15");
    assert_eq!(
        first["periods"]["upcoming"].as_array().map(Vec::len),
        Some(5)
    );

    // Idempotent repeat.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "birthDate": "2000-03-15" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(serde_json::from_str::<Value>(&body)?, first);

    // Update to new date via write_plan, read via read_health.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "birthDate": "2004-02-29" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, body) = call(addr, "GET", "/v1/profile", &t.read_health, None).await?;
    assert_eq!(st, 200);
    let updated: Value = serde_json::from_str(&body)?;
    assert_eq!(updated["birthDate"], "2004-02-29");
    assert!(updated["periods"]["age"].is_i64());
    assert!(updated["periods"]["year"]["start"].is_string());
    assert!(updated["periods"]["current"]["number"].is_u64());

    // Clear with explicit null.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "birthDate": null }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?,
        json!({
            "birthDate": null,
            "periods": null,
            "name": null,
            "phone": null,
            "email": null,
            "location": null,
            "purpose": null,
            "hasPhoto": false,
            "photoUpdatedAt": null
        })
    );
    Ok(())
}

#[test]
fn upgrades_from_v18_to_v19_and_enforces_single_row() -> TestResult {
    let conn = rusqlite::Connection::open_in_memory()?;
    conn.execute_batch("PRAGMA user_version = 18;")?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 23);
    let err = conn.execute(
        "INSERT INTO profile (id, birth_date, updated_at) VALUES (2, '2000-03-15', '2027-01-01T00:00:00Z')",
        [],
    );
    assert!(err.is_err());
    Ok(())
}

#[tokio::test]
async fn profile_purpose_supports_newlines_tristate_and_redaction() -> TestResult {
    let (addr, t) = server().await?;

    // Set name + multiline purpose.
    let multiline = "Stay healthy\r\nBuild useful things\nBe present with family";
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "name": "Sam Example", "purpose": multiline }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    let saved: Value = serde_json::from_str(&body)?;
    assert_eq!(
        saved["purpose"],
        "Stay healthy\nBuild useful things\nBe present with family"
    );

    // Omitted purpose leaves it unchanged while updating name.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "name": "Sam Updated" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    let kept: Value = serde_json::from_str(&body)?;
    assert_eq!(kept["name"], "Sam Updated");
    assert_eq!(
        kept["purpose"],
        "Stay healthy\nBuild useful things\nBe present with family"
    );

    // GET returns purpose.
    let (st, body) = call(addr, "GET", "/v1/profile", &t.read_health, None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&body)?["purpose"],
        "Stay healthy\nBuild useful things\nBe present with family"
    );

    // >500 chars and non-newline control chars rejected without echoing input.
    let too_long = "a".repeat(501);
    let (st, err_body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "purpose": too_long }).to_string()),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_body.contains("aaaaa"));

    let with_ctrl = "secret\u{0007}line";
    let (st, err_body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "purpose": with_ctrl }).to_string()),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_body.contains("secret"));

    // Whitespace-only clears purpose.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "purpose": "  \n  " }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(serde_json::from_str::<Value>(&body)?["purpose"].is_null());

    // Set again, then clear with null.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "purpose": "Line one\nLine two" }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/profile",
        &t.write_plan,
        Some(json!({ "purpose": null }).to_string()),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(serde_json::from_str::<Value>(&body)?["purpose"].is_null());
    Ok(())
}
