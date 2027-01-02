//! Integration tests for `/v1/routines`, `/v1/places`, `repeatUntil`, and block `placeId`.

mod support;

use everything_server::db;
use everything_server::features::places::dto::PutPlaceBody;
use everything_server::features::routines::dto::PutRoutineBody;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::json;
use support::{TestResult, iso_at, seed_contact, send, send_json, shift_day, spawn, today_bkk};

struct Tokens {
    read_cal: String,
    write_plan: String,
    read_money: String,
    write_money: String,
    admin: String,
}

async fn setup() -> TestResult<(std::net::SocketAddr, Tokens)> {
    let conn = db::open_in_memory()?;
    let (_, read_cal) = issue_token(&conn, "rc", &parse_scopes_csv("read:calendar")?, None, None)?;
    let (_, write_plan) = issue_token(&conn, "wp", &parse_scopes_csv("write:plan")?, None, None)?;
    let (_, read_money) = issue_token(&conn, "rm", &parse_scopes_csv("read:money")?, None, None)?;
    let (_, write_money) = issue_token(&conn, "wm", &parse_scopes_csv("write:money")?, None, None)?;
    let (_, admin) = issue_token(&conn, "adm", &parse_scopes_csv("admin")?, None, None)?;
    let addr = spawn(AppState::new(conn)).await?;
    Ok((
        addr,
        Tokens {
            read_cal,
            write_plan,
            read_money,
            write_money,
            admin,
        },
    ))
}

