//! Integration tests for contact photos and manual meeting logs.

mod support;

use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use support::{TestResult, send, send_json, shift_day, spawn, today_bkk};

async fn setup() -> TestResult<(AppState, SocketAddr, String, String, String)> {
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
    let addr = spawn(state.clone()).await?;
    Ok((state, addr, full, read_only, write_only))
}

async fn seed_contact(addr: SocketAddr, token: &str, id: &str, name: &str) -> TestResult {
    let r = send_json(
        addr,
        "PUT",
        &format!("/v1/contacts/{id}"),
        Some(token),
        Some(json!({ "name": name })),
    )
    .await?;
    assert_eq!(r.status, 200, "seed contact failed: {:?}", r.body);
    Ok(())
}

fn contact_flags(list: &Value, id: &str) -> TestResult<Value> {
    let contacts = list["contacts"].as_array().ok_or("contacts array")?;
    let contact = contacts
        .iter()
        .find(|c| c["id"] == id)
        .ok_or("contact missing")?;
    Ok(json!({
        "hasPhoto": contact["hasPhoto"],
        "photoUpdatedAt": contact["photoUpdatedAt"]
    }))
}

#[tokio::test]
async fn contact_photos_types_limits_delete_and_scopes() -> TestResult {
    let (_state, addr, full, read_only, write_only) = setup().await?;
    seed_contact(addr, &full, "c-photo", "Photo Person").await?;
    seed_contact(addr, &full, "c-no-photo", "No Photo").await?;
    seed_contact(addr, &full, "c-gone", "Gone Person").await?;

    // Scope checks.
    let jpeg = vec![0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46];
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&read_only),
        &jpeg,
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&write_only),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send(addr, "GET", "/v1/contacts/c-photo/photo", None, &[], None).await?;
    assert_eq!(r.status, 401);
    let r = send(
        addr,
        "DELETE",
        "/v1/contacts/c-photo/photo",
        Some(&read_only),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 403);

    // Missing photo on an existing contact is 404; unknown contact is 404.
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-no-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send(
        addr,
        "GET",
        "/v1/contacts/no-such/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    // JPEG magic wins even when Content-Type is wrong.
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &jpeg,
        Some("image/png"),
    )
    .await?;
    assert_eq!(r.status, 200);
    let put_body: Value = r.json()?;
    assert_eq!(put_body["photo"]["mime"], "image/jpeg");
    let updated_at = put_body["photo"]["updatedAt"]
        .as_str()
        .ok_or("updatedAt")?
        .to_string();
    assert!(!updated_at.is_empty());

    let list = send_json(addr, "GET", "/v1/contacts", Some(&full), None)
        .await?
        .json()?;
    assert_eq!(
        contact_flags(&list, "c-photo")?,
        json!({ "hasPhoto": true, "photoUpdatedAt": updated_at })
    );

    // Raw bytes and headers returned with the stored media type.
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&read_only),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.body, jpeg);
    assert_eq!(r.header("content-type"), Some("image/jpeg"));
    assert_eq!(r.header("cache-control"), Some("private, no-store"));

    // PNG magic with unrelated content type.
    let png = vec![
        0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D,
    ];
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&write_only),
        &png,
        Some("application/octet-stream"),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["photo"]["mime"], "image/png");
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.body, png);
    assert_eq!(r.header("content-type"), Some("image/png"));
    assert_eq!(r.header("cache-control"), Some("private, no-store"));

    // WEBP magic.
    let mut webp = b"RIFF\x10\x00\x00\x00WEBPVP8 ".to_vec();
    webp.extend_from_slice(&[1, 2, 3, 4]);
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &webp,
        Some("text/plain"),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["photo"]["mime"], "image/webp");
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.body, webp);
    assert_eq!(r.header("content-type"), Some("image/webp"));

    // Invalid magic rejected and does not overwrite the stored photo.
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        b"SECRET_NOT_AN_IMAGE",
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 400);
    assert!(!r.text()?.contains("SECRET"));
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.body, webp);

    // Over 1 MiB rejected with 413.
    let mut huge = vec![0u8; 1_048_577];
    huge[0] = 0xFF;
    huge[1] = 0xD8;
    huge[2] = 0xFF;
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &huge,
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 413);

    // Unknown and deleted contacts are 404 on PUT, GET, DELETE (valid magic first).
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/no-such/photo",
        Some(&full),
        &jpeg,
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send(
        addr,
        "DELETE",
        "/v1/contacts/no-such/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    let r = send_json(addr, "DELETE", "/v1/contacts/c-gone", Some(&full), None).await?;
    assert_eq!(r.status, 204);
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-gone/photo",
        Some(&full),
        &jpeg,
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-gone/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send(
        addr,
        "DELETE",
        "/v1/contacts/c-gone/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    // Delete soft-deletes idempotently and updates contact flags; re-upload revives.
    let r = send(
        addr,
        "DELETE",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 204);
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    let list = send_json(addr, "GET", "/v1/contacts", Some(&full), None)
        .await?
        .json()?;
    assert_eq!(
        contact_flags(&list, "c-photo")?,
        json!({ "hasPhoto": false, "photoUpdatedAt": null })
    );
    let r = send(
        addr,
        "DELETE",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 204);

    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &jpeg,
        Some("image/jpeg"),
    )
    .await?;
    assert_eq!(r.status, 200);
    let r = send(
        addr,
        "GET",
        "/v1/contacts/c-photo/photo",
        Some(&full),
        &[],
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.body, jpeg);
    Ok(())
}

