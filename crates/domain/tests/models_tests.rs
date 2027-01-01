use everything_domain::{
    BodyMetric, CalendarSource, ExternalTaskUpsert, HealthSummary, SleepNight, Task, TaskStatus,
    TokenScope, WebhookEnvelope, local_day_bkk, sleep_night_bkk,
};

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
fn calendar_source_token_scope_and_webhook_envelope_serde() -> Result<(), serde_json::Error> {
    let encoded = serde_json::to_string(&CalendarSource::ActualLinux)?;
    assert_eq!(encoded, "\"actual_linux\"");
    let decoded: CalendarSource = serde_json::from_str("\"actual_health\"")?;
    assert_eq!(decoded, CalendarSource::ActualHealth);

    let scope = serde_json::to_string(&TokenScope::IngestWebhook)?;
    assert_eq!(scope, "\"ingest:webhook\"");

    let write_health = serde_json::to_string(&TokenScope::WriteHealth)?;
    assert_eq!(write_health, "\"write:health\"");
    let decoded_scope: TokenScope = serde_json::from_str("\"write:health\"")?;
    assert_eq!(decoded_scope, TokenScope::WriteHealth);

    let env = WebhookEnvelope {
        provider: "github".to_string(),
        delivery_id: "del-1".to_string(),
        received_at: "2026-04-12T00:00:00Z".to_string(),
        body_sha256: "abc".to_string(),
        body: serde_json::json!({"ok": true}),
    };
    let json = serde_json::to_string(&env)?;
    let roundtrip: WebhookEnvelope = serde_json::from_str(&json)?;
    assert_eq!(roundtrip, env);
    Ok(())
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
    let plain_roundtrip: Task = serde_json::from_value(plain_value)?;
    assert_eq!(plain_roundtrip, plain);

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
