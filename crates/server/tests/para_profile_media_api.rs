//! Integration tests for PARA color/image and profile details/photo.

mod support;

use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::json;
use support::{TestResult, send, send_json, spawn};

const PNG_BYTES: &[u8] = &[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3];
const JPEG_BYTES: &[u8] = &[0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10];
const WEBP_BYTES: &[u8] = b"RIFF\x10\x00\x00\x00WEBPVP8 ";

struct Tokens {
    read_para: String,
    write_para: String,
    read_health: String,
    write_plan: String,
    admin: String,
}

async fn setup() -> TestResult<(std::net::SocketAddr, Tokens)> {
    let conn = db::open_in_memory()?;
    let (_, read_para) = issue_token(&conn, "rp", &parse_scopes_csv("read:para")?, None, None)?;
    let (_, write_para) = issue_token(&conn, "wp", &parse_scopes_csv("write:para")?, None, None)?;
    let (_, read_health) = issue_token(&conn, "rh", &parse_scopes_csv("read:health")?, None, None)?;
    let (_, write_plan) = issue_token(&conn, "wpl", &parse_scopes_csv("write:plan")?, None, None)?;
    let (_, admin) = issue_token(&conn, "adm", &parse_scopes_csv("admin")?, None, None)?;
    let addr = spawn(AppState::new(conn)).await?;
    Ok((
        addr,
        Tokens {
            read_para,
            write_para,
            read_health,
            write_plan,
            admin,
        },
    ))
}

