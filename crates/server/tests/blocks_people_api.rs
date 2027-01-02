//! Integration tests for people on time blocks.

mod support;

use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use support::{TestResult, iso_at, send_json, spawn, today_bkk};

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

async fn list_blocks(addr: SocketAddr, token: &str, date: &str) -> TestResult<Vec<Value>> {
    let r = send_json(
        addr,
        "GET",
        &format!("/v1/blocks?from={date}&to={date}"),
        Some(token),
        None,
    )
    .await?;
    assert_eq!(r.status, 200, "list blocks failed: {:?}", r.body);
    Ok(r.json()?["blocks"]
        .as_array()
        .cloned()
        .ok_or("blocks array")?)
}

fn occurrence<'a>(blocks: &'a [Value], id: &str) -> TestResult<&'a Value> {
    blocks
        .iter()
        .find(|b| b["id"] == id)
        .ok_or_else(|| "block missing".into())
}

#[tokio::test]
async fn block_people_create_replay_patch_validation_and_scopes() -> TestResult {
    let state = AppState::new(db::open_in_memory()?);
    let (_, full) = state
        .write(|c| {
            issue_token(
                c,
                "full",
                &parse_scopes_csv(
                    "read:money,write:money,read:calendar,write:calendar,write:plan",
                )?,
                None,
                None,
            )
        })
        .await?;
    let (_, read_cal) = state
        .write(|c| issue_token(c, "rc", &parse_scopes_csv("read:calendar")?, None, None))
        .await?;
    let (_, write_plan) = state
        .write(|c| issue_token(c, "wp", &parse_scopes_csv("write:plan")?, None, None))
        .await?;
    let addr = spawn(state.clone()).await?;

    let today = today_bkk()?;
    let date = today.format("%Y-%m-%d").to_string();
    let start = iso_at(today, "10:00:00");
    let end = iso_at(today, "11:00:00");

    for (id, name) in [
        ("c-bob", "Bob Stone"),
        ("c-alice", "Alice Kim"),
        ("c-zoe", "Zoe Lane"),
        ("c-del", "Yuki Tan"),
    ] {
        seed_contact(addr, &full, id, name).await?;
    }

    // Auth/scopes.
    let r = send_json(
        addr,
        "GET",
        &format!("/v1/blocks?from={date}&to={date}"),
        None,
        None,
    )
    .await?;
    assert_eq!(r.status, 401);
    let r = send_json(
        addr,
        "GET",
        &format!("/v1/blocks?from={date}&to={date}"),
        Some(&write_plan),
        None,
    )
    .await?;
    assert_eq!(r.status, 403);
    let create_body = json!({
        "id": "blk-people",
        "title": "Coffee",
        "startIso": start,
        "endIso": end,
        "contactIds": ["c-bob", "c-alice", "c-bob"]
    });
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&read_cal),
        Some(create_body.clone()),
    )
    .await?;
    assert_eq!(r.status, 403);
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&read_cal),
        Some(json!({ "title": "Nope" })),
    )
    .await?;
    assert_eq!(r.status, 403);

    // Create dedupes and sorts people by lowercase name.
    let r = send_json(addr, "POST", "/v1/blocks", Some(&full), Some(create_body)).await?;
    assert_eq!(r.status, 201, "create failed: {:?}", r.body);
    let created = r.json()?["block"].clone();
    assert_eq!(created["id"], "blk-people");
    assert_eq!(created["title"], "Coffee");
    assert_eq!(created["rev"], 0);
    assert_eq!(
        created["people"],
        json!([
            { "contactId": "c-alice", "name": "Alice Kim" },
            { "contactId": "c-bob", "name": "Bob Stone" }
        ])
    );

    // Replaying create with same id returns existing block without applying new fields or people.
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-people",
            "title": "Should Not Apply",
            "startIso": start,
            "endIso": end,
            "contactIds": ["c-zoe"]
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let replay = r.json()?["block"].clone();
    assert_eq!(replay["title"], "Coffee");
    assert_eq!(replay["rev"], 0);
    assert_eq!(replay["people"], created["people"]);

    // List occurrences include people on every block object.
    let blocks = list_blocks(addr, &read_cal, &date).await?;
    assert!(blocks.iter().all(|b| b["people"].is_array()));
    let occ = occurrence(&blocks, "blk-people")?;
    assert_eq!(occ["people"], created["people"]);

    // Omitted contactIds keeps people; title change bumps rev.
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "title": "Coffee Two" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let patched = r.json()?["block"].clone();
    assert_eq!(patched["title"], "Coffee Two");
    assert_eq!(patched["rev"], 1);
    assert_eq!(patched["people"], created["people"]);
    let updated_after_title = patched["updatedAt"]
        .as_str()
        .ok_or("updatedAt")?
        .to_string();

    // No-op patch leaves rev and updatedAt unchanged (same set in different order).
    tokio::time::sleep(std::time::Duration::from_millis(5)).await;
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({
            "title": "Coffee Two",
            "contactIds": ["c-bob", "c-alice", "c-bob"]
        })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let noop = r.json()?["block"].clone();
    assert_eq!(noop["rev"], 1);
    assert_eq!(noop["updatedAt"], updated_after_title);
    assert_eq!(noop["people"], created["people"]);

    // Set people replaces the set and bumps rev.
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": ["c-zoe", "c-alice"] })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let patched = r.json()?["block"].clone();
    assert_eq!(patched["rev"], 2);
    assert_eq!(
        patched["people"],
        json!([
            { "contactId": "c-alice", "name": "Alice Kim" },
            { "contactId": "c-zoe", "name": "Zoe Lane" }
        ])
    );

    // Explicit null clears people and bumps rev; explicit [] also clears.
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": null })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let patched = r.json()?["block"].clone();
    assert_eq!(patched["rev"], 3);
    assert_eq!(patched["people"], json!([]));

    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": ["c-zoe"] })),
    )
    .await?;
    assert_eq!(r.json()?["block"]["rev"], 4);
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": [] })),
    )
    .await?;
    assert_eq!(r.json()?["block"]["rev"], 5);
    assert_eq!(r.json()?["block"]["people"], json!([]));

    // >20 raw entries rejected; exactly 20 raw entries with duplicates accepted and deduped.
    let too_many = vec!["c-bob"; 21];
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": too_many })),
    )
    .await?;
    assert_eq!(r.status, 400);
    let blocks = list_blocks(addr, &full, &date).await?;
    let occ = occurrence(&blocks, "blk-people")?;
    assert_eq!(occ["rev"], 5);
    assert_eq!(occ["people"], json!([]));

    let max_ok = vec!["c-bob"; 20];
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-people",
        Some(&full),
        Some(json!({ "contactIds": max_ok })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?["block"]["people"],
        json!([{ "contactId": "c-bob", "name": "Bob Stone" }])
    );

    // Optional contactIds on create yields an empty people array.
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-empty",
            "title": "Focus",
            "startIso": start,
            "endIso": end
        })),
    )
    .await?;
    assert_eq!(r.status, 201);
    assert_eq!(r.json()?["block"]["people"], json!([]));

    // Unknown contact rejects create with no block inserted.
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-bad-create",
            "title": "Bad",
            "startIso": start,
            "endIso": end,
            "contactIds": ["c-unknown"]
        })),
    )
    .await?;
    assert_eq!(r.status, 400);
    let blocks = list_blocks(addr, &full, &date).await?;
    assert!(blocks.iter().all(|b| b["id"] != "blk-bad-create"));

    // Patch with an unknown contact rolls back all fields (transaction atomicity).
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-rollback",
            "title": "Stable",
            "startIso": start,
            "endIso": end,
            "contactIds": ["c-bob"]
        })),
    )
    .await?;
    assert_eq!(r.status, 201);
    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-rollback",
        Some(&full),
        Some(json!({ "title": "Should Not Apply", "contactIds": ["c-unknown"] })),
    )
    .await?;
    assert_eq!(r.status, 400);
    let blocks = list_blocks(addr, &full, &date).await?;
    let occ = occurrence(&blocks, "blk-rollback")?;
    assert_eq!(occ["title"], "Stable");
    assert_eq!(occ["rev"], 0);
    assert_eq!(
        occ["people"],
        json!([{ "contactId": "c-bob", "name": "Bob Stone" }])
    );

    // Deleted contact is omitted from existing block people and rejected on new writes.
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-omit",
            "title": "Pair",
            "startIso": start,
            "endIso": end,
            "contactIds": ["c-del", "c-bob"]
        })),
    )
    .await?;
    assert_eq!(r.status, 201);
    assert_eq!(
        r.json()?["block"]["people"],
        json!([
            { "contactId": "c-bob", "name": "Bob Stone" },
            { "contactId": "c-del", "name": "Yuki Tan" }
        ])
    );
    let r = send_json(addr, "DELETE", "/v1/contacts/c-del", Some(&full), None).await?;
    assert_eq!(r.status, 204);
    let blocks = list_blocks(addr, &full, &date).await?;
    let occ = occurrence(&blocks, "blk-omit")?;
    assert_eq!(
        occ["people"],
        json!([{ "contactId": "c-bob", "name": "Bob Stone" }])
    );

    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-omit",
        Some(&full),
        Some(json!({ "title": "Pair Updated" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?["block"]["people"],
        json!([{ "contactId": "c-bob", "name": "Bob Stone" }])
    );

    let r = send_json(
        addr,
        "POST",
        "/v1/blocks",
        Some(&full),
        Some(json!({
            "id": "blk-bad-del",
            "title": "Bad",
            "startIso": start,
            "endIso": end,
            "contactIds": ["c-del"]
        })),
    )
    .await?;
    assert_eq!(r.status, 400);

    let r = send_json(
        addr,
        "PATCH",
        "/v1/blocks/blk-rollback",
        Some(&full),
        Some(json!({ "title": "Changed", "contactIds": ["c-del"] })),
    )
    .await?;
    assert_eq!(r.status, 400);
    let blocks = list_blocks(addr, &full, &date).await?;
    let occ = occurrence(&blocks, "blk-rollback")?;
    assert_eq!(occ["title"], "Stable");
    assert_eq!(occ["rev"], 0);
    assert_eq!(
        occ["people"],
        json!([{ "contactId": "c-bob", "name": "Bob Stone" }])
    );
    Ok(())
}
