//! Integration tests for personal CRM contact fields, privacy, balances, and delete rules.

mod support;

use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use support::{TestResult, send, send_json, spawn, today_bkk};

async fn server_with_token(scopes: &str) -> TestResult<(AppState, SocketAddr, String)> {
    let state = AppState::new(db::open_in_memory()?);
    let parsed = parse_scopes_csv(scopes)?;
    let (_, token) = state
        .write(move |c| issue_token(c, "t", &parsed, None, None))
        .await?;
    let addr = spawn(state.clone()).await?;
    Ok((state, addr, token))
}

fn response_error_text(response: &support::RawResponse) -> String {
    response.text().unwrap_or_default()
}

#[tokio::test]
async fn contacts_scopes_tristate_validation_and_privacy() -> TestResult {
    let state = AppState::new(db::open_in_memory()?);
    let (_, full) = state
        .write(|c| {
            issue_token(
                c,
                "full",
                &parse_scopes_csv("read:money,write:money")?,
                None,
                None,
            )
        })
        .await?;
    let (_, read_only) = state
        .write(|c| issue_token(c, "ro", &parse_scopes_csv("read:money")?, None, None))
        .await?;
    let (_, write_only) = state
        .write(|c| issue_token(c, "wo", &parse_scopes_csv("write:money")?, None, None))
        .await?;
    let (_, unrelated) = state
        .write(|c| {
            issue_token(
                c,
                "other",
                &parse_scopes_csv("read:health,write:plan")?,
                None,
                None,
            )
        })
        .await?;
    let addr = spawn(state.clone()).await?;

    // Auth and money scopes on every contacts route.
    let r = send_json(addr, "GET", "/v1/contacts", None, None).await?;
    assert_eq!(r.status, 401);
    for tok in [&write_only, &unrelated] {
        let r = send_json(addr, "GET", "/v1/contacts", Some(tok), None).await?;
        assert_eq!(r.status, 403);
    }
    let r = send_json(addr, "GET", "/v1/contacts", Some(&read_only), None).await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["contacts"], json!([]));

    // Scope is enforced before parsing the body; errors never echo payloads.
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&read_only),
        b"{\"name\":\"SECRET_PAYLOAD",
        Some("application/json"),
    )
    .await?;
    assert_eq!(r.status, 403);
    assert!(!response_error_text(&r).contains("SECRET"));

    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&write_only),
        Some(json!({ "name": "Maya Chen" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-full",
        Some(&read_only),
        None,
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-full",
        Some(&unrelated),
        None,
    )
    .await?;
    assert_eq!(r.status, 403);

    // Full contact shape with newlines in note/howMet and MM-DD birthday.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({
            "name": "  Maya Chen  ",
            "note": "Line one\nLine two",
            "relationship": "colleague",
            "howMet": "Met at\nconference",
            "firstMetOn": "2026-03-04",
            "birthday": "02-29"
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let v: Value = r.json()?;
    assert_eq!(
        v["contact"],
        json!({
            "id": "c-full",
            "name": "Maya Chen",
            "note": "Line one\nLine two",
            "balanceSatang": 0,
            "relationship": "colleague",
            "howMet": "Met at\nconference",
            "firstMetOn": "2026-03-04",
            "birthday": "02-29",
            "hasPhoto": false,
            "photoUpdatedAt": null,
            "lastMetOn": null,
            "minutesTogether90d": 0
        })
    );

    // Old clients sending only {name, note} must preserve new CRM fields.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({ "name": "Maya Chen", "note": "Updated note" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let c = r.json()?["contact"].clone();
    assert_eq!(c["note"], "Updated note");
    assert_eq!(c["relationship"], "colleague");
    assert_eq!(c["howMet"], "Met at\nconference");
    assert_eq!(c["firstMetOn"], "2026-03-04");
    assert_eq!(c["birthday"], "02-29");

    // Omitting note also keeps it.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({ "name": "Maya Chen" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["contact"]["note"], "Updated note");

    // Explicit null clears every optional field.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({
            "name": "Maya Chen",
            "note": null,
            "relationship": null,
            "howMet": null,
            "firstMetOn": null,
            "birthday": null
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let c = r.json()?["contact"].clone();
    for key in ["note", "relationship", "howMet", "firstMetOn", "birthday"] {
        assert_eq!(c[key], Value::Null, "field {key} should be cleared");
    }

    // Set all fields again (with a full YYYY-MM-DD birthday), then clear with "".
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({
            "name": "Maya Chen",
            "note": "Note\nwith newline",
            "relationship": "friend",
            "howMet": "How\nwe met",
            "firstMetOn": "2025-02-03",
            "birthday": "1991-12-31"
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let c = r.json()?["contact"].clone();
    assert_eq!(c["note"], "Note\nwith newline");
    assert_eq!(c["relationship"], "friend");
    assert_eq!(c["howMet"], "How\nwe met");
    assert_eq!(c["firstMetOn"], "2025-02-03");
    assert_eq!(c["birthday"], "1991-12-31");

    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-full",
        Some(&full),
        Some(json!({
            "name": "Maya Chen",
            "note": "",
            "relationship": "   ",
            "howMet": "",
            "firstMetOn": "",
            "birthday": ""
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let c = r.json()?["contact"].clone();
    for key in ["note", "relationship", "howMet", "firstMetOn", "birthday"] {
        assert_eq!(
            c[key],
            Value::Null,
            "field {key} should clear on empty string"
        );
    }

    // Validation rules and privacy-safe errors.
    let secret_note = format!("SECRET_NOTE_{}", "N".repeat(4001));
    let secret_name = format!("SECRET_NAME_{}", "S".repeat(121));
    let secret_relationship = format!("SECRET_REL_{}", "R".repeat(61));
    let secret_how = format!("SECRET_HOW_{}", "H".repeat(1001));
    let cases = vec![
        json!({ "name": "   " }),
        json!({ "name": secret_name }),
        json!({ "name": "Valid", "note": secret_note }),
        json!({ "name": "Valid", "relationship": secret_relationship }),
        json!({ "name": "Valid", "relationship": "two\nlines" }),
        json!({ "name": "Valid", "howMet": secret_how }),
        json!({ "name": "Valid", "note": "bad\u{0007}control" }),
        json!({ "name": "Valid", "firstMetOn": "2026-02-30" }),
        json!({ "name": "Valid", "firstMetOn": "2026-1-1" }),
        json!({ "name": "Valid", "birthday": "13-40" }),
        json!({ "name": "Valid", "birthday": "2026-02-30" }),
    ];
    for body in cases {
        let r = send_json(addr, "PUT", "/v1/contacts/c-bad", Some(&full), Some(body)).await?;
        assert_eq!(r.status, 400);
        let text = response_error_text(&r);
        assert!(
            !text.contains("SECRET"),
            "error must not echo payload: {text}"
        );
        assert!(!text.contains("bad"), "error must not echo payload: {text}");
    }

    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-bad",
        Some(&full),
        b"{\"name\":\"SECRET_MALFORMED\"",
        Some("application/json"),
    )
    .await?;
    assert_eq!(r.status, 400);
    assert!(!response_error_text(&r).contains("SECRET"));
    Ok(())
}

#[tokio::test]
async fn contacts_list_sorting_balance_and_delete_rules() -> TestResult {
    let (_state, addr, token) = server_with_token("read:money,write:money").await?;
    let today = today_bkk()?.format("%Y-%m-%d").to_string();

    for (id, name) in [
        ("c-zeta", "zeta"),
        ("c-alpha", "Alpha"),
        ("c-beta", "beta"),
        ("c-debt", "Debtor"),
    ] {
        let r = send_json(
            addr,
            "PUT",
            &format!("/v1/contacts/{id}"),
            Some(&token),
            Some(json!({ "name": name })),
        )
        .await?;
        assert_eq!(r.status, 200);
    }

    // Balance from an unlinked they_owe entry.
    let r = send_json(
        addr,
        "PUT",
        "/v1/money/owes/owe-1",
        Some(&token),
        Some(json!({
            "contactId": "c-debt",
            "kind": "they_owe",
            "amountSatang": 12345,
            "occurredOn": today,
            "note": "Lunch"
        })),
    )
    .await?;
    assert_eq!(r.status, 200);

    let r = send_json(addr, "GET", "/v1/contacts", Some(&token), None).await?;
    assert_eq!(r.status, 200);
    let contacts = r.json()?["contacts"]
        .as_array()
        .cloned()
        .ok_or("contacts array")?;
    let names: Vec<String> = contacts
        .iter()
        .map(|c| c["name"].as_str().unwrap_or_default().to_lowercase())
        .collect();
    let mut sorted = names.clone();
    sorted.sort();
    assert_eq!(names, sorted);
    let alpha_idx = contacts
        .iter()
        .position(|c| c["id"] == "c-alpha")
        .ok_or("alpha")?;
    let beta_idx = contacts
        .iter()
        .position(|c| c["id"] == "c-beta")
        .ok_or("beta")?;
    let zeta_idx = contacts
        .iter()
        .position(|c| c["id"] == "c-zeta")
        .ok_or("zeta")?;
    assert!(alpha_idx < beta_idx && beta_idx < zeta_idx);
    let debt = contacts
        .iter()
        .find(|c| c["id"] == "c-debt")
        .ok_or("debt contact")?;
    assert_eq!(debt["balanceSatang"], 12345);
    assert_eq!(debt["lastMetOn"], Value::Null);
    assert_eq!(debt["minutesTogether90d"], 0);

    // Non-zero balance blocks delete.
    let r = send_json(addr, "DELETE", "/v1/contacts/c-debt", Some(&token), None).await?;
    assert_eq!(r.status, 409);
    assert!(!response_error_text(&r).contains("Debtor"));

    let r = send_json(addr, "DELETE", "/v1/money/owes/owe-1", Some(&token), None).await?;
    assert_eq!(r.status, 204);
    let r = send_json(addr, "DELETE", "/v1/contacts/c-debt", Some(&token), None).await?;
    assert_eq!(r.status, 204);

    let r = send_json(addr, "GET", "/v1/contacts", Some(&token), None).await?;
    let contacts = r.json()?["contacts"]
        .as_array()
        .cloned()
        .ok_or("contacts array")?;
    assert!(contacts.iter().all(|c| c["id"] != "c-debt"));

    // Deleted and unknown contacts are 404 on delete.
    let r = send_json(addr, "DELETE", "/v1/contacts/c-debt", Some(&token), None).await?;
    assert_eq!(r.status, 404);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/never-existed",
        Some(&token),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    // Re-creating a soft-deleted contact revives it.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-debt",
        Some(&token),
        Some(json!({ "name": "Debtor" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let r = send_json(addr, "GET", "/v1/contacts", Some(&token), None).await?;
    let contacts = r.json()?["contacts"]
        .as_array()
        .cloned()
        .ok_or("contacts array")?;
    assert!(contacts.iter().any(|c| c["id"] == "c-debt"));
    Ok(())
}
