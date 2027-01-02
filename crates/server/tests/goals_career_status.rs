//! Integration tests for derived goal status across every measure kind.

mod support;

use chrono::{Datelike, NaiveDate};
use everything_server::db;
use everything_server::error::AppError;
use everything_server::middleware::auth::{issue_token, parse_scopes_csv};
use everything_server::state::AppState;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::net::SocketAddr;
use support::{TestResult, send_json, shift_day, spawn, today_bkk};

const ALL_SCOPES: &str = "read:health,write:health,read:money,write:money,write:plan,read:activity,write:activity,read:calendar,write:calendar";

async fn setup() -> TestResult<(AppState, SocketAddr, String)> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, full) = state
        .write(|c| issue_token(c, "full", &parse_scopes_csv(ALL_SCOPES)?, None, None))
        .await?;
    let addr = spawn(state.clone()).await?;
    Ok((state, addr, full))
}

fn day(date: NaiveDate) -> String {
    date.format("%Y-%m-%d").to_string()
}

async fn stored_goal(state: &AppState, id: &str) -> TestResult<(String, String)> {
    let id = id.to_string();
    let row = state
        .read(move |conn| {
            conn.query_row(
                "SELECT status, updated_at FROM goals WHERE id = ?1",
                rusqlite::params![id],
                |r| Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?)),
            )
            .map_err(|err| AppError::Internal(err.to_string()))
        })
        .await?;
    Ok(row)
}

async fn set_stored_status(state: &AppState, id: &str, status: &str) -> TestResult {
    let id = id.to_string();
    let status = status.to_string();
    state
        .write(move |conn| {
            conn.execute(
                "UPDATE goals SET status = ?1 WHERE id = ?2 AND deleted_at IS NULL",
                rusqlite::params![status, id],
            )
            .map_err(|err| AppError::Internal(err.to_string()))?;
            Ok(())
        })
        .await?;
    Ok(())
}

async fn put_goal(
    addr: SocketAddr,
    token: &str,
    id: &str,
    body: Value,
) -> TestResult<(u16, Value)> {
    let r = send_json(
        addr,
        "PUT",
        &format!("/v1/goals/{id}"),
        Some(token),
        Some(body),
    )
    .await?;
    let status = r.status;
    let json = if r.body.is_empty() {
        Value::Null
    } else {
        r.json()?
    };
    Ok((status, json))
}

async fn list_goals(addr: SocketAddr, token: &str) -> TestResult<Vec<Value>> {
    let r = send_json(addr, "GET", "/v1/goals", Some(token), None).await?;
    assert_eq!(r.status, 200, "list goals failed: {:?}", r.body);
    r.json()?["goals"]
        .as_array()
        .cloned()
        .ok_or_else(|| "goals array".into())
}

fn find_goal<'a>(goals: &'a [Value], id: &str) -> TestResult<&'a Value> {
    goals
        .iter()
        .find(|g| g["id"] == id)
        .ok_or_else(|| "goal missing".into())
}

async fn put_role(
    addr: SocketAddr,
    token: &str,
    id: &str,
    start: &str,
    end: Option<&str>,
) -> TestResult<u16> {
    let r = send_json(
        addr,
        "PUT",
        &format!("/v1/career/roles/{id}"),
        Some(token),
        Some(json!({
            "company": "Example Works",
            "title": "Engineer",
            "startDate": start,
            "endDate": end
        })),
    )
    .await?;
    Ok(r.status)
}

