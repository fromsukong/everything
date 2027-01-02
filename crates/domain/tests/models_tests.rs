use everything_domain::{
    BodyMetric, CalendarSource, DriveNodeMetadata, ExternalTaskUpsert, HealthSummary, ParaItem,
    ParaStatus, ParaType, RepeatRule, SleepNight, Task, TaskItem, TaskStatus, TokenScope,
    is_allowed_drive_node, local_day_bkk, sleep_night_bkk,
};
use std::collections::HashMap;

#[test]
fn bkk_day_helpers_convert_utc_to_utc_plus_7() -> Result<(), String> {
    assert_eq!(local_day_bkk("2026-04-11T16:59:59Z")?, "2026-04-11");
    assert_eq!(local_day_bkk("2026-04-11T17:00:00Z")?, "2026-04-12");
    assert_eq!(local_day_bkk(" 2026-04-12T07:30:00+07:00 ")?, "2026-04-12");
    assert_eq!(sleep_night_bkk("2026-04-11T23:45:00Z")?, "2026-04-12");
    assert!(local_day_bkk("not-a-timestamp").is_err());
    Ok(())
}

#[test]
fn calendar_source_and_token_scope_serde() -> Result<(), serde_json::Error> {
    let encoded = serde_json::to_string(&CalendarSource::ActualLinux)?;
    assert_eq!(encoded, "\"actual_linux\"");
    let decoded: CalendarSource = serde_json::from_str("\"actual_health\"")?;
    assert_eq!(decoded, CalendarSource::ActualHealth);

    let scope = serde_json::to_string(&TokenScope::IngestDevice)?;
    assert_eq!(scope, "\"ingest:device\"");

    let write_calendar = serde_json::to_string(&TokenScope::WriteCalendar)?;
    assert_eq!(write_calendar, "\"write:calendar\"");
    assert_eq!(
        serde_json::from_str::<TokenScope>("\"write:calendar\"")?,
        TokenScope::WriteCalendar
    );

    let write_health = serde_json::to_string(&TokenScope::WriteHealth)?;
    assert_eq!(write_health, "\"write:health\"");
    let decoded_scope: TokenScope = serde_json::from_str("\"write:health\"")?;
    assert_eq!(decoded_scope, TokenScope::WriteHealth);

    let read_money = serde_json::to_string(&TokenScope::ReadMoney)?;
    assert_eq!(read_money, "\"read:money\"");
    let write_money = serde_json::to_string(&TokenScope::WriteMoney)?;
    assert_eq!(write_money, "\"write:money\"");
    assert_eq!(
        serde_json::from_str::<TokenScope>("\"read:money\"")?,
        TokenScope::ReadMoney
    );
    assert_eq!(
        serde_json::from_str::<TokenScope>("\"write:money\"")?,
        TokenScope::WriteMoney
    );

    assert_eq!(
        serde_json::to_string(&TokenScope::ReadActivity)?,
        "\"read:activity\""
    );
    assert_eq!(
        serde_json::to_string(&TokenScope::WriteActivity)?,
        "\"write:activity\""
    );
    assert_eq!(
        serde_json::from_str::<TokenScope>("\"read:activity\"")?,
        TokenScope::ReadActivity
    );
    assert_eq!(
        serde_json::from_str::<TokenScope>("\"write:activity\"")?,
        TokenScope::WriteActivity
    );
    Ok(())
}

