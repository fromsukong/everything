use chrono::{DateTime, NaiveDate};
use everything_domain::{
    BlockPerson, BlockRepeatRule, ContactEventInstance, ContactEventPersonLink, ContactLog,
    ContactTimeEntry, ContactTimeSource, PlanBlockSeries, compute_contact_time_entries,
    contact_history, contact_time_summary, parse_iso_date,
};

type TestResult<T = ()> = Result<T, String>;

fn d(raw: &str) -> TestResult<NaiveDate> {
    parse_iso_date(raw)
}

fn bkk_ms(raw: &str) -> TestResult<i64> {
    DateTime::parse_from_rfc3339(raw)
        .map(|dt| dt.timestamp_millis())
        .map_err(|err| err.to_string())
}

fn person(contact_id: &str, name: &str) -> BlockPerson {
    BlockPerson {
        contact_id: contact_id.to_string(),
        name: name.to_string(),
    }
}

fn block_series(
    id: &str,
    start_iso: &str,
    end_iso: &str,
    repeat: Option<BlockRepeatRule>,
    skips: &[&str],
    people: Vec<BlockPerson>,
    removed_at: Option<&str>,
) -> PlanBlockSeries {
    PlanBlockSeries {
        id: id.to_string(),
        title: format!("Block {id}"),
        task_id: None,
        para_item_id: None,
        start_iso: start_iso.to_string(),
        end_iso: end_iso.to_string(),
        repeat,
        repeat_until: None,
        rev: 2,
        skipped_dates: skips.iter().map(|s| (*s).to_string()).collect(),
        people,
        place: None,
        removed_at: removed_at.map(ToOwned::to_owned),
    }
}

fn event(
    calendar_key: &str,
    event_id: i64,
    span: (&str, &str),
    title: &str,
    all_day: bool,
    start_iso: &str,
    start_date: Option<&str>,
) -> TestResult<ContactEventInstance> {
    let (begin_iso, end_iso) = span;
    Ok(ContactEventInstance {
        calendar_key: calendar_key.to_string(),
        event_id,
        begin_ms: bkk_ms(begin_iso)?,
        end_ms: bkk_ms(end_iso)?,
        title: title.to_string(),
        all_day,
        start_iso: start_iso.to_string(),
        start_date: start_date.map(ToOwned::to_owned),
    })
}

fn link(
    calendar_key: &str,
    event_id: i64,
    begin_iso: &str,
    contact_id: &str,
    updated_at: &str,
) -> TestResult<ContactEventPersonLink> {
    Ok(ContactEventPersonLink {
        calendar_key: calendar_key.to_string(),
        event_id,
        begin_ms: bkk_ms(begin_iso)?,
        contact_id: contact_id.to_string(),
        updated_at: updated_at.to_string(),
    })
}

fn log(id: &str, contact_id: &str, date: &str, title: &str) -> ContactLog {
    ContactLog {
        id: id.to_string(),
        contact_id: contact_id.to_string(),
        date: date.to_string(),
        title: title.to_string(),
    }
}

fn entry(
    contact_id: &str,
    id: &str,
    date: &str,
    start_iso: Option<&str>,
    minutes: Option<i64>,
    source: ContactTimeSource,
) -> ContactTimeEntry {
    ContactTimeEntry {
        contact_id: contact_id.to_string(),
        id: id.to_string(),
        date: date.to_string(),
        start_iso: start_iso.map(ToOwned::to_owned),
        minutes,
        title: format!("Title {id}"),
        source,
    }
}