#[tokio::test]
async fn career_goal_derived_status_roles_override_order_and_complete_removed() -> TestResult {
    let (state, addr, full) = setup().await?;
    let today = today_bkk()?;
    let start = day(shift_day(today, -10)?);
    let target_past = day(shift_day(today, -3)?);
    let target_future = day(shift_day(today, 5)?);
    let role_start = day(shift_day(today, -100)?);
    let end_before_start = day(shift_day(today, -20)?);
    let end_in_window = day(shift_day(today, -5)?);
    let end_today = day(today);
    let end_future = day(shift_day(today, 1)?);

    // Career goals start active before any role ends in the window.
    let (status, created) = put_goal(
        addr,
        &full,
        "g-any",
        json!({
            "title": "Career milestone",
            "startDate": start,
            "measure": { "kind": "career" },
            "steps": [{ "id": "s1", "title": "Plan next move", "done": false }]
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    assert_eq!(created["goal"]["progress"]["percent"], Value::Null);
    assert_eq!(created["goal"]["progress"]["current"], Value::Null);
    assert_eq!(created["goal"]["progress"]["target"], Value::Null);
    assert_eq!(created["goal"]["progress"]["start"], Value::Null);
    assert_eq!(created["goal"]["progress"]["pace"], "no_data");
    let stored_any = stored_goal(&state, "g-any").await?;
    assert_eq!(stored_any.0, "active");

    let (status, created) = put_goal(
        addr,
        &full,
        "g-behind",
        json!({
            "title": "Career by deadline",
            "startDate": start,
            "targetDate": target_past,
            "measure": { "kind": "career" },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    assert_eq!(created["goal"]["progress"]["pace"], "behind");

    let (status, created) = put_goal(
        addr,
        &full,
        "g-future",
        json!({
            "title": "Career future",
            "startDate": start,
            "targetDate": target_future,
            "measure": { "kind": "career" },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    assert_eq!(created["goal"]["progress"]["pace"], "no_data");

    let (status, created) = put_goal(
        addr,
        &full,
        "g-specific",
        json!({
            "title": "Leave role one",
            "startDate": start,
            "measure": { "kind": "career", "roleId": "r-one" },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(
        created["goal"]["measure"],
        json!({ "kind": "career", "roleId": "r-one" })
    );
    assert_eq!(created["goal"]["status"], "active");
    let stored_specific = stored_goal(&state, "g-specific").await?;
    assert_eq!(stored_specific.0, "active");

    let (status, created) = put_goal(
        addr,
        &full,
        "g-missing",
        json!({
            "title": "Leave missing role",
            "startDate": start,
            "measure": { "kind": "career", "roleId": "r-missing" },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");

    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-any")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-behind")?["progress"]["pace"], "behind");
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "active");
    assert_eq!(stored_goal(&state, "g-any").await?, stored_any);
    assert_eq!(stored_goal(&state, "g-specific").await?, stored_specific);

    // Future end date is outside [startDate, today].
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_future)).await?,
        201
    );
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-any")?["status"], "active");

    // End date inside the window derives done without writing to storage.
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_in_window)).await?,
        200
    );
    let goals = list_goals(addr, &full).await?;
    let any = find_goal(&goals, "g-any")?;
    assert_eq!(any["status"], "done");
    let specific = find_goal(&goals, "g-specific")?;
    assert_eq!(specific["status"], "done");
    assert_eq!(specific["progress"]["percent"], Value::Null);
    assert_eq!(specific["progress"]["current"], Value::Null);
    assert_eq!(specific["progress"]["target"], Value::Null);
    assert_eq!(specific["progress"]["start"], Value::Null);
    assert_eq!(specific["progress"]["pace"], "no_data");
    let behind = find_goal(&goals, "g-behind")?;
    assert_eq!(behind["status"], "done");
    assert_eq!(behind["progress"]["pace"], "no_data");
    assert_eq!(find_goal(&goals, "g-future")?["status"], "done");
    assert_eq!(find_goal(&goals, "g-missing")?["status"], "active");
    assert_eq!(stored_goal(&state, "g-specific").await?, stored_specific);
    assert_eq!(stored_goal(&state, "g-any").await?, stored_any);

    // Clearing the end date makes the derived status active again.
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, None).await?,
        200
    );
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-any")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-behind")?["progress"]["pace"], "behind");

    // End before goal startDate is outside the window; end on today is inside.
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_before_start)).await?,
        200
    );
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-any")?["status"], "active");
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_today)).await?,
        200
    );
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "done");
    assert_eq!(find_goal(&goals, "g-any")?["status"], "done");

    // Specific roleId ignores other achieved roles.
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_in_window)).await?,
        200
    );
    assert_eq!(
        put_role(addr, &full, "r-two", &role_start, Some(&end_in_window)).await?,
        201
    );
    let r = send_json(addr, "DELETE", "/v1/career/roles/r-one", Some(&full), None).await?;
    assert_eq!(r.status, 204);
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-missing")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-any")?["status"], "done");

    // Reviving the deleted role returns done again.
    assert_eq!(
        put_role(addr, &full, "r-one", &role_start, Some(&end_in_window)).await?,
        201
    );
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-specific")?["status"], "done");
    let r = send_json(addr, "DELETE", "/v1/career/roles/r-two", Some(&full), None).await?;
    assert_eq!(r.status, 204);

    // Drop/reopen storage transitions around derived done.
    let r = send_json(addr, "POST", "/v1/goals/g-any/drop", Some(&full), None).await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["goal"]["status"], "dropped");
    assert_eq!(stored_goal(&state, "g-any").await?.0, "dropped");
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-any")?["status"], "dropped");
    let r = send_json(addr, "POST", "/v1/goals/g-any/reopen", Some(&full), None).await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["goal"]["status"], "done");
    assert_eq!(stored_goal(&state, "g-any").await?.0, "active");

    // Stored done overrides an unachieved career goal; drop/reopen still work.
    set_stored_status(&state, "g-missing", "done").await?;
    let goals = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals, "g-missing")?["status"], "done");
    let r = send_json(addr, "POST", "/v1/goals/g-missing/drop", Some(&full), None).await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["goal"]["status"], "dropped");
    let r = send_json(
        addr,
        "POST",
        "/v1/goals/g-missing/reopen",
        Some(&full),
        None,
    )
    .await?;
    assert_eq!(r.status, 200);
    assert_eq!(r.json()?["goal"]["status"], "active");
    assert_eq!(stored_goal(&state, "g-missing").await?.0, "active");

    // Manual completion endpoint is gone, including with a full token and existing goal.
    let r = send_json(addr, "POST", "/v1/goals/g-any/complete", Some(&full), None).await?;
    assert_eq!(r.status, 404);
    let r = send_json(
        addr,
        "POST",
        "/v1/goals/g-any/complete",
        Some(&full),
        Some(json!({})),
    )
    .await?;
    assert_eq!(r.status, 404);

    // List ordered active, done, dropped by derived status.
    let (status, _) = put_goal(
        addr,
        &full,
        "la-active",
        json!({ "title": "Plain active", "measure": { "kind": "none" }, "steps": [] }),
    )
    .await?;
    assert_eq!(status, 201);
    let (status, created) = put_goal(
        addr,
        &full,
        "lb-derived-done",
        json!({
            "title": "Derived done",
            "startDate": start,
            "measure": { "kind": "career" },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "done");
    let stored_lb = stored_goal(&state, "lb-derived-done").await?;
    assert_eq!(stored_lb.0, "active");
    let (status, _) = put_goal(
        addr,
        &full,
        "lc-stored-done",
        json!({ "title": "Stored done", "measure": { "kind": "none" }, "steps": [] }),
    )
    .await?;
    assert_eq!(status, 201);
    set_stored_status(&state, "lc-stored-done", "done").await?;
    let (status, _) = put_goal(
        addr,
        &full,
        "ld-dropped",
        json!({ "title": "Dropped", "measure": { "kind": "none" }, "steps": [] }),
    )
    .await?;
    assert_eq!(status, 201);
    let r = send_json(addr, "POST", "/v1/goals/ld-dropped/drop", Some(&full), None).await?;
    assert_eq!(r.status, 200);

    let goals = list_goals(addr, &full).await?;
    let order: Vec<String> = goals
        .iter()
        .map(|g| g["id"].as_str().unwrap_or_default().to_string())
        .filter(|id| {
            [
                "la-active",
                "lb-derived-done",
                "lc-stored-done",
                "ld-dropped",
            ]
            .contains(&id.as_str())
        })
        .collect();
    assert_eq!(
        order,
        vec![
            "la-active".to_string(),
            "lb-derived-done".to_string(),
            "lc-stored-done".to_string(),
            "ld-dropped".to_string()
        ]
    );
    let rank = |status: &str| match status {
        "active" => 0u8,
        "done" => 1u8,
        "dropped" => 2u8,
        _ => 3u8,
    };
    let ranks: Vec<u8> = goals
        .iter()
        .map(|g| rank(g["status"].as_str().unwrap_or_default()))
        .collect();
    assert!(ranks.windows(2).all(|w| w[0] <= w[1]));
    assert_eq!(find_goal(&goals, "lb-derived-done")?["status"], "done");
    assert_eq!(stored_goal(&state, "lb-derived-done").await?, stored_lb);
    assert_eq!(find_goal(&goals, "lc-stored-done")?["status"], "done");
    assert_eq!(find_goal(&goals, "ld-dropped")?["status"], "dropped");
    Ok(())
}

fn sample_statement(month_start: NaiveDate, today: NaiveDate) -> String {
    let period = format!(
        "{} - {}",
        month_start.format("%d/%m/%Y"),
        today.format("%d/%m/%Y")
    );
    let row_day = month_start.format("%d-%m-%y");
    format!(
        "\
PAGE/OF 1/1
Account MR. SAMPLE PERSON Reference Code 00000000000000000000
1 Example Road Account Number 123-4-56789-0
Period {period}
1/1(0000) Ending Balance 400.00
Total Withdrawal 1 Items 100.00
Total Deposit 1 Items 500.00
{row_day} Beginning Balance 0.00
{row_day} 09:00 Deposit 500.00 500.00 K PLUS From X1111 EXAMPLE SOURCE
{row_day} 10:00 Payment 100.00 400.00 K PLUS Paid for Ref A2 EXAMPLE SHOP
Issued by K PLUS
KBPDF-FM000-CA_SA-V.0-00-00
"
    )
}

fn sha256_hex(text: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(text.as_bytes());
    hex::encode(hasher.finalize())
}

#[tokio::test]
async fn other_goal_kinds_derived_status() -> TestResult {
    let (state, addr, full) = setup().await?;
    let today = today_bkk()?;
    let start = day(shift_day(today, -10)?);

    // Weight: current reading reaching target in the goal direction.
    for (value, offset) in [(72.0, -10i64), (70.0, 0)] {
        let measured = format!("{}T08:00:00+07:00", day(shift_day(today, offset)?));
        let r = send_json(
            addr,
            "POST",
            "/v1/health/weight",
            Some(&full),
            Some(json!({
                "deviceId": "scale",
                "metric": "weight",
                "valueNum": value,
                "unit": "kg",
                "measuredAt": measured,
                "source": "manual"
            })),
        )
        .await?;
        assert_eq!(r.status, 201, "weight seed failed: {:?}", r.body);
    }
    let (status, created) = put_goal(
        addr,
        &full,
        "g-w-done",
        json!({
            "title": "Reach 70",
            "startDate": start,
            "measure": { "kind": "weight", "targetKg": 70.0 },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "done");
    assert_eq!(created["goal"]["progress"]["current"], 70.0);
    assert_eq!(created["goal"]["progress"]["start"], 72.0);
    assert_eq!(created["goal"]["progress"]["target"], 70.0);
    assert_eq!(created["goal"]["progress"]["percent"], 100);
    let stored_weight = stored_goal(&state, "g-w-done").await?;
    assert_eq!(stored_weight.0, "active");

    let (status, created) = put_goal(
        addr,
        &full,
        "g-w-active",
        json!({
            "title": "Reach 65",
            "startDate": start,
            "measure": { "kind": "weight", "targetKg": 65.0 },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    assert_eq!(created["goal"]["progress"]["current"], 70.0);

    // Steps via kind none: empty and partial active, all done done.
    let (status, created) = put_goal(
        addr,
        &full,
        "g-steps-empty",
        json!({ "title": "No steps", "measure": { "kind": "none" }, "steps": [] }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    let (status, created) = put_goal(
        addr,
        &full,
        "g-steps-partial",
        json!({
            "title": "Partial",
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "One", "done": true },
                { "id": "s2", "title": "Two", "done": false }
            ]
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    let (status, created) = put_goal(
        addr,
        &full,
        "g-steps-all",
        json!({
            "title": "All done",
            "measure": { "kind": "none" },
            "steps": [
                { "id": "s1", "title": "One", "done": true },
                { "id": "s2", "title": "Two", "done": true }
            ]
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "done");
    let stored_steps = stored_goal(&state, "g-steps-all").await?;
    assert_eq!(stored_steps.0, "active");

    // Habit: recognized week progress still never auto-completes.
    let r = send_json(
        addr,
        "PUT",
        "/v1/habits/h-nfc",
        Some(&full),
        Some(json!({
            "name": "Tap tag",
            "kind": "nfc",
            "params": { "tagIds": ["tag-nfc"] },
            "perWeek": 7
        })),
    )
    .await?;
    assert_eq!(r.status, 201, "habit create failed: {:?}", r.body);
    let (status, created) = put_goal(
        addr,
        &full,
        "g-habit",
        json!({
            "title": "Tap daily",
            "measure": { "kind": "habit", "habitId": "h-nfc" },
            "steps": [{ "id": "s1", "title": "Do it", "done": true }]
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    let today_str = day(today);
    let r = send_json(
        addr,
        "POST",
        "/v1/activity/batch",
        Some(&full),
        Some(json!({
            "deviceId": "pixel",
            "events": [{
                "id": "act-nfc-1",
                "kind": "nfc",
                "occurredAt": format!("{today_str}T00:00:00+07:00"),
                "data": { "tagId": "tag-nfc" }
            }]
        })),
    )
    .await?;
    assert_eq!(r.status, 200, "activity batch failed: {:?}", r.body);
    assert_eq!(
        r.json()?,
        json!({ "accepted": 1, "duplicates": 0, "rejectedIds": [] })
    );

    // Spend and save goals before the statement exists.
    let month_start = today.with_day(1).ok_or("month start")?;
    let month_start_str = day(month_start);
    let (status, created) = put_goal(
        addr,
        &full,
        "g-spend",
        json!({
            "title": "Tiny cap",
            "startDate": month_start_str,
            "measure": { "kind": "spend", "limitSatang": 5000, "space": "all" },
            "steps": [{ "id": "s1", "title": "All steps", "done": true }]
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    let (status, created) = put_goal(
        addr,
        &full,
        "g-save",
        json!({
            "title": "Save 400 baht",
            "startDate": month_start_str,
            "measure": { "kind": "save", "targetSatang": 40000 },
            "steps": []
        }),
    )
    .await?;
    assert_eq!(status, 201);
    assert_eq!(created["goal"]["status"], "active");
    assert_eq!(created["goal"]["progress"]["pace"], "no_data");
    let stored_save = stored_goal(&state, "g-save").await?;
    assert_eq!(stored_save.0, "active");

    let stmt = sample_statement(month_start, today);
    let r = send_json(
        addr,
        "POST",
        "/v1/money/statements",
        Some(&full),
        Some(json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&stmt),
            "filename": "sample.pdf",
            "pageCount": 1,
            "text": stmt
        })),
    )
    .await?;
    assert_eq!(r.status, 201, "statement upload failed: {:?}", r.body);

    let goals = list_goals(addr, &full).await?;
    let habit = find_goal(&goals, "g-habit")?;
    assert_eq!(habit["status"], "active");
    assert_eq!(habit["progress"]["weekDone"], 1);
    assert_eq!(habit["progress"]["perWeek"], 7);
    assert_eq!(habit["progress"]["current"], 1);
    let spend = find_goal(&goals, "g-spend")?;
    assert_eq!(spend["status"], "active");
    assert_eq!(spend["progress"]["current"], 10000);
    assert_eq!(spend["progress"]["target"], 5000);
    assert_eq!(spend["progress"]["percent"], 100);
    assert_eq!(spend["progress"]["pace"], "over");
    let save = find_goal(&goals, "g-save")?;
    assert_eq!(save["status"], "done");
    assert_eq!(save["progress"]["current"], 40000);
    assert_eq!(save["progress"]["target"], 40000);
    assert_eq!(save["progress"]["percent"], 100);
    assert_eq!(save["progress"]["pace"], "on_track");
    assert_eq!(find_goal(&goals, "g-w-done")?["status"], "done");
    assert_eq!(find_goal(&goals, "g-w-active")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-steps-empty")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-steps-partial")?["status"], "active");
    assert_eq!(find_goal(&goals, "g-steps-all")?["status"], "done");

    // Reads never mutate stored goal status or updated_at.
    assert_eq!(stored_goal(&state, "g-w-done").await?, stored_weight);
    assert_eq!(stored_goal(&state, "g-steps-all").await?, stored_steps);
    assert_eq!(stored_goal(&state, "g-save").await?, stored_save);
    assert_eq!(stored_goal(&state, "g-spend").await?.0, "active");

    // Other measures remain derived done/active after a second read.
    let goals_again = list_goals(addr, &full).await?;
    assert_eq!(find_goal(&goals_again, "g-save")?["status"], "done");
    assert_eq!(find_goal(&goals_again, "g-habit")?["status"], "active");
    Ok(())
}