#[test]
fn drive_guard_enforces_strict_boundary_rules() {
    const TEST_DRIVE_ROOT: &str = "root-para-test-id";
    let folder = |id: &str, name: &str, parents: &[&str]| DriveNodeMetadata {
        id: id.to_string(),
        name: name.to_string(),
        mime_type: "application/vnd.google-apps.folder".to_string(),
        parents: parents.iter().map(|p| (*p).to_string()).collect(),
        trashed: false,
        drive_id: None,
        shortcut_target_id: None,
    };
    let file = |id: &str, name: &str, parents: &[&str]| DriveNodeMetadata {
        id: id.to_string(),
        name: name.to_string(),
        mime_type: "text/plain".to_string(),
        parents: parents.iter().map(|p| (*p).to_string()).collect(),
        trashed: false,
        drive_id: None,
        shortcut_target_id: None,
    };

    let mut lookup = HashMap::new();
    lookup.insert(
        TEST_DRIVE_ROOT.to_string(),
        folder(TEST_DRIVE_ROOT, "0 PARA", &["my-drive"]),
    );
    lookup.insert(
        "p1".to_string(),
        folder("p1", "1 Project", &[TEST_DRIVE_ROOT]),
    );
    lookup.insert(
        "pw".to_string(),
        folder("pw", "\u{200B}Ｐａｓｓｗｏｒｄ\u{FEFF}", &[TEST_DRIVE_ROOT]),
    );
    lookup.insert("old".to_string(), folder("old", "Old Para", &["my-drive"]));

    assert!(is_allowed_drive_node(
        &file("f1", "plan.md", &["p1"]),
        &lookup,
        TEST_DRIVE_ROOT
    ));
    assert!(!is_allowed_drive_node(
        &file("f2", "old.md", &["old"]),
        &lookup,
        TEST_DRIVE_ROOT
    ));
    assert!(!is_allowed_drive_node(
        &file("s1", "sample-release.jks", &[TEST_DRIVE_ROOT]),
        &lookup,
        TEST_DRIVE_ROOT
    ));
    assert!(!is_allowed_drive_node(
        &file("s2", "x.txt", &["pw"]),
        &lookup,
        TEST_DRIVE_ROOT
    ));
    assert!(!is_allowed_drive_node(
        &file("mp", "mix.md", &[TEST_DRIVE_ROOT, "pw"]),
        &lookup,
        TEST_DRIVE_ROOT
    ));
    assert!(!is_allowed_drive_node(
        &file("mm", "mix2.md", &[TEST_DRIVE_ROOT, "missing"]),
        &lookup,
        TEST_DRIVE_ROOT
    ));

    let mut shortcut = file("sc", "link.md", &["p1"]);
    shortcut.shortcut_target_id = Some("ext-id".to_string());
    assert!(!is_allowed_drive_node(&shortcut, &lookup, TEST_DRIVE_ROOT));
    let mut mime_sc = file("sc2", "link2.md", &["p1"]);
    mime_sc.mime_type = "application/vnd.google-apps.shortcut".to_string();
    assert!(!is_allowed_drive_node(&mime_sc, &lookup, TEST_DRIVE_ROOT));
}