#[test]
fn blocks_count_ended_lookback_skip_and_removal_rules() -> TestResult {
    let today = d("2027-01-20")?;
    let now_ms = bkk_ms("2027-01-20T12:00:00+07:00")?;
    let alex = vec![person("c-alex", "Alex Rivera")];
    let duplicate_alex = vec![
        person("c-alex", "Alex Rivera"),
        person("c-alex", "Alex Rivera"),
    ];
    let series = vec![
        // Ended before now and inside the 365-day lookback.
        block_series(
            "ended",
            "2027-01-19T09:00:00+07:00",
            "2027-01-19T09:45:00+07:00",
            None,
            &[],
            duplicate_alex,
            None,
        ),
        // Started today but has not ended by now.
        block_series(
            "not-ended",
            "2027-01-20T11:30:00+07:00",
            "2027-01-20T12:30:00+07:00",
            None,
            &[],
            alex.clone(),
            None,
        ),
        // Lookback boundary day included, day before excluded.
        block_series(
            "lookback-edge",
            "2026-01-20T10:00:00+07:00",
            "2026-01-20T10:30:00+07:00",
            None,
            &[],
            alex.clone(),
            None,
        ),
        block_series(
            "too-old",
            "2026-01-19T10:00:00+07:00",
            "2026-01-19T10:30:00+07:00",
            None,
            &[],
            alex.clone(),
            None,
        ),
        // Repeating block skips one occurrence and counts ended occurrences before removal.
        block_series(
            "repeat-removed",
            "2027-01-16T09:00:00+07:00",
            "2027-01-16T09:30:00+07:00",
            Some(BlockRepeatRule::Daily),
            &["2027-01-17"],
            alex.clone(),
            Some("2027-01-18T09:15:00+07:00"),
        ),
        // Removed one-off counts nothing even when it ended before removal.
        block_series(
            "one-removed",
            "2027-01-18T10:00:00+07:00",
            "2027-01-18T11:00:00+07:00",
            None,
            &[],
            alex,
            Some("2027-01-20T00:00:00+07:00"),
        ),
        // No people means no entries.
        block_series(
            "no-people",
            "2027-01-19T11:00:00+07:00",
            "2027-01-19T12:00:00+07:00",
            None,
            &[],
            Vec::new(),
            None,
        ),
    ];
    let entries = compute_contact_time_entries(&series, &[], &[], &[], today, now_ms)?;

    let ids: Vec<&str> = entries.iter().map(|e| e.id.as_str()).collect();
    assert!(!ids.contains(&"not-ended"));
    assert!(!ids.contains(&"too-old"));
    assert!(!ids.contains(&"one-removed"));
    assert!(!ids.contains(&"no-people"));

    let ended: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "ended").collect();
    assert_eq!(ended.len(), 1, "duplicate people must be deduplicated");
    assert_eq!(ended[0].contact_id, "c-alex");
    assert_eq!(ended[0].date, "2027-01-19");
    assert_eq!(
        ended[0].start_iso.as_deref(),
        Some("2027-01-19T09:00:00+07:00")
    );
    assert_eq!(ended[0].minutes, Some(45));
    assert_eq!(ended[0].title, "Block ended");
    assert_eq!(ended[0].source, ContactTimeSource::Block);

    let edge: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "lookback-edge").collect();
    assert_eq!(edge.len(), 1);
    assert_eq!(edge[0].date, "2026-01-20");

    let repeat_dates: Vec<&str> = entries
        .iter()
        .filter(|e| e.id == "repeat-removed")
        .map(|e| e.date.as_str())
        .collect();
    // Jan 16 counts; Jan 17 skipped; Jan 18 ends after 09:15 removal; Jan 19/20 after removal.
    assert_eq!(repeat_dates, vec!["2027-01-16"]);
    assert_eq!(
        entries
            .iter()
            .filter(|e| e.id == "repeat-removed")
            .map(|e| e.minutes)
            .collect::<Vec<_>>(),
        vec![Some(30)]
    );
    Ok(())
}

