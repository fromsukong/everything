//! HTTP integration tests for `/v1/career`: scopes, CRUD, validation, privacy, and client.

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
    read_only: String,
    write_only: String,
    unrelated: String,
}

async fn server() -> Result<(SocketAddr, Tokens), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 20);
    let (_, both) = issue_token(
        &conn,
        "both",
        &parse_scopes_csv("read:money,write:money")?,
        None,
        None,
    )?;
    let (_, read_only) = issue_token(&conn, "rm", &parse_scopes_csv("read:money")?, None, None)?;
    let (_, write_only) = issue_token(&conn, "wm", &parse_scopes_csv("write:money")?, None, None)?;
    let (_, unrelated) = issue_token(
        &conn,
        "other",
        &parse_scopes_csv("read:health,write:plan")?,
        None,
        None,
    )?;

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
            read_only,
            write_only,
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
async fn career_scopes_and_privacy_safe_errors() -> TestResult {
    let (addr, t) = server().await?;

    // Missing read:money refused.
    let (st, _) = call(addr, "GET", "/v1/career", &t.unrelated, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(addr, "GET", "/v1/career", &t.write_only, None).await?;
    assert_eq!(st, 403);
    let (st, body) = call(addr, "GET", "/v1/career", &t.read_only, None).await?;
    assert_eq!(st, 200);
    let empty: Value = serde_json::from_str(&body)?;
    assert_eq!(empty["roles"], json!([]));
    assert_eq!(
        empty["summary"],
        json!({
            "currentMonthlySatang": null,
            "firstMonthlySatang": null,
            "changePercent": null,
            "totalMonths": 0
        })
    );

    // Missing write:money refused BEFORE body parsing (malformed JSON still returns 403).
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r1",
        &t.read_only,
        Some("{not-json-Northstar".to_string()),
    )
    .await?;
    assert_eq!(st, 403);
    assert!(!body.contains("Northstar"));
    let (st, _) = call(addr, "DELETE", "/v1/career/roles/r1", &t.read_only, None).await?;
    assert_eq!(st, 403);
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r1/pay/p1",
        &t.read_only,
        Some("{bad-888888".to_string()),
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = call(
        addr,
        "DELETE",
        "/v1/career/roles/r1/pay/p1",
        &t.read_only,
        None,
    )
    .await?;
    assert_eq!(st, 403);

    // Validation errors never echo company names, titles, notes, or amounts.
    let secret_company = "X".repeat(121) + "Quarryline";
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-bad",
        &t.both,
        Some(
            json!({
                "company": secret_company,
                "title": "Lead Architect",
                "startDate": "2024-01-01"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("Quarryline"));
    assert!(!body.contains("Lead Architect"));

    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-bad",
        &t.both,
        Some(
            json!({
                "company": "Quarryline",
                "title": "Y".repeat(121),
                "startDate": "2024-01-01"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("Quarryline"));
    assert!(!body.contains("YYY"));

    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-bad",
        &t.both,
        Some(
            json!({
                "company": "Quarryline",
                "title": "Staff Builder",
                "startDate": "2024-06-01",
                "endDate": "2024-05-01"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("Quarryline"));

    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-bad",
        &t.both,
        Some(
            json!({
                "company": "Quarryline",
                "title": "Staff Builder",
                "startDate": "2024-01-01",
                "notes": "N".repeat(4001)
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("NNN"));

    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-bad",
        &t.both,
        Some(r#"{"company":"Quarryline","amount":9876543"#.to_string()),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!body.contains("Quarryline"));
    assert!(!body.contains("9876543"));

    // Create a valid role to test pay validation.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r1",
        &t.both,
        Some(
            json!({
                "company": "Northstar Labs",
                "title": "Engineer",
                "startDate": "2025-01-01"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);

    for bad_amount in [
        json!(0),
        json!(-500),
        json!(10_000_000_000_001i64),
        json!(123.45),
    ] {
        let (st, body) = call(
            addr,
            "PUT",
            "/v1/career/roles/r1/pay/p-bad",
            &t.both,
            Some(
                json!({
                    "effectiveDate": "2025-01-01",
                    "monthlySatang": bad_amount
                })
                .to_string(),
            ),
        )
        .await?;
        assert_eq!(st, 400);
        assert!(!body.contains("10000000000001"));
        assert!(!body.contains("-500"));
        assert!(!body.contains("123.45"));
    }

    // Pay on non-existent role returns 404.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/missing/pay/p1",
        &t.both,
        Some(
            json!({
                "effectiveDate": "2025-01-01",
                "monthlySatang": 5_000_000
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 404);
    Ok(())
}

#[tokio::test]
async fn career_crud_idempotency_conflict_and_soft_delete_cascade() -> TestResult {
    let (addr, t) = server().await?;
    let today = today_bkk()?;
    let future = today
        .checked_add_days(Days::new(30))
        .ok_or("date overflow")?
        .to_string();

    // Put older closed role.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-old",
        &t.both,
        Some(
            json!({
                "company": "Paperkite Co",
                "title": "Intern",
                "startDate": "2023-01-01",
                "endDate": "2023-12-31",
                "notes": "First job"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);

    // Idempotent PUT updates with 200.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-old",
        &t.both,
        Some(
            json!({
                "company": "Paperkite Co",
                "title": "Junior Dev",
                "startDate": "2023-01-01",
                "endDate": "2023-12-31"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 200);
    let updated: Value = serde_json::from_str(&body)?;
    assert_eq!(updated["role"]["title"], "Junior Dev");
    assert_eq!(updated["role"]["notes"], Value::Null);
    assert_eq!(updated["role"]["months"], 12);

    // Add pay to old role.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-old/pay/p1",
        &t.both,
        Some(
            json!({
                "effectiveDate": "2023-01-01",
                "monthlySatang": 3_000_000,
                "bonusSatang": 500_000,
                "note": "Start"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);

    // Current role + pay entries (including future raise).
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-now",
        &t.both,
        Some(
            json!({
                "company": "Northstar Labs",
                "title": "Senior Dev",
                "startDate": "2024-01-01"
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);

    // Same pay id under another active role returns 409 Conflict.
    let (st, body) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-now/pay/p1",
        &t.both,
        Some(
            json!({
                "effectiveDate": "2024-01-01",
                "monthlySatang": 6_000_000
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 409);
    assert!(!body.contains("Northstar"));
    assert!(!body.contains("6000000"));

    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-now/pay/p2",
        &t.both,
        Some(
            json!({
                "effectiveDate": "2024-01-01",
                "monthlySatang": 5_400_000
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-now/pay/p3",
        &t.both,
        Some(
            json!({
                "effectiveDate": future,
                "monthlySatang": 8_000_000
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 201);

    // Verify GET /v1/career shape, order, and summary.
    let (st, body) = call(addr, "GET", "/v1/career", &t.read_only, None).await?;
    assert_eq!(st, 200);
    let view: Value = serde_json::from_str(&body)?;
    assert_eq!(view["roles"][0]["id"], "r-now");
    assert_eq!(view["roles"][1]["id"], "r-old");
    assert_eq!(view["roles"][0]["pay"][0]["id"], "p2");
    assert_eq!(view["roles"][0]["pay"][1]["id"], "p3");
    assert_eq!(view["summary"]["currentMonthlySatang"], 5_400_000);
    assert_eq!(view["summary"]["firstMonthlySatang"], 3_000_000);
    assert_eq!(view["summary"]["changePercent"], 80);

    // Soft-delete old role -> cascades to its pay (p1), so first pay becomes p2 (5_400_000).
    let (st, _) = call(addr, "DELETE", "/v1/career/roles/r-old", &t.both, None).await?;
    assert_eq!(st, 204);
    let (st, body) = call(addr, "GET", "/v1/career", &t.read_only, None).await?;
    assert_eq!(st, 200);
    let after: Value = serde_json::from_str(&body)?;
    assert_eq!(after["roles"].as_array().map(Vec::len), Some(1));
    assert_eq!(after["summary"]["firstMonthlySatang"], 5_400_000);
    assert_eq!(after["summary"]["changePercent"], 0);

    // Verify pay p1 was soft-deleted and cannot be fetched via GET, and adding a pay on deleted role fails 404.
    let (st, _) = call(
        addr,
        "PUT",
        "/v1/career/roles/r-old/pay/p-new",
        &t.both,
        Some(
            json!({
                "effectiveDate": "2023-06-01",
                "monthlySatang": 3_500_000
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(st, 404);

    // Soft-delete single pay entry.
    let (st, _) = call(
        addr,
        "DELETE",
        "/v1/career/roles/r-now/pay/p3",
        &t.both,
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, body) = call(addr, "GET", "/v1/career", &t.read_only, None).await?;
    assert_eq!(st, 200);
    let final_view: Value = serde_json::from_str(&body)?;
    assert_eq!(
        final_view["roles"][0]["pay"].as_array().map(Vec::len),
        Some(1)
    );
    assert_eq!(final_view["roles"][0]["pay"][0]["id"], "p2");
    Ok(())
}

#[test]
fn upgrades_from_v17_to_v18() -> TestResult {
    let conn = rusqlite::Connection::open_in_memory()?;
    conn.execute_batch("PRAGMA user_version = 17;")?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 20);
    let tables: i64 = conn.query_row(
        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('career_roles', 'career_pay')",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(tables, 2);
    Ok(())
}
