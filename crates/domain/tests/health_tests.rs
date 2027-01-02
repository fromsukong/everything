use everything_domain::{SleepSession, derive_sleep_night_for_session, derive_sleep_nights};

fn session(
    id: &str,
    device: &str,
    ext: &str,
    start: &str,
    end: &str,
    source: &str,
    (awake, deep, rem): (i64, Option<i64>, Option<i64>),
) -> SleepSession {
    SleepSession {
        id: id.to_string(),
        device_id: device.to_string(),
        external_id: ext.to_string(),
        start_iso: start.to_string(),
        end_iso: end.to_string(),
        awake_minutes: awake,
        deep_minutes: deep,
        rem_minutes: rem,
        source: source.to_string(),
        updated_at: "2027-01-01T10:00:00Z".to_string(),
        deleted_at: None,
    }
}

#[test]
fn night_then_afternoon_nap_combines_on_bkk_date() {
    // Night: 23:00 2026-12-30 -> 07:00 2026-12-31 BKK (480m, 20m awake => 460m)
    let night = session(
        "s-night",
        "phone",
        "n1",
        "2026-12-30T16:00:00Z",
        "2026-12-31T00:00:00Z",
        "health_connect",
        (20, Some(90), Some(100)),
    );
    // Nap: 14:00 -> 14:45 2026-12-31 BKK (45m, 5m awake => 40m); gap is 7h > 2h
    let nap = session(
        "s-nap",
        "phone",
        "n2",
        "2026-12-31T07:00:00Z",
        "2026-12-31T07:45:00Z",
        "nap_app",
        (5, Some(10), Some(5)),
    );
    let nights = derive_sleep_nights(&[nap, night]);
    assert_eq!(nights.len(), 1);
    let n = &nights[0];
    assert_eq!(n.sleep_date, "2026-12-31");
    assert_eq!(n.id, "s-night");
    assert_eq!(n.device_id, "phone");
    assert_eq!(n.source, "health_connect");
    assert_eq!(n.deep_minutes, Some(90));
    assert_eq!(n.rem_minutes, Some(100));
    assert_eq!(n.start_iso, "2026-12-30T16:00:00.000Z");
    assert_eq!(n.end_iso, "2026-12-31T00:00:00.000Z");
    assert_eq!(n.nap_minutes, 40);
    assert_eq!(n.duration_minutes, 500);
}

#[test]
fn split_night_2200_2330_and_0030_0700_merges_without_counting_gap() {
    // BKK: 2026-12-30 22:00-23:30 (90m) + 2026-12-31 00:30-07:00 (390m, 15m awake)
    // Gap is 1h <= 2h => merged into one episode ending 2026-12-31 07:00 BKK.
    let part1 = session(
        "s-part1",
        "watch",
        "p1",
        "2026-12-30T15:00:00Z",
        "2026-12-30T16:30:00Z",
        "watch_a",
        (5, Some(15), Some(10)),
    );
    let part2 = session(
        "s-part2",
        "watch",
        "p2",
        "2026-12-30T17:30:00Z",
        "2026-12-31T00:00:00Z",
        "watch_b",
        (15, Some(80), Some(95)),
    );
    let nights = derive_sleep_nights(&[part2.clone(), part1.clone()]);
    assert_eq!(nights.len(), 1);
    let n = &nights[0];
    assert_eq!(n.sleep_date, "2026-12-31");
    assert_eq!(n.start_iso, "2026-12-30T15:00:00.000Z");
    assert_eq!(n.end_iso, "2026-12-31T00:00:00.000Z");
    // Union = 90 + 390 = 480m; both parts' awake time (5m + 15m) => 460m.
    assert_eq!(n.duration_minutes, 460);
    assert_eq!(n.nap_minutes, 0);
    assert_eq!(n.id, "s-part2");
    assert_eq!(n.source, "watch_b");
    assert_eq!(n.deep_minutes, Some(80));
    assert_eq!(n.rem_minutes, Some(95));
    assert_eq!(
        derive_sleep_night_for_session(&[part1, part2], "s-part1").map(|night| night.sleep_date),
        Some("2026-12-31".to_string())
    );
}

#[test]
fn two_apps_same_night_do_not_double_count() {
    // App A: 23:00-07:00 BKK (480m, awake 10m) — longest
    let app_a = session(
        "s-a",
        "phone",
        "a-1",
        "2026-12-30T16:00:00Z",
        "2026-12-31T00:00:00Z",
        "app_a",
        (10, Some(85), Some(105)),
    );
    // App B: 23:10-07:05 BKK (475m, awake 5m)
    let app_b = session(
        "s-b",
        "phone",
        "b-1",
        "2026-12-30T16:10:00Z",
        "2026-12-31T00:05:00Z",
        "app_b",
        (5, Some(70), Some(90)),
    );
    let nights = derive_sleep_nights(&[app_a, app_b]);
    assert_eq!(nights.len(), 1);
    let n = &nights[0];
    // Union = 23:00-07:05 = 485m; awake from longest (app_a) = 10m => 475m.
    assert_eq!(n.duration_minutes, 475);
    assert_eq!(n.nap_minutes, 0);
    assert_eq!(n.id, "s-a");
    assert_eq!(n.source, "app_a");
    assert_eq!(n.deep_minutes, Some(85));
    assert_eq!(n.rem_minutes, Some(105));
    assert_eq!(n.start_iso, "2026-12-30T16:00:00.000Z");
    assert_eq!(n.end_iso, "2026-12-31T00:05:00.000Z");
}