#[test]
fn events_match_exact_fallback_all_day_started_and_dedupe() -> TestResult {
    let today = d("2027-01-20")?;
    let now_ms = bkk_ms("2027-01-20T12:00:00+07:00")?;

    let ev_exact = event(
        "pixel:1",
        101,
        ("2027-01-19T09:00:00+07:00", "2027-01-19T09:45:00+07:00"),
        "Coffee sync",
        false,
        "2027-01-19T09:00:00+07:00",
        None,
    )?;
    // Unique live instance of event 102, linked at a stale begin timestamp.
    let ev_fallback = event(
        "pixel:1",
        102,
        ("2027-01-19T10:00:00+07:00", "2027-01-19T10:30:00+07:00"),
        "Moved lunch",
        false,
        "",
        None,
    )?;
    // Two live instances of event 103: only exact timestamp matches apply.
    let ev_repeat_a = event(
        "pixel:1",
        103,
        ("2027-01-18T09:00:00+07:00", "2027-01-18T09:20:00+07:00"),
        "Standup A",
        false,
        "2027-01-18T09:00:00+07:00",
        None,
    )?;
    let ev_repeat_b = event(
        "pixel:1",
        103,
        ("2027-01-19T09:00:00+07:00", "2027-01-19T09:20:00+07:00"),
        "Standup B",
        false,
        "2027-01-19T09:00:00+07:00",
        None,
    )?;
    let ev_all_day = event(
        "pixel:1",
        104,
        ("2027-01-18T00:00:00+07:00", "2027-01-19T00:00:00+07:00"),
        "Summit",
        true,
        "2027-01-18T00:00:00+07:00",
        Some("2027-01-18"),
    )?;
    let ev_future = event(
        "pixel:1",
        105,
        ("2027-01-20T13:00:00+07:00", "2027-01-20T14:00:00+07:00"),
        "Later today",
        false,
        "2027-01-20T13:00:00+07:00",
        None,
    )?;
    let ev_future_all_day = event(
        "pixel:1",
        106,
        ("2027-01-21T00:00:00+07:00", "2027-01-22T00:00:00+07:00"),
        "Tomorrow",
        true,
        "2027-01-21T00:00:00+07:00",
        Some("2027-01-21"),
    )?;
    let ev_unlinked = event(
        "pixel:1",
        107,
        ("2027-01-19T11:00:00+07:00", "2027-01-19T11:30:00+07:00"),
        "No people",
        false,
        "2027-01-19T11:00:00+07:00",
        None,
    )?;
    // Exact link for repeat occurrence A, fallback-only stale link should not apply to B.
    let links = vec![
        link(
            "pixel:1",
            101,
            "2027-01-19T09:00:00+07:00",
            "c-alex",
            "2027-01-19T00:00:00Z",
        )?,
        link(
            "pixel:1",
            101,
            "2027-01-19T09:00:00+07:00",
            "c-alex",
            "2027-01-19T00:01:00Z",
        )?,
        link(
            "pixel:1",
            102,
            "2027-01-18T10:00:00+07:00",
            "c-old",
            "2027-01-19T00:00:00Z",
        )?,
        link(
            "pixel:1",
            102,
            "2027-01-17T10:00:00+07:00",
            "c-alex",
            "2027-01-19T01:00:00Z",
        )?,
        link(
            "pixel:1",
            103,
            "2027-01-18T09:00:00+07:00",
            "c-alex",
            "2027-01-18T00:00:00Z",
        )?,
        link(
            "pixel:1",
            104,
            "2027-01-18T00:00:00+07:00",
            "c-alex",
            "2027-01-18T00:00:00Z",
        )?,
        link(
            "pixel:1",
            105,
            "2027-01-20T13:00:00+07:00",
            "c-alex",
            "2027-01-20T00:00:00Z",
        )?,
        link(
            "pixel:1",
            106,
            "2027-01-21T00:00:00+07:00",
            "c-alex",
            "2027-01-20T00:00:00Z",
        )?,
    ];
    let events = vec![
        ev_exact,
        ev_fallback,
        ev_repeat_a,
        ev_repeat_b,
        ev_all_day,
        ev_future,
        ev_future_all_day,
        ev_unlinked,
    ];
    let entries = compute_contact_time_entries(&[], &events, &links, &[], today, now_ms)?;

    let exact: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "101").collect();
    assert_eq!(exact.len(), 1);
    assert_eq!(exact[0].contact_id, "c-alex");
    assert_eq!(exact[0].date, "2027-01-19");
    assert_eq!(exact[0].minutes, Some(45));
    assert_eq!(
        exact[0].start_iso.as_deref(),
        Some("2027-01-19T09:00:00+07:00")
    );
    assert_eq!(exact[0].title, "Coffee sync");
    assert_eq!(exact[0].source, ContactTimeSource::Event);

    let fallback: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "102").collect();
    assert_eq!(fallback.len(), 1);
    assert_eq!(fallback[0].contact_id, "c-alex");
    assert!(
        entries.iter().all(|e| e.contact_id != "c-old"),
        "stale links should not survive fallback"
    );
    assert_eq!(
        fallback[0].start_iso.as_deref(),
        Some("2027-01-19T10:00:00+07:00"),
        "empty start_iso falls back to BKK begin timestamp"
    );
    assert_eq!(fallback[0].minutes, Some(30));

    let repeat_entries: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "103").collect();
    assert_eq!(repeat_entries.len(), 1);
    assert_eq!(repeat_entries[0].title, "Standup A");
    assert_eq!(repeat_entries[0].date, "2027-01-18");

    let all_day: Vec<&ContactTimeEntry> = entries.iter().filter(|e| e.id == "104").collect();
    assert_eq!(all_day.len(), 1);
    assert_eq!(all_day[0].date, "2027-01-18");
    assert_eq!(all_day[0].start_iso, None);
    assert_eq!(all_day[0].minutes, Some(0));

    assert!(entries.iter().all(|e| e.id != "105"));
    assert!(entries.iter().all(|e| e.id != "106"));
    assert!(entries.iter().all(|e| e.id != "107"));
    Ok(())
}