#[tokio::test]
async fn routines_crud_validation_limit_and_scopes() -> TestResult {
    let (addr, t) = setup().await?;

    // Scopes: GET requires read:calendar, PUT/DELETE require write:plan before JSON parsing.
    assert_eq!(
        send_json(addr, "GET", "/v1/routines", Some(&t.write_plan), None)
            .await?
            .status,
        403
    );
    assert_eq!(
        send(
            addr,
            "PUT",
            "/v1/routines/r1",
            Some(&t.read_cal),
            b"{bad-secret-title",
            Some("application/json"),
        )
        .await?
        .status,
        403
    );
    assert_eq!(
        send_json(addr, "DELETE", "/v1/routines/r1", Some(&t.read_cal), None)
            .await?
            .status,
        403
    );

    // Valid routine (including 24:00 endTime, overnight endTime < startTime, overlaps, dedup/sort days).
    let r1 = send_json(
        addr,
        "PUT",
        "/v1/routines/r-morning",
        Some(&t.write_plan),
        Some(json!({
            "title": "Study Band",
            "color": "#1a2b3c",
            "days": [5, 1, 3, 1],
            "startTime": "09:00",
            "endTime": "24:00"
        })),
    )
    .await?;
    assert_eq!(r1.status, 200);
    assert_eq!(
        r1.json()?["routine"],
        json!({
            "id": "r-morning",
            "title": "Study Band",
            "color": "#1A2B3C",
            "days": [1, 3, 5],
            "startTime": "09:00",
            "endTime": "24:00"
        })
    );

    // Overnight overlapping routine is allowed.
    let r2 = send_json(
        addr,
        "PUT",
        "/v1/routines/r-night",
        Some(&t.write_plan),
        Some(json!({
            "title": "Rest",
            "color": "#AABBCC",
            "days": [1, 2, 3, 4, 5, 6, 7],
            "startTime": "22:30",
            "endTime": "06:30"
        })),
    )
    .await?;
    assert_eq!(r2.status, 200);

    // Validation rejections never echo title.
    let secret = "Secret-Routine-Title-99";
    for bad in [
        json!({ "title": "", "color": "#112233", "days": [1], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": "x".repeat(61), "color": "#112233", "days": [1], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "112233", "days": [1], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "#123", "days": [1], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "#112233", "days": [], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "#112233", "days": [0], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "#112233", "days": [8], "startTime": "09:00", "endTime": "10:00" }),
        json!({ "title": secret, "color": "#112233", "days": [1], "startTime": "24:00", "endTime": "23:00" }),
        json!({ "title": secret, "color": "#112233", "days": [1], "startTime": "09:00", "endTime": "09:00" }),
        json!({ "title": secret, "color": "#112233", "days": [1], "startTime": "09:00", "endTime": "25:00" }),
    ] {
        let resp = send_json(
            addr,
            "PUT",
            "/v1/routines/bad",
            Some(&t.write_plan),
            Some(bad),
        )
        .await?;
        assert_eq!(resp.status, 400);
        assert!(!resp.text()?.contains(secret));
    }

    // Debug redacts title.
    let dbg_body = format!(
        "{:?}",
        serde_json::from_value::<PutRoutineBody>(json!({
            "title": secret,
            "color": "#112233",
            "days": [1],
            "startTime": "09:00",
            "endTime": "10:00"
        }))?
    );
    assert!(!dbg_body.contains(secret));

    // Limit: 100 active routines max; updating an existing one at 100 succeeds, 101st fails.
    for i in 2..100 {
        let resp = send_json(
            addr,
            "PUT",
            &format!("/v1/routines/r-{i}"),
            Some(&t.write_plan),
            Some(json!({
                "title": "Band",
                "color": "#001122",
                "days": [2],
                "startTime": "10:00",
                "endTime": "11:00"
            })),
        )
        .await?;
        assert_eq!(resp.status, 200);
    }
    let update_existing = send_json(
        addr,
        "PUT",
        "/v1/routines/r-morning",
        Some(&t.write_plan),
        Some(json!({
            "title": "Study Updated",
            "color": "#112233",
            "days": [1],
            "startTime": "08:00",
            "endTime": "10:00"
        })),
    )
    .await?;
    assert_eq!(update_existing.status, 200);
    let over_limit = send_json(
        addr,
        "PUT",
        "/v1/routines/r-overflow",
        Some(&t.write_plan),
        Some(json!({
            "title": "Too Many",
            "color": "#112233",
            "days": [1],
            "startTime": "08:00",
            "endTime": "10:00"
        })),
    )
    .await?;
    assert_eq!(over_limit.status, 400);

    // DELETE soft-deletes idempotently and frees a slot.
    assert_eq!(
        send_json(
            addr,
            "DELETE",
            "/v1/routines/r-night",
            Some(&t.write_plan),
            None
        )
        .await?
        .status,
        204
    );
    assert_eq!(
        send_json(
            addr,
            "DELETE",
            "/v1/routines/r-night",
            Some(&t.write_plan),
            None
        )
        .await?
        .status,
        204
    );
    let list = send_json(addr, "GET", "/v1/routines", Some(&t.read_cal), None).await?;
    assert_eq!(list.status, 200);
    assert_eq!(list.json()?["routines"].as_array().map(Vec::len), Some(99));
    Ok(())
}

#[tokio::test]
async fn places_crud_tristate_validation_and_residents() -> TestResult {
    let (addr, t) = setup().await?;
    seed_contact(addr, &t.write_money, "c-alpha", "Alex Example").await?;
    seed_contact(addr, &t.write_money, "c-beta", "Blair Sample").await?;

    // Scopes.
    assert_eq!(
        send_json(addr, "GET", "/v1/places", Some(&t.write_plan), None)
            .await?
            .status,
        403
    );
    assert_eq!(
        send_json(
            addr,
            "PUT",
            "/v1/places/pl-1",
            Some(&t.read_cal),
            Some(json!({ "name": "Park" })),
        )
        .await?
        .status,
        403
    );

    // Create full place.
    let created = send_json(
        addr,
        "PUT",
        "/v1/places/pl-1",
        Some(&t.write_plan),
        Some(json!({
            "name": "Riverside Cafe",
            "mapsUrl": "https://maps.example.test/cafe",
            "lat": 10.25,
            "lng": 100.75,
            "note": "Second floor seats",
            "contactIds": ["c-beta", "c-alpha"]
        })),
    )
    .await?;
    assert_eq!(created.status, 200);
    assert_eq!(
        created.json()?["place"],
        json!({
            "id": "pl-1",
            "name": "Riverside Cafe",
            "mapsUrl": "https://maps.example.test/cafe",
            "lat": 10.25,
            "lng": 100.75,
            "note": "Second floor seats",
            "residents": [
                { "contactId": "c-alpha", "name": "Alex Example" },
                { "contactId": "c-beta", "name": "Blair Sample" }
            ]
        })
    );

    // Absent optional fields keep existing values.
    let kept = send_json(
        addr,
        "PUT",
        "/v1/places/pl-1",
        Some(&t.write_plan),
        Some(json!({ "name": "Riverside Cafe North" })),
    )
    .await?;
    assert_eq!(kept.status, 200);
    let kept_p = &kept.json()?["place"];
    assert_eq!(kept_p["name"], "Riverside Cafe North");
    assert_eq!(kept_p["mapsUrl"], "https://maps.example.test/cafe");
    assert_eq!(kept_p["lat"], 10.25);
    assert_eq!(kept_p["lng"], 100.75);
    assert_eq!(kept_p["note"], "Second floor seats");
    assert_eq!(kept_p["residents"].as_array().map(Vec::len), Some(2));

    // Reject clearing only one coord, out-of-range coords, bad URLs, unknown residents; never echo secrets.
    let secret = "SecretPlace123";
    let half_new = send_json(
        addr,
        "PUT",
        "/v1/places/pl-half",
        Some(&t.write_plan),
        Some(json!({ "name": secret, "lat": 10.0 })),
    )
    .await?;
    assert_eq!(half_new.status, 400);
    assert!(!half_new.text()?.contains(secret));
    for bad in [
        json!({ "name": secret, "lat": null }),
        json!({ "name": secret, "lng": null }),
        json!({ "name": secret, "lat": 91.0, "lng": 10.0 }),
        json!({ "name": secret, "lat": 10.0, "lng": -181.0 }),
        json!({ "name": secret, "mapsUrl": "ftp://maps.example.test/x" }),
        json!({ "name": secret, "mapsUrl": format!("https://maps.example.test/{}", "a".repeat(2000)) }),
        json!({ "name": secret, "contactIds": ["no-such-contact"] }),
    ] {
        let resp = send_json(
            addr,
            "PUT",
            "/v1/places/pl-1",
            Some(&t.write_plan),
            Some(bad),
        )
        .await?;
        assert_eq!(resp.status, 400);
        assert!(!resp.text()?.contains(secret));
    }

    // Debug redacts sensitive fields.
    let dbg = format!(
        "{:?}",
        serde_json::from_value::<PutPlaceBody>(json!({
            "name": "SecretName",
            "mapsUrl": "https://maps.example.test/secret",
            "lat": 12.34,
            "lng": 56.78,
            "note": "SecretNote"
        }))?
    );
    assert!(!dbg.contains("SecretName"));
    assert!(!dbg.contains("maps.example.test"));
    assert!(!dbg.contains("12.34"));
    assert!(!dbg.contains("56.78"));
    assert!(!dbg.contains("SecretNote"));

    // Clear with null / empty string.
    let cleared = send_json(
        addr,
        "PUT",
        "/v1/places/pl-1",
        Some(&t.write_plan),
        Some(json!({
            "name": "Riverside Cafe North",
            "mapsUrl": "",
            "lat": null,
            "lng": null,
            "note": "",
            "contactIds": null
        })),
    )
    .await?;
    assert_eq!(cleared.status, 200);
    let cp = &cleared.json()?["place"];
    assert!(cp["mapsUrl"].is_null());
    assert!(cp["lat"].is_null());
    assert!(cp["lng"].is_null());
    assert!(cp["note"].is_null());
    assert_eq!(cp["residents"], json!([]));

    // Delete idempotent.
    assert_eq!(
        send_json(addr, "DELETE", "/v1/places/pl-1", Some(&t.write_plan), None)
            .await?
            .status,
        204
    );
    assert_eq!(
        send_json(addr, "GET", "/v1/places", Some(&t.read_cal), None)
            .await?
            .json()?["places"],
        json!([])
    );
    Ok(())
}

#[tokio::test]
async fn blocks_repeat_until_and_place_everywhere() -> TestResult {
    let (addr, t) = setup().await?;
    seed_contact(addr, &t.write_money, "c-1", "Sam Sample").await?;
    let pl = send_json(
        addr,
        "PUT",
        "/v1/places/pl-gym",
        Some(&t.write_plan),
        Some(json!({
            "name": "West Studio",
            "mapsUrl": "https://maps.example.test/studio",
            "lat": 11.1,
            "lng": 101.2
        })),
    )
    .await?;
    assert_eq!(pl.status, 200);

    // Reject unknown placeId, repeatUntil on non-repeating block, repeatUntil before start.
    let today = today_bkk()?;
    let d_start = shift_day(today, -4)?;
    let d_until = shift_day(today, -2)?;
    let d_after = shift_day(today, -1)?;
    let d_before = shift_day(today, -5)?;

    for bad in [
        json!({
            "id": "b-bad1", "title": "Bad", "startIso": iso_at(d_start, "09:00:00"),
            "endIso": iso_at(d_start, "10:00:00"), "placeId": "missing"
        }),
        json!({
            "id": "b-bad2", "title": "Bad", "startIso": iso_at(d_start, "09:00:00"),
            "endIso": iso_at(d_start, "10:00:00"), "repeatUntil": d_until.to_string()
        }),
        json!({
            "id": "b-bad3", "title": "Bad", "startIso": iso_at(d_start, "09:00:00"),
            "endIso": iso_at(d_start, "10:00:00"), "repeat": "daily", "repeatUntil": d_before.to_string()
        }),
    ] {
        assert_eq!(
            send_json(addr, "POST", "/v1/blocks", Some(&t.write_plan), Some(bad))
                .await?
                .status,
            400
        );
    }

    // Create repeating block ending on d_until with place and contact.
    let created = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&t.write_plan),
        Some(json!({
            "id": "b-rep",
            "title": "Practice",
            "startIso": iso_at(d_start, "09:00:00"),
            "endIso": iso_at(d_start, "10:00:00"),
            "repeat": "daily",
            "repeatUntil": d_until.to_string(),
            "contactIds": ["c-1"],
            "placeId": "pl-gym"
        })),
    )
    .await?;
    assert_eq!(created.status, 201);
    let cb = &created.json()?["block"];
    assert_eq!(cb["repeatUntil"], d_until.to_string());
    assert_eq!(
        cb["place"],
        json!({
            "id": "pl-gym",
            "name": "West Studio",
            "mapsUrl": "https://maps.example.test/studio",
            "lat": 11.1,
            "lng": 101.2
        })
    );

    // Block list stops inclusively at d_until (3 occurrences: d-4, d-3, d-2; none on d-1 or today).
    let list = send_json(
        addr,
        "GET",
        &format!("/v1/blocks?from={d_start}&to={today}"),
        Some(&t.read_cal),
        None,
    )
    .await?;
    let arr = list.json()?["blocks"]
        .as_array()
        .cloned()
        .unwrap_or_default();
    assert_eq!(arr.len(), 3);
    assert_eq!(arr[2]["date"], d_until.to_string());
    assert_eq!(arr[2]["repeatUntil"], d_until.to_string());
    assert_eq!(arr[2]["place"]["id"], "pl-gym");

    // Contact time-together stops at d_until (3 * 60 = 180 min).
    let contacts = send_json(addr, "GET", "/v1/contacts", Some(&t.read_money), None).await?;
    assert_eq!(contacts.json()?["contacts"][0]["minutesTogether90d"], 180);

    // Timeline on d_after does not include the ended block.
    let tl = send_json(
        addr,
        "GET",
        &format!("/v1/activity/timeline?date={d_after}"),
        Some(&t.admin),
        None,
    )
    .await?;
    assert_eq!(tl.status, 200);
    assert!(!tl.text()?.contains("Practice"));

    // Soft-deleting the place yields place: null on GET /v1/blocks.
    assert_eq!(
        send_json(
            addr,
            "DELETE",
            "/v1/places/pl-gym",
            Some(&t.write_plan),
            None
        )
        .await?
        .status,
        204
    );
    let list_after_del = send_json(
        addr,
        "GET",
        &format!("/v1/blocks?from={d_start}&to={d_until}"),
        Some(&t.read_cal),
        None,
    )
    .await?;
    assert!(list_after_del.json()?["blocks"][0]["place"].is_null());

    // Patching title keeps repeatUntil and succeeds even when old place is deleted.
    let patched_title = send_json(
        addr,
        "PATCH",
        "/v1/blocks/b-rep",
        Some(&t.write_plan),
        Some(json!({ "title": "Practice Updated" })),
    )
    .await?;
    assert_eq!(patched_title.status, 200);
    assert_eq!(
        patched_title.json()?["block"]["repeatUntil"],
        d_until.to_string()
    );
    assert!(patched_title.json()?["block"]["place"].is_null());

    // Clearing repeat clears repeatUntil.
    let cleared_rep = send_json(
        addr,
        "PATCH",
        "/v1/blocks/b-rep",
        Some(&t.write_plan),
        Some(json!({ "repeat": null })),
    )
    .await?;
    assert_eq!(cleared_rep.status, 200);
    assert!(cleared_rep.json()?["block"]["repeat"].is_null());
    assert!(cleared_rep.json()?["block"]["repeatUntil"].is_null());

    // None of the new routes are exposed in MCP tools/list.
    let mcp = send_json(
        addr,
        "POST",
        "/mcp",
        Some(&t.admin),
        Some(json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;
    let tool_names: Vec<String> = mcp.json()?["result"]["tools"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|tool| tool["name"].as_str().map(|s| s.to_lowercase()))
        .collect();
    for name in &tool_names {
        assert!(!name.contains("routine"), "unexpected MCP tool: {name}");
        assert!(!name.contains("place"), "unexpected MCP tool: {name}");
        assert!(!name.contains("profile"), "unexpected MCP tool: {name}");
        assert!(!name.contains("image"), "unexpected MCP tool: {name}");
    }
    Ok(())
}
