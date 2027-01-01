use everything_domain::{
    CalendarSource, TokenScope, WebhookEnvelope, local_day_bkk, sleep_night_bkk,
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