#[test]
fn logs_summary_and_history_cover_all_sources() -> TestResult {
    let today = d("2027-01-20")?;
    let logs = vec![
        log("log-new", "c-alex", "2027-01-18", "Lunch walk"),
        log("log-empty", "c-alex", "2027-01-19", ""),
        log("log-future", "c-alex", "2027-01-21", "Tomorrow"),
        log("log-bad", "c-alex", "not-a-date", "Bad"),
        log("log-other", "c-sam", "2027-01-20", "Other"),
    ];
    let entries = compute_contact_time_entries(&[], &[], &[], &logs, today, 0)?;
    let alex_logs: Vec<&ContactTimeEntry> = entries
        .iter()
        .filter(|e| e.contact_id == "c-alex")
        .collect();
    assert_eq!(alex_logs.len(), 2);
    assert!(
        alex_logs
            .iter()
            .all(|e| e.start_iso.is_none() && e.minutes.is_none())
    );
    assert!(alex_logs.iter().all(|e| e.source == ContactTimeSource::Log));
    assert!(
        entries
            .iter()
            .all(|e| e.id != "log-future" && e.id != "log-bad")
    );

    let entries = vec![
        entry(
            "c-alex",
            "blk-old",
            "2026-10-21",
            Some("2026-10-21T09:00:00+07:00"),
            Some(100),
            ContactTimeSource::Block,
        ),
        entry(
            "c-alex",
            "blk-edge",
            "2026-10-22",
            Some("2026-10-22T09:00:00+07:00"),
            Some(10),
            ContactTimeSource::Block,
        ),
        entry(
            "c-alex",
            "evt-10",
            "2027-01-10",
            Some("2027-01-10T09:00:00+07:00"),
            Some(30),
            ContactTimeSource::Event,
        ),
        entry(
            "c-alex",
            "blk-jan15",
            "2027-01-15",
            Some("2027-01-15T10:00:00+07:00"),
            Some(60),
            ContactTimeSource::Block,
        ),
        entry(
            "c-alex",
            "log-jan18",
            "2027-01-18",
            None,
            None,
            ContactTimeSource::Log,
        ),
        entry(
            "c-sam",
            "other",
            "2027-01-19",
            Some("2027-01-19T09:00:00+07:00"),
            Some(500),
            ContactTimeSource::Event,
        ),
    ];
    let summary = contact_time_summary(&entries, "c-alex", today);
    assert_eq!(summary.last_met_on.as_deref(), Some("2027-01-18"));
    // 90-day cutoff is 2026-10-22 inclusive; logs add zero minutes.
    assert_eq!(summary.minutes_together_90d, 10 + 30 + 60);
    let sam_summary = contact_time_summary(&entries, "c-sam", today);
    assert_eq!(sam_summary.last_met_on.as_deref(), Some("2027-01-19"));
    assert_eq!(sam_summary.minutes_together_90d, 500);
    let none = contact_time_summary(&entries, "c-none", today);
    assert_eq!(none.last_met_on, None);
    assert_eq!(none.minutes_together_90d, 0);

    let history = contact_history(&entries, "c-alex", 50);
    let ids: Vec<&str> = history.iter().map(|e| e.id.as_str()).collect();
    assert_eq!(
        ids,
        vec!["log-jan18", "blk-jan15", "evt-10", "blk-edge", "blk-old"]
    );
    assert!(history.iter().all(|e| e.contact_id == "c-alex"));
    let limited = contact_history(&entries, "c-alex", 2);
    assert_eq!(limited.len(), 2);
    assert_eq!(limited[0].id, "log-jan18");
    assert_eq!(limited[1].id, "blk-jan15");

    let same_day = vec![
        entry(
            "c-alex",
            "b",
            "2027-01-17",
            Some("2027-01-17T09:00:00+07:00"),
            Some(5),
            ContactTimeSource::Block,
        ),
        entry(
            "c-alex",
            "c",
            "2027-01-17",
            Some("2027-01-17T10:00:00+07:00"),
            Some(5),
            ContactTimeSource::Event,
        ),
        entry(
            "c-alex",
            "a",
            "2027-01-17",
            None,
            None,
            ContactTimeSource::Log,
        ),
    ];
    let ordered_history = contact_history(&same_day, "c-alex", 10);
    let ordered: Vec<&str> = ordered_history.iter().map(|e| e.id.as_str()).collect();
    assert_eq!(ordered, vec!["c", "b", "a"]);
    Ok(())
}

#[test]
fn debug_impls_redact_titles_and_names() {
    let entry = entry(
        "c-alex",
        "id",
        "2027-01-01",
        None,
        None,
        ContactTimeSource::Log,
    );
    let rendered = format!("{entry:?}");
    assert!(rendered.contains("<redacted>"));
    assert!(!rendered.contains("Title id"));
    let event = ContactEventInstance {
        calendar_key: "pixel:1".to_string(),
        event_id: 1,
        begin_ms: 0,
        end_ms: 0,
        title: "SECRET_EVENT_TITLE".to_string(),
        all_day: false,
        start_iso: String::new(),
        start_date: None,
    };
    assert!(!format!("{event:?}").contains("SECRET_EVENT_TITLE"));
    let log = ContactLog {
        id: "l".to_string(),
        contact_id: "c".to_string(),
        date: "2027-01-01".to_string(),
        title: "SECRET_LOG_TITLE".to_string(),
    };
    assert!(!format!("{log:?}").contains("SECRET_LOG_TITLE"));
    let person = person("c-alex", "SECRET_PERSON_NAME");
    assert!(!format!("{person:?}").contains("SECRET_PERSON_NAME"));
}