#[test]
fn task_external_fields_serde_roundtrip_and_skip_none() -> Result<(), serde_json::Error> {
    let plain = Task {
        id: "task-1".to_string(),
        title: "Write docs".to_string(),
        notes: None,
        status: TaskStatus::Todo,
        priority: 2,
        estimate_minutes: Some(30),
        para_item_id: None,
        due_date: None,
        planned_date: None,
        planned_time: None,
        notify: true,
        repeat: None,
        items: vec![],
        rev: 1,
        created_at: None,
        completed_at: None,
        external_source: None,
        external_id: None,
        external_url: None,
        updated_at: "2027-01-01T00:00:00Z".to_string(),
    };
    let plain_value = serde_json::to_value(&plain)?;
    assert!(plain_value.get("externalSource").is_none());
    assert!(plain_value.get("externalId").is_none());
    assert!(plain_value.get("externalUrl").is_none());
    assert_eq!(plain_value["notify"], true);
    assert_eq!(plain_value["items"], serde_json::json!([]));
    let plain_roundtrip: Task = serde_json::from_value(plain_value)?;
    assert_eq!(plain_roundtrip, plain);

    // Older payloads without planned/repeat/items fields still parse with defaults.
    let legacy: Task = serde_json::from_value(serde_json::json!({
        "id": "legacy-1",
        "title": "Old task",
        "notes": null,
        "status": "todo",
        "priority": 3,
        "estimateMinutes": null,
        "paraItemId": null,
        "dueDate": null,
        "rev": 0,
        "updatedAt": "2027-01-01T00:00:00Z"
    }))?;
    assert_eq!(legacy.planned_date, None);
    assert_eq!(legacy.planned_time, None);
    assert!(legacy.notify);
    assert_eq!(legacy.repeat, None);
    assert!(legacy.items.is_empty());

    let planned = Task {
        planned_date: Some("2027-01-31".to_string()),
        planned_time: Some("09:00".to_string()),
        notify: false,
        repeat: Some(RepeatRule::Monthly),
        items: vec![TaskItem {
            id: "item-1".to_string(),
            title: "Apples".to_string(),
            position: 0,
            done: true,
            done_at: Some("2027-01-01T01:00:00Z".to_string()),
        }],
        ..plain.clone()
    };
    let planned_val = serde_json::to_value(&planned)?;
    assert_eq!(planned_val["plannedDate"], "2027-01-31");
    assert_eq!(planned_val["plannedTime"], "09:00");
    assert_eq!(planned_val["notify"], false);
    assert_eq!(planned_val["repeat"], "monthly");
    assert_eq!(planned_val["items"][0]["done"], true);
    assert_eq!(serde_json::from_value::<Task>(planned_val)?, planned);

    let linked = Task {
        external_source: Some("github".to_string()),
        external_id: Some("example-org/example-repo#42".to_string()),
        external_url: Some("https://github.com/example-org/example-repo/issues/42".to_string()),
        ..plain
    };
    let linked_value = serde_json::to_value(&linked)?;
    assert_eq!(linked_value["externalSource"], "github");
    assert_eq!(linked_value["externalId"], "example-org/example-repo#42");
    assert_eq!(
        linked_value["externalUrl"],
        "https://github.com/example-org/example-repo/issues/42"
    );
    let linked_roundtrip: Task = serde_json::from_value(linked_value)?;
    assert_eq!(linked_roundtrip, linked);
    Ok(())
}

#[test]
fn external_task_upsert_serde_roundtrip() -> Result<(), serde_json::Error> {
    let upsert = ExternalTaskUpsert {
        external_source: "github".to_string(),
        external_id: "example-org/example-repo#7".to_string(),
        external_url: "https://github.com/example-org/example-repo/issues/7".to_string(),
        title: "Ship daily loop".to_string(),
        notes: Some("Synced from issue".to_string()),
        status: TaskStatus::Doing,
        priority: Some(1),
        para_item_id: Some("para-sample".to_string()),
    };
    let value = serde_json::to_value(&upsert)?;
    assert_eq!(value["externalSource"], "github");
    assert_eq!(value["paraItemId"], "para-sample");
    let roundtrip: ExternalTaskUpsert = serde_json::from_value(value)?;
    assert_eq!(roundtrip, upsert);

    let minimal: ExternalTaskUpsert = serde_json::from_value(serde_json::json!({
        "externalSource": "github",
        "externalId": "example-org/example-repo#8",
        "externalUrl": "https://github.com/example-org/example-repo/issues/8",
        "title": "Minimal issue",
        "status": "todo"
    }))?;
    assert_eq!(minimal.notes, None);
    assert_eq!(minimal.priority, None);
    assert_eq!(minimal.para_item_id, None);
    Ok(())
}