#[test]
fn partly_overlapping_sessions_count_awake_for_the_uncovered_part_only() {
    // 23:00-07:00 BKK (480m, awake 10m) and 06:00-09:00 BKK (180m, awake 30m).
    // Only two thirds of the second session is new, so it adds 20m of awake time.
    let main = session(
        "s-a",
        "phone",
        "a-1",
        "2026-12-30T16:00:00Z",
        "2026-12-31T00:00:00Z",
        "app_a",
        (10, None, None),
    );
    let tail = session(
        "s-b",
        "phone",
        "b-1",
        "2026-12-30T23:00:00Z",
        "2026-12-31T02:00:00Z",
        "app_b",
        (30, None, None),
    );
    let nights = derive_sleep_nights(&[tail, main]);
    assert_eq!(nights.len(), 1);
    // Union = 600m; awake = 10m + 20m.
    assert_eq!(nights[0].duration_minutes, 570);
}

#[test]
fn absurd_awake_in_one_part_cannot_eat_the_other_parts_sleep() {
    let first = session(
        "s-1",
        "dev",
        "1",
        "2026-12-30T16:00:00Z",
        "2026-12-30T20:00:00Z",
        "manual",
        (0, None, None),
    );
    let second = session(
        "s-2",
        "dev",
        "2",
        "2026-12-30T20:30:00Z",
        "2026-12-30T21:00:00Z",
        "manual",
        (999, None, None),
    );
    let nights = derive_sleep_nights(&[first, second]);
    assert_eq!(nights.len(), 1);
    // The second part is all awake; the first 240m stay.
    assert_eq!(nights[0].duration_minutes, 240);
}

#[test]
fn deleted_sessions_and_excess_awake_are_handled() {
    let mut app_a = session(
        "s-a",
        "phone",
        "a-1",
        "2026-12-30T16:00:00Z",
        "2026-12-31T00:00:00Z",
        "app_a",
        (10, Some(85), Some(105)),
    );
    app_a.deleted_at = Some("2026-12-31T01:00:00Z".to_string());
    let app_b = session(
        "s-b",
        "phone",
        "b-1",
        "2026-12-30T16:10:00Z",
        "2026-12-31T00:05:00Z",
        "app_b",
        (5, Some(70), Some(90)),
    );
    let nights = derive_sleep_nights(&[app_a.clone(), app_b]);
    assert_eq!(nights.len(), 1);
    assert_eq!(nights[0].id, "s-b");
    assert_eq!(nights[0].duration_minutes, 470);

    // Deleting the only session removes the night.
    assert!(derive_sleep_nights(&[app_a]).is_empty());

    // Awake minutes > union clamps asleep to 0.
    let restless = session(
        "s-r",
        "phone",
        "r-1",
        "2026-12-31T01:00:00Z",
        "2026-12-31T01:30:00Z",
        "manual",
        (99, None, None),
    );
    let nights = derive_sleep_nights(&[restless]);
    assert_eq!(nights.len(), 1);
    assert_eq!(nights[0].duration_minutes, 0);
}

#[test]
fn gap_boundary_exactly_2h_merges_and_2h_plus_1s_splits() {
    let base = session(
        "s-1",
        "dev",
        "1",
        "2026-12-30T01:00:00Z",
        "2026-12-30T02:00:00Z",
        "manual",
        (0, None, None),
    );
    let at_2h = session(
        "s-2",
        "dev",
        "2",
        "2026-12-30T04:00:00Z",
        "2026-12-30T05:00:00Z",
        "manual",
        (0, None, None),
    );
    let merged = derive_sleep_nights(&[base.clone(), at_2h]);
    assert_eq!(merged.len(), 1);
    assert_eq!(merged[0].nap_minutes, 0);
    assert_eq!(merged[0].duration_minutes, 120);

    let past_2h = session(
        "s-3",
        "dev",
        "3",
        "2026-12-30T04:00:01Z",
        "2026-12-30T05:00:01Z",
        "manual",
        (0, None, None),
    );
    let split = derive_sleep_nights(&[base, past_2h]);
    assert_eq!(split.len(), 1);
    assert_eq!(split[0].nap_minutes, 60);
    assert_eq!(split[0].duration_minutes, 120);
}