#[tokio::test]
async fn para_color_tristate_and_image_routes() -> TestResult {
    let (addr, t) = setup().await?;

    // Create PARA item with lowercase hex color (normalized to uppercase).
    let created = send_json(
        addr,
        "POST",
        "/v1/para",
        Some(&t.write_para),
        Some(json!({
            "id": "p-art",
            "slug": "art-project",
            "title": "Sketchbook",
            "type": "project",
            "color": "#a1b2c3"
        })),
    )
    .await?;
    assert_eq!(created.status, 201);
    assert_eq!(created.json()?["item"]["color"], "#A1B2C3");
    assert_eq!(created.json()?["item"]["hasImage"], false);
    assert!(created.json()?["item"]["imageUpdatedAt"].is_null());

    // Absent color keeps stored color.
    let kept = send_json(
        addr,
        "POST",
        "/v1/para",
        Some(&t.write_para),
        Some(json!({
            "id": "p-art",
            "slug": "art-project",
            "title": "Sketchbook 2",
            "type": "project"
        })),
    )
    .await?;
    assert_eq!(kept.status, 200);
    assert_eq!(kept.json()?["item"]["color"], "#A1B2C3");

    // Reject invalid color.
    assert_eq!(
        send_json(
            addr,
            "POST",
            "/v1/para",
            Some(&t.write_para),
            Some(json!({
                "id": "p-art",
                "slug": "art-project",
                "title": "Sketchbook",
                "type": "project",
                "color": "blue"
            })),
        )
        .await?
        .status,
        400
    );

    // Clear color with empty string.
    let cleared = send_json(
        addr,
        "POST",
        "/v1/para",
        Some(&t.write_para),
        Some(json!({
            "id": "p-art",
            "slug": "art-project",
            "title": "Sketchbook",
            "type": "project",
            "color": ""
        })),
    )
    .await?;
    assert_eq!(cleared.status, 200);
    assert!(cleared.json()?["item"]["color"].is_null());

    // Image scopes.
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/para/p-art/image",
            Some(&t.read_para),
            PNG_BYTES,
            None
        )
        .await?
        .status,
        403
    );
    assert_eq!(
        send(
            addr,
            "GET",
            "/v1/para/p-art/image",
            Some(&t.write_para),
            &[],
            None
        )
        .await?
        .status,
        403
    );
    assert_eq!(
        send(
            addr,
            "DELETE",
            "/v1/para/p-art/image",
            Some(&t.read_para),
            &[],
            None
        )
        .await?
        .status,
        403
    );

    // Unknown item returns 404.
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/para/missing/image",
            Some(&t.write_para),
            PNG_BYTES,
            None
        )
        .await?
        .status,
        404
    );

    // Invalid magic bytes rejected; >1 MiB rejected.
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/para/p-art/image",
            Some(&t.write_para),
            b"not-an-image",
            None
        )
        .await?
        .status,
        400
    );
    let too_big = vec![0xFFu8; 1_048_577];
    let big_resp = send(
        addr,
        "PUT",
        "/v1/para/p-art/image",
        Some(&t.write_para),
        &too_big,
        None,
    )
    .await?;
    assert!(big_resp.status == 413 || big_resp.status == 400);

    // Upload PNG, verify GET headers & bytes, verify list/get metadata.
    let up = send(
        addr,
        "PUT",
        "/v1/para/p-art/image",
        Some(&t.write_para),
        PNG_BYTES,
        None,
    )
    .await?;
    assert_eq!(up.status, 200);
    assert_eq!(up.json()?["image"]["mime"], "image/png");

    let got = send(
        addr,
        "GET",
        "/v1/para/p-art/image",
        Some(&t.read_para),
        &[],
        None,
    )
    .await?;
    assert_eq!(got.status, 200);
    assert_eq!(got.header("content-type"), Some("image/png"));
    assert_eq!(got.header("cache-control"), Some("private, no-store"));
    assert_eq!(got.body, PNG_BYTES);

    let item = send_json(addr, "GET", "/v1/para/p-art", Some(&t.read_para), None).await?;
    assert_eq!(item.json()?["item"]["hasImage"], true);
    assert!(item.json()?["item"]["imageUpdatedAt"].is_string());

    // Replace with WebP, then DELETE idempotently.
    let up2 = send(
        addr,
        "PUT",
        "/v1/para/p-art/image",
        Some(&t.write_para),
        WEBP_BYTES,
        None,
    )
    .await?;
    assert_eq!(up2.status, 200);
    assert_eq!(up2.json()?["image"]["mime"], "image/webp");
    assert_eq!(
        send(
            addr,
            "DELETE",
            "/v1/para/p-art/image",
            Some(&t.write_para),
            &[],
            None
        )
        .await?
        .status,
        204
    );
    assert_eq!(
        send(
            addr,
            "DELETE",
            "/v1/para/p-art/image",
            Some(&t.write_para),
            &[],
            None
        )
        .await?
        .status,
        204
    );
    assert_eq!(
        send(
            addr,
            "GET",
            "/v1/para/p-art/image",
            Some(&t.read_para),
            &[],
            None
        )
        .await?
        .status,
        404
    );
    let list = send_json(addr, "GET", "/v1/para", Some(&t.read_para), None).await?;
    assert_eq!(list.json()?["items"][0]["hasImage"], false);
    assert!(list.json()?["items"][0]["imageUpdatedAt"].is_null());

    // MCP para_upsert does not expose color.
    let mcp = send_json(
        addr,
        "POST",
        "/mcp",
        Some(&t.admin),
        Some(json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;
    assert!(!mcp.text()?.contains("para_image"));
    Ok(())
}

#[tokio::test]
async fn profile_details_tristate_and_photo_routes() -> TestResult {
    let (addr, t) = setup().await?;

    // Set all profile fields.
    let put_all = send_json(
        addr,
        "PUT",
        "/v1/profile",
        Some(&t.write_plan),
        Some(json!({
            "birthDate": "1998-04-12",
            "name": "Jordan Example",
            "phone": "+66 80 000 0000",
            "email": "jordan@example.test",
            "location": "Sample Town"
        })),
    )
    .await?;
    assert_eq!(put_all.status, 200);
    let v = put_all.json()?;
    assert_eq!(v["birthDate"], "1998-04-12");
    assert_eq!(v["name"], "Jordan Example");
    assert_eq!(v["phone"], "+66 80 000 0000");
    assert_eq!(v["email"], "jordan@example.test");
    assert_eq!(v["location"], "Sample Town");
    assert_eq!(v["hasPhoto"], false);

    // Body with only birthDate keeps name/phone/email/location.
    let keep_rest = send_json(
        addr,
        "PUT",
        "/v1/profile",
        Some(&t.write_plan),
        Some(json!({ "birthDate": "1998-04-13" })),
    )
    .await?;
    assert_eq!(keep_rest.status, 200);
    let kr = keep_rest.json()?;
    assert_eq!(kr["birthDate"], "1998-04-13");
    assert_eq!(kr["name"], "Jordan Example");
    assert_eq!(kr["phone"], "+66 80 000 0000");
    assert_eq!(kr["email"], "jordan@example.test");
    assert_eq!(kr["location"], "Sample Town");

    // Empty string and null clear individual fields.
    let cleared = send_json(
        addr,
        "PUT",
        "/v1/profile",
        Some(&t.write_plan),
        Some(json!({ "phone": "", "location": null })),
    )
    .await?;
    assert_eq!(cleared.status, 200);
    assert!(cleared.json()?["phone"].is_null());
    assert!(cleared.json()?["location"].is_null());
    assert_eq!(cleared.json()?["name"], "Jordan Example");

    // Over-length fields rejected without echoing.
    for (field, len) in [
        ("name", 121),
        ("phone", 41),
        ("email", 201),
        ("location", 201),
    ] {
        let secret = "Z".repeat(len);
        let resp = send_json(
            addr,
            "PUT",
            "/v1/profile",
            Some(&t.write_plan),
            Some(json!({ field: secret })),
        )
        .await?;
        assert_eq!(resp.status, 400);
        assert!(!resp.text()?.contains("ZZZZZ"));
    }

    // Photo scopes & validation.
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/profile/photo",
            Some(&t.read_health),
            JPEG_BYTES,
            None
        )
        .await?
        .status,
        403
    );
    assert_eq!(
        send(
            addr,
            "GET",
            "/v1/profile/photo",
            Some(&t.write_plan),
            &[],
            None
        )
        .await?
        .status,
        403
    );
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/profile/photo",
            Some(&t.write_plan),
            b"bad",
            None
        )
        .await?
        .status,
        400
    );
    let too_big = vec![0xFFu8; 1_048_577];
    let big_resp = send(
        addr,
        "PUT",
        "/v1/profile/photo",
        Some(&t.write_plan),
        &too_big,
        None,
    )
    .await?;
    assert!(big_resp.status == 413 || big_resp.status == 400);

    // Upload JPEG, verify GET headers & profile metadata, then delete.
    let up = send(
        addr,
        "PUT",
        "/v1/profile/photo",
        Some(&t.write_plan),
        JPEG_BYTES,
        None,
    )
    .await?;
    assert_eq!(up.status, 200);
    assert_eq!(up.json()?["photo"]["mime"], "image/jpeg");

    let got = send(
        addr,
        "GET",
        "/v1/profile/photo",
        Some(&t.read_health),
        &[],
        None,
    )
    .await?;
    assert_eq!(got.status, 200);
    assert_eq!(got.header("content-type"), Some("image/jpeg"));
    assert_eq!(got.header("cache-control"), Some("private, no-store"));
    assert_eq!(got.body, JPEG_BYTES);

    let prof = send_json(addr, "GET", "/v1/profile", Some(&t.read_health), None).await?;
    assert_eq!(prof.json()?["hasPhoto"], true);
    assert!(prof.json()?["photoUpdatedAt"].is_string());

    assert_eq!(
        send(
            addr,
            "DELETE",
            "/v1/profile/photo",
            Some(&t.write_plan),
            &[],
            None
        )
        .await?
        .status,
        204
    );
    assert_eq!(
        send(
            addr,
            "GET",
            "/v1/profile/photo",
            Some(&t.read_health),
            &[],
            None
        )
        .await?
        .status,
        404
    );
    let prof_after = send_json(addr, "GET", "/v1/profile", Some(&t.read_health), None).await?;
    assert_eq!(prof_after.json()?["hasPhoto"], false);
    assert!(prof_after.json()?["photoUpdatedAt"].is_null());
    Ok(())
}