#[test]
fn health_models_serde_roundtrip() -> Result<(), serde_json::Error> {
    let sleep = SleepNight {
        id: "sleep-1".to_string(),
        device_id: "phone-1".to_string(),
        sleep_date: "2027-01-01".to_string(),
        start_iso: "2026-12-31T16:30:00Z".to_string(),
        end_iso: "2027-01-01T00:00:00Z".to_string(),
        duration_minutes: 450,
        nap_minutes: 0,
        deep_minutes: Some(90),
        rem_minutes: Some(105),
        source: "health_connect".to_string(),
        updated_at: "2027-01-01T00:05:00Z".to_string(),
    };
    let sleep_val = serde_json::to_value(&sleep)?;
    assert_eq!(sleep_val["deviceId"], "phone-1");
    assert_eq!(sleep_val["sleepDate"], "2027-01-01");
    assert_eq!(sleep_val["durationMinutes"], 450);
    assert_eq!(serde_json::from_value::<SleepNight>(sleep_val)?, sleep);

    let weight = BodyMetric {
        id: "bm-1".to_string(),
        device_id: "scale-1".to_string(),
        metric: "weight".to_string(),
        value_num: 70.5,
        unit: "kg".to_string(),
        measured_at: "2027-01-01T00:10:00Z".to_string(),
        source: "manual".to_string(),
    };
    let weight_val = serde_json::to_value(&weight)?;
    assert_eq!(weight_val["deviceId"], "scale-1");
    assert_eq!(weight_val["valueNum"], 70.5);
    assert_eq!(weight_val["measuredAt"], "2027-01-01T00:10:00Z");
    assert_eq!(serde_json::from_value::<BodyMetric>(weight_val)?, weight);

    let summary = HealthSummary {
        target_sleep_minutes: 480,
        latest_sleep: Some(sleep.clone()),
        sleep_nights: vec![sleep],
        latest_weight: Some(weight.clone()),
        weight_history: vec![weight],
    };
    let summary_val = serde_json::to_value(&summary)?;
    assert_eq!(summary_val["targetSleepMinutes"], 480);
    assert_eq!(summary_val["sleepNights"].as_array().map(Vec::len), Some(1));
    assert_eq!(
        summary_val["weightHistory"].as_array().map(Vec::len),
        Some(1)
    );
    let summary_roundtrip: HealthSummary = serde_json::from_value(summary_val)?;
    assert_eq!(summary_roundtrip, summary);
    Ok(())
}

#[test]
fn para_item_period_serde_omits_none_and_parses_legacy() -> Result<(), serde_json::Error> {
    let plain = ParaItem {
        id: "proj-1".to_string(),
        slug: "demo".to_string(),
        title: "Demo project".to_string(),
        r#type: ParaType::Project,
        status: ParaStatus::Active,
        parent_id: None,
        role: None,
        drive_folder_id: None,
        github_repos: vec![],
        obsidian_path: None,
        review_cadence_days: 7,
        last_activity_at: None,
        original_type: None,
        last_reviewed_at: None,
        start_date: None,
        target_date: None,
        created_at: None,
        updated_at: "2027-01-01T00:00:00Z".to_string(),
        color: None,
        has_image: false,
        image_updated_at: None,
    };
    let plain_val = serde_json::to_value(&plain)?;
    assert!(plain_val.get("startDate").is_none());
    assert!(plain_val.get("targetDate").is_none());
    assert_eq!(serde_json::from_value::<ParaItem>(plain_val)?, plain);

    let legacy: ParaItem = serde_json::from_value(serde_json::json!({
        "id": "proj-legacy",
        "slug": "legacy",
        "title": "Legacy project",
        "type": "project",
        "status": "active",
        "parentId": null,
        "role": null,
        "driveFolderId": null,
        "githubRepos": [],
        "obsidianPath": null,
        "reviewCadenceDays": 14,
        "lastActivityAt": null,
        "updatedAt": "2027-01-01T00:00:00Z"
    }))?;
    assert_eq!(legacy.start_date, None);
    assert_eq!(legacy.target_date, None);

    let dated = ParaItem {
        start_date: Some("2027-01-10".to_string()),
        target_date: Some("2027-03-31".to_string()),
        ..plain
    };
    let dated_val = serde_json::to_value(&dated)?;
    assert_eq!(dated_val["startDate"], "2027-01-10");
    assert_eq!(dated_val["targetDate"], "2027-03-31");
    assert_eq!(serde_json::from_value::<ParaItem>(dated_val)?, dated);
    Ok(())
}