#[tokio::test]
async fn contact_meetings_crud_scopes_conflicts_and_revive() -> TestResult {
    let (_state, addr, full, read_only, write_only) = setup().await?;
    seed_contact(addr, &full, "c-one", "One Person").await?;
    seed_contact(addr, &full, "c-two", "Two Person").await?;
    seed_contact(addr, &full, "c-gone", "Gone Person").await?;
    let today = today_bkk()?;
    let day_m5 = shift_day(today, -5)?.format("%Y-%m-%d").to_string();
    let day_m3 = shift_day(today, -3)?.format("%Y-%m-%d").to_string();
    let tomorrow = shift_day(today, 1)?.format("%Y-%m-%d").to_string();

    // Scopes: writes require write:money before body parsing.
    let r = send(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m-scope",
        Some(&read_only),
        b"{\"date\":\"SECRET_DATE\"",
        Some("application/json"),
    )
    .await?;
    assert_eq!(r.status, 403);
    assert!(!r.text()?.contains("SECRET"));
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-one/meetings/m-scope",
        Some(&read_only),
        None,
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-one/history",
        Some(&write_only),
        None,
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-one/history",
        Some(&read_only),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["entries"], json!([]));

    // Create meeting; exact response shape.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&write_only),
        Some(json!({ "date": day_m5, "note": "Coffee walk" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?["meeting"],
        json!({ "id": "m1", "contactId": "c-one", "date": day_m5, "note": "Coffee walk" })
    );

    // Idempotent replay with omitted note keeps the existing note; date updates.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3 })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?["meeting"],
        json!({ "id": "m1", "contactId": "c-one", "date": day_m3, "note": "Coffee walk" })
    );

    // Set note, clear with null, set again, clear with "".
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3, "note": "Updated note" })),
    )
    .await?;
    assert_eq!(r.json()?["meeting"]["note"], "Updated note");
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3, "note": null })),
    )
    .await?;
    assert_eq!(r.json()?["meeting"]["note"], Value::Null);
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3, "note": "Line one\nLine two" })),
    )
    .await?;
    assert_eq!(r.json()?["meeting"]["note"], "Line one\nLine two");
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3, "note": "" })),
    )
    .await?;
    assert_eq!(r.json()?["meeting"]["note"], Value::Null);

    // Validation and privacy-safe errors.
    let secret_note = format!("SECRET_MEETING_{}", "M".repeat(4001));
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/bad-note",
        Some(&full),
        Some(json!({ "date": day_m3, "note": secret_note })),
    )
    .await?;
    assert_eq!(r.status, 400);
    assert!(!r.text()?.contains("SECRET"));

    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/future",
        Some(&full),
        Some(json!({ "date": tomorrow })),
    )
    .await?;
    assert_eq!(r.status, 400);
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/bad-date",
        Some(&full),
        Some(json!({ "date": "2026-02-30" })),
    )
    .await?;
    assert_eq!(r.status, 400);

    // Today is allowed and empty note returns null.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m-today",
        Some(&full),
        Some(json!({ "date": today.format("%Y-%m-%d").to_string(), "note": "" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["meeting"]["note"], Value::Null);

    // Unknown and deleted contacts are 404.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/no-such/meetings/m-x",
        Some(&full),
        Some(json!({ "date": day_m3 })),
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send_json(addr, "DELETE", "/v1/contacts/c-gone", Some(&full), None).await?;
    assert_eq!(r.status, 204);
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-gone/meetings/m-x",
        Some(&full),
        Some(json!({ "date": day_m3 })),
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-gone/meetings/m-x",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    // Meeting ID owned by another contact is 409, even after soft-delete.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-two/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3 })),
    )
    .await?;
    assert_eq!(r.status, 409);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 204);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 204);
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-two/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3 })),
    )
    .await?;
    assert_eq!(r.status, 409);

    // Other-contact and missing deletes are 404.
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-two/meetings/m-today",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send_json(
        addr,
        "DELETE",
        "/v1/contacts/c-one/meetings/no-such",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);

    // Deleted meeting disappears from history and is revived by PUT with same id.
    let r = send_json(addr, "GET", "/v1/contacts/c-one/history", Some(&full), None).await?;
    let entries = r.json()?["entries"].as_array().cloned().ok_or("entries")?;
    assert!(entries.iter().all(|e| e["id"] != "m1"));
    assert!(entries.iter().any(|e| e["id"] == "m-today"));

    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-one/meetings/m1",
        Some(&full),
        Some(json!({ "date": day_m3, "note": "Revived" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let r = send_json(addr, "GET", "/v1/contacts/c-one/history", Some(&full), None).await?;
    let entries = r.json()?["entries"].as_array().cloned().ok_or("entries")?;
    assert!(
        entries
            .iter()
            .any(|e| e["id"] == "m1" && e["title"] == "Revived")
    );
    Ok(())
}
