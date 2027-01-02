//! Integration tests for contact time-together summaries and history.

mod support;

use chrono::NaiveDate;
use everything_server::db;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use std::net::SocketAddr;
use support::{TestResult, epoch_ms, iso_at, send_json, shift_day, spawn, today_bkk};

fn day(today: NaiveDate, offset: i64) -> TestResult<String> {
    Ok(shift_day(today, offset)?.format("%Y-%m-%d").to_string())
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

async fn create_block(addr: SocketAddr, token: &str, body: Value) -> TestResult {
    let r = send_json(addr, "POST", "/v1/blocks", Some(token), Some(body)).await?;
    assert_eq!(r.status, 201, "create block failed: {:?}", r.body);
    Ok(())
}

async fn link_event(
    addr: SocketAddr,
    token: &str,
    event_id: i64,
    start_iso: &str,
    contact_ids: &[&str],
) -> TestResult {
    let r = send_json(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(token),
        Some(json!({
            "calendarKey": "pixel:1",
            "eventId": event_id,
            "startIso": start_iso,
            "contactIds": contact_ids
        })),
    )
    .await?;
    assert_eq!(r.status, 200, "link event failed: {:?}", r.body);
    Ok(())
}

#[tokio::test]
async fn contact_history_and_time_together_timeline() -> TestResult {
    let state = AppState::new(db::open_in_memory()?);
    let all_scopes = "read:money,write:money,read:calendar,write:calendar,write:plan";
    let (_, full) = state
        .write(|c| issue_token(c, "full", &parse_scopes_csv(all_scopes)?, None, None))
        .await?;
    let (_, read_money) = state
        .write(|c| issue_token(c, "rm", &parse_scopes_csv("read:money")?, None, None))
        .await?;
    let (_, write_money) = state
        .write(|c| issue_token(c, "wm", &parse_scopes_csv("write:money")?, None, None))
        .await?;
    let (_, unrelated) = state
        .write(|c| issue_token(c, "other", &parse_scopes_csv("read:health")?, None, None))
        .await?;
    let addr = spawn(state.clone()).await?;

    let today = today_bkk()?;
    let d_m1 = day(today, -1)?;
    let d_m2 = day(today, -2)?;
    let d_m3 = day(today, -3)?;
    let d_m4 = day(today, -4)?;
    let d_m5 = day(today, -5)?;
    let d_m6 = day(today, -6)?;
    let d_m7 = day(today, -7)?;
    let d_m8 = day(today, -8)?;
    let d_m10 = day(today, -10)?;
    let d_m12 = day(today, -12)?;
    let d_m20 = day(today, -20)?;
    let d_m100 = day(today, -100)?;
    let d_from = day(today, -114)?;
    let d_to = day(today, 5)?;
    let today_str = today.format("%Y-%m-%d").to_string();

    for (id, name) in [
        ("c-alex", "Alex Rivera"),
        ("c-allday", "All Day Person"),
        ("c-log", "Log Person"),
        ("c-gone", "Gone Person"),
    ] {
        seed_contact(addr, &full, id, name).await?;
    }

    // Repeating block T-8..today at 09:00-09:30; skip T-4 and today, then remove.
    create_block(
        addr,
        &full,
        json!({
            "id": "r-daily",
            "title": "Morning standup",
            "startIso": iso_at(shift_day(today, -8)?, "09:00:00"),
            "endIso": iso_at(shift_day(today, -8)?, "09:30:00"),
            "repeat": "daily",
            "contactIds": ["c-alex"]
        }),
    )
    .await?;
    for skip in [d_m4.as_str(), today_str.as_str()] {
        let r = send_json(
            addr,
            "POST",
            "/v1/blocks/r-daily/skip",
            Some(&full),
            Some(json!({ "date": skip })),
        )
        .await?;
        assert_eq!(r.status, 200, "skip failed: {:?}", r.body);
    }
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks/r-daily/remove",
        Some(&full),
        Some(json!({})),
    )
    .await?;
    assert_eq!(r.status, 200, "remove failed: {:?}", r.body);

    // One-off block outside the 90-day minutes window but inside 365-day lookback.
    create_block(
        addr,
        &full,
        json!({
            "id": "blk-old",
            "title": "Deep work old",
            "startIso": iso_at(shift_day(today, -100)?, "10:00:00"),
            "endIso": iso_at(shift_day(today, -100)?, "11:00:00"),
            "contactIds": ["c-alex"]
        }),
    )
    .await?;

    // Removed one-off block must not count at all.
    create_block(
        addr,
        &full,
        json!({
            "id": "blk-removed",
            "title": "Removed one-off",
            "startIso": iso_at(shift_day(today, -3)?, "12:00:00"),
            "endIso": iso_at(shift_day(today, -3)?, "13:00:00"),
            "contactIds": ["c-alex"]
        }),
    )
    .await?;
    let r = send_json(
        addr,
        "POST",
        "/v1/blocks/blk-removed/remove",
        Some(&full),
        Some(json!({})),
    )
    .await?;
    assert_eq!(r.status, 200);

    // One-off block older than the 365-day lookback is omitted.
    create_block(
        addr,
        &full,
        json!({
            "id": "blk-ancient",
            "title": "Ancient meeting",
            "startIso": iso_at(shift_day(today, -400)?, "10:00:00"),
            "endIso": iso_at(shift_day(today, -400)?, "10:30:00"),
            "contactIds": ["c-alex"]
        }),
    )
    .await?;

    // Sync calendar events including timed, all-day, outside-90-day, and future ones.
    let ev20_start = epoch_ms(&iso_at(shift_day(today, -20)?, "10:00:00"))?;
    let ev20_end = epoch_ms(&iso_at(shift_day(today, -20)?, "11:15:00"))?;
    let ev21_start = epoch_ms(&iso_at(shift_day(today, -100)?, "09:00:00"))?;
    let ev21_end = epoch_ms(&iso_at(shift_day(today, -100)?, "10:00:00"))?;
    let allday_start = epoch_ms(&format!("{d_m12}T00:00:00Z"))?;
    let allday_end = epoch_ms(&format!("{}T00:00:00Z", day(today, -11)?))?;
    let future_start = epoch_ms(&iso_at(shift_day(today, 1)?, "10:00:00"))?;
    let future_end = epoch_ms(&iso_at(shift_day(today, 1)?, "11:00:00"))?;
    let sync_body = json!({
        "deviceId": "pixel",
        "from": d_from,
        "to": d_to,
        "calendars": [{
            "calendarId": 1,
            "name": "Work",
            "color": "#3B82E0",
            "accessLevel": 700,
            "ownerAccount": "owner@example.invalid",
            "accountType": "com.google",
            "isKey": true
        }],
        "events": [
            { "calendarId": 1, "eventId": 20, "begin": ev20_start, "end": ev20_end, "title": "Project sync", "allDay": false },
            { "calendarId": 1, "eventId": 21, "begin": ev21_start, "end": ev21_end, "title": "Old review", "allDay": false },
            { "calendarId": 1, "eventId": 30, "begin": allday_start, "end": allday_end, "title": "Offsite summit", "allDay": true },
            { "calendarId": 1, "eventId": 31, "begin": future_start, "end": future_end, "title": "Future planning", "allDay": false }
        ]
    });
    let r = send_json(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&full),
        Some(sync_body),
    )
    .await?;
    assert_eq!(r.status, 200, "device sync failed: {:?}", r.body);

    let r = send_json(
        addr,
        "GET",
        &format!("/v1/calendar/device-events?from={d_from}&to={d_to}"),
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    let events = r.json()?["events"]
        .as_array()
        .cloned()
        .ok_or("events array")?;
    let start_iso_for = |event_id: i64| -> TestResult<String> {
        let ev = events
            .iter()
            .find(|e| e["eventId"] == event_id)
            .ok_or("missing event")?;
        Ok(ev["startIso"].as_str().ok_or("startIso")?.to_string())
    };
    let iso20 = start_iso_for(20)?;
    let iso21 = start_iso_for(21)?;
    let iso30 = start_iso_for(30)?;
    let iso31 = start_iso_for(31)?;
    assert_eq!(iso20, iso_at(shift_day(today, -20)?, "10:00:00"));
    assert_eq!(iso30, format!("{d_m12}T00:00:00+07:00"));
    link_event(addr, &full, 20, &iso20, &["c-alex"]).await?;
    link_event(addr, &full, 21, &iso21, &["c-alex"]).await?;
    link_event(addr, &full, 30, &iso30, &["c-allday"]).await?;
    link_event(addr, &full, 31, &iso31, &["c-alex"]).await?;

    // Manual meeting logs: c-alex recent log, c-log empty-note log.
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-alex/meetings/m-alex",
        Some(&full),
        Some(json!({ "date": d_m10, "note": "Lunch walk" })),
    )
    .await?;
    assert_eq!(r.status, 200);
    let r = send_json(
        addr,
        "PUT",
        "/v1/contacts/c-log/meetings/m-log",
        Some(&full),
        Some(json!({ "date": d_m5 })),
    )
    .await?;
    assert_eq!(r.status, 200);

    // Scope checks on contact history.
    let r = send_json(addr, "GET", "/v1/contacts/c-alex/history", None, None).await?;
    assert_eq!(r.status, 401);
    for tok in [&write_money, &unrelated] {
        let r = send_json(addr, "GET", "/v1/contacts/c-alex/history", Some(tok), None).await?;
        assert_eq!(r.status, 403);
    }

    // Expected history for c-alex sorted newest first with exact JSON shape.
    let mut expected = Vec::new();
    for (date_str, offset) in [
        (&d_m1, -1),
        (&d_m2, -2),
        (&d_m3, -3),
        (&d_m5, -5),
        (&d_m6, -6),
        (&d_m7, -7),
        (&d_m8, -8),
    ] {
        expected.push(json!({
            "id": "r-daily",
            "date": date_str,
            "startIso": iso_at(shift_day(today, offset)?, "09:00:00"),
            "minutes": 30,
            "title": "Morning standup",
            "source": "block"
        }));
    }
    expected.push(json!({
        "id": "m-alex",
        "date": d_m10,
        "startIso": null,
        "minutes": null,
        "title": "Lunch walk",
        "source": "log"
    }));
    expected.push(json!({
        "id": "20",
        "date": d_m20,
        "startIso": iso_at(shift_day(today, -20)?, "10:00:00"),
        "minutes": 75,
        "title": "Project sync",
        "source": "event"
    }));
    expected.push(json!({
        "id": "blk-old",
        "date": d_m100,
        "startIso": iso_at(shift_day(today, -100)?, "10:00:00"),
        "minutes": 60,
        "title": "Deep work old",
        "source": "block"
    }));
    expected.push(json!({
        "id": "21",
        "date": d_m100,
        "startIso": iso_at(shift_day(today, -100)?, "09:00:00"),
        "minutes": 60,
        "title": "Old review",
        "source": "event"
    }));

    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-alex/history",
        Some(&read_money),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?, json!({ "entries": expected }));

    // Limit default is 50, 0 clamps to 1, 500 clamps to max 200.
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-alex/history?limit=3",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["entries"], json!(&expected[..3]));
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-alex/history?limit=0",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["entries"], json!(&expected[..1]));
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-alex/history?limit=500",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["entries"], json!(expected));

    // All-day and log-only contacts.
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-allday/history",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?,
        json!({
            "entries": [{
                "id": "30",
                "date": d_m12,
                "startIso": null,
                "minutes": 0,
                "title": "Offsite summit",
                "source": "event"
            }]
        })
    );
    let r = send_json(addr, "GET", "/v1/contacts/c-log/history", Some(&full), None).await?;
    assert_eq!(r.status, 200);
    assert_eq!(
        r.json()?,
        json!({
            "entries": [{
                "id": "m-log",
                "date": d_m5,
                "startIso": null,
                "minutes": null,
                "title": "",
                "source": "log"
            }]
        })
    );

    // Contact list carries lastMetOn and minutesTogether90d from all sources.
    let r = send_json(addr, "GET", "/v1/contacts", Some(&full), None).await?;
    assert_eq!(r.status, 200);
    let contacts = r.json()?["contacts"]
        .as_array()
        .cloned()
        .ok_or("contacts")?;
    let find = |id: &str| -> TestResult<Value> {
        contacts
            .iter()
            .find(|c| c["id"] == id)
            .cloned()
            .ok_or_else(|| "contact missing".into())
    };
    let alex = find("c-alex")?;
    assert_eq!(alex["lastMetOn"], json!(d_m1));
    assert_eq!(alex["minutesTogether90d"], 285);
    let allday = find("c-allday")?;
    assert_eq!(allday["lastMetOn"], json!(d_m12));
    assert_eq!(allday["minutesTogether90d"], 0);
    let log = find("c-log")?;
    assert_eq!(log["lastMetOn"], json!(d_m5));
    assert_eq!(log["minutesTogether90d"], 0);

    // Unknown and deleted contacts are 404.
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/no-such/history",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    let r = send_json(addr, "DELETE", "/v1/contacts/c-gone", Some(&full), None).await?;
    assert_eq!(r.status, 204);
    let r = send_json(
        addr,
        "GET",
        "/v1/contacts/c-gone/history",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 404);
    Ok(())
}
