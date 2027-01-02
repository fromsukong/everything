use chrono::NaiveDate;
use everything_domain::{
    DayState, HabitDefinition, HabitEvidence, HabitKind, HabitParams, SleepNight, StreakUnit,
    evaluate_habit,
};

type TestResult = Result<(), Box<dyn std::error::Error>>;

fn d(s: &str) -> Result<NaiveDate, chrono::ParseError> {
    NaiveDate::parse_from_str(s, "%Y-%m-%d")
}

fn sleep_night(date: &str, start_iso: &str, duration_minutes: i64, nap_minutes: i64) -> SleepNight {
    SleepNight {
        id: format!("s:{date}"),
        device_id: "phone".into(),
        sleep_date: date.into(),
        start_iso: start_iso.into(),
        end_iso: format!("{date}T07:00:00+07:00"),
        duration_minutes,
        nap_minutes,
        deep_minutes: None,
        rem_minutes: None,
        source: "health_connect".into(),
        updated_at: format!("{date}T07:00:00+07:00"),
    }
}

#[test]
fn nfc_counts_taps_before_creation_and_matches_case_insensitively() -> TestResult {
    let habit = HabitDefinition {
        id: "h-sunscreen".into(),
        name: "Sunscreen".into(),
        kind: HabitKind::Nfc,
        params: HabitParams::Nfc {
            tag_ids: vec!["04A1B2C3".into()],
        },
        per_week: 7,
        created_at: "2027-01-05T08:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_nfc("2027-01-03".into(), "04a1b2c3");
    ev.record_nfc("2027-01-05".into(), "other-tag");

    let prog = evaluate_habit(&habit, d("2027-01-06")?, 5, 35, &ev);
    let states: Vec<(&str, DayState)> = prog
        .days
        .iter()
        .map(|day| (day.date.as_str(), day.state))
        .collect();
    assert_eq!(
        states,
        vec![
            ("2027-01-02", DayState::Before),
            ("2027-01-03", DayState::Done),
            ("2027-01-04", DayState::Before),
            ("2027-01-05", DayState::Missed),
            ("2027-01-06", DayState::Pending),
        ]
    );
    assert_eq!(prog.streak, 0);
    assert_eq!(prog.streak_unit, StreakUnit::Day);
    Ok(())
}

#[test]
fn nfc_without_tag_is_never_done_and_missed_when_past() -> TestResult {
    let habit = HabitDefinition {
        id: "h-empty".into(),
        name: "Repellent".into(),
        kind: HabitKind::Nfc,
        params: HabitParams::Nfc { tag_ids: vec![] },
        per_week: 7,
        created_at: "2027-01-01T08:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_nfc("2027-01-01".into(), "tag-x");
    let prog = evaluate_habit(&habit, d("2027-01-02")?, 2, 14, &ev);
    assert_eq!(prog.days[0].state, DayState::Missed);
    assert_eq!(prog.days[1].state, DayState::Pending);
    Ok(())
}

#[test]
fn workout_counts_before_creation_and_uses_unknown_when_no_phone_data() -> TestResult {
    let habit = HabitDefinition {
        id: "h-workout".into(),
        name: "Workout".into(),
        kind: HabitKind::Workout,
        params: HabitParams::Workout { min_minutes: 20 },
        per_week: 7,
        created_at: "2027-01-04T08:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_workout("2027-01-02".into(), 25 * 60_000);
    ev.record_workout("2027-01-04".into(), 10 * 60_000);
    ev.record_workout("2027-01-04".into(), 10 * 60_000);
    ev.phone_data_days.insert("2027-01-06".into());

    let prog = evaluate_habit(&habit, d("2027-01-07")?, 6, 35, &ev);
    let states: Vec<DayState> = prog.days.iter().map(|day| day.state).collect();
    assert_eq!(
        states,
        vec![
            DayState::Done,
            DayState::Before,
            DayState::Done,
            DayState::Unknown,
            DayState::Missed,
            DayState::Pending,
        ]
    );
    assert_eq!(prog.streak, 0);
    Ok(())
}

#[test]
fn daily_streak_skips_unknown_days_and_counts_from_yesterday_when_today_pending() -> TestResult {
    let habit = HabitDefinition {
        id: "h-steps".into(),
        name: "Walk".into(),
        kind: HabitKind::Steps,
        params: HabitParams::Steps { min_steps: 6000 },
        per_week: 7,
        created_at: "2027-01-01T00:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_steps("2027-01-01".into(), 6500);
    ev.record_steps("2027-01-03".into(), 7000);
    ev.record_steps("2027-01-04".into(), 8000);

    let prog = evaluate_habit(&habit, d("2027-01-05")?, 5, 35, &ev);
    assert_eq!(prog.today, DayState::Pending);
    assert_eq!(prog.streak, 3);
    assert_eq!(prog.streak_unit, StreakUnit::Day);
    assert_eq!(prog.week_done, 1);
    assert_eq!(prog.days[1].state, DayState::Unknown);

    ev.record_steps("2027-01-05".into(), 6000);
    let prog2 = evaluate_habit(&habit, d("2027-01-05")?, 5, 35, &ev);
    assert_eq!(prog2.today, DayState::Done);
    assert_eq!(prog2.streak, 4);
    assert_eq!(prog2.week_done, 2);
    Ok(())
}

#[test]
fn sleep_and_steps_do_not_count_before_creation() -> TestResult {
    let sleep_h = HabitDefinition {
        id: "h-sleep".into(),
        name: "Sleep".into(),
        kind: HabitKind::Sleep,
        params: HabitParams::Sleep {
            min_hours: 7.0,
            bed_before: None,
        },
        per_week: 7,
        created_at: "2027-01-03T08:00:00+07:00".into(),
    };
    let steps_h = HabitDefinition {
        id: "h-steps".into(),
        name: "Steps".into(),
        kind: HabitKind::Steps,
        params: HabitParams::Steps { min_steps: 5000 },
        per_week: 7,
        created_at: "2027-01-03T08:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_sleep(sleep_night(
        "2027-01-02",
        "2027-01-01T23:00:00+07:00",
        480,
        0,
    ));
    ev.record_steps("2027-01-02".into(), 9000);

    assert_eq!(
        evaluate_habit(&sleep_h, d("2027-01-03")?, 2, 14, &ev).days[0].state,
        DayState::Before
    );
    assert_eq!(
        evaluate_habit(&steps_h, d("2027-01-03")?, 2, 14, &ev).days[0].state,
        DayState::Before
    );
    Ok(())
}

#[test]
fn sleep_bed_before_handles_midnight_crossing_and_excludes_naps() -> TestResult {
    let habit = HabitDefinition {
        id: "h-sleep".into(),
        name: "Early sleep".into(),
        kind: HabitKind::Sleep,
        params: HabitParams::Sleep {
            min_hours: 7.0,
            bed_before: Some("00:30".into()),
        },
        per_week: 7,
        created_at: "2027-01-01T00:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_sleep(sleep_night(
        "2027-01-01",
        "2026-12-31T23:45:00+07:00",
        435,
        0,
    ));
    ev.record_sleep(sleep_night(
        "2027-01-02",
        "2027-01-02T00:30:00+07:00",
        420,
        0,
    ));
    ev.record_sleep(sleep_night(
        "2027-01-03",
        "2027-01-03T00:31:00+07:00",
        450,
        0,
    ));
    ev.record_sleep(sleep_night(
        "2027-01-04",
        "2027-01-03T23:00:00+07:00",
        480,
        120,
    ));

    let prog = evaluate_habit(&habit, d("2027-01-06")?, 6, 35, &ev);
    let states: Vec<DayState> = prog.days.iter().map(|day| day.state).collect();
    assert_eq!(
        states,
        vec![
            DayState::Done,
            DayState::Done,
            DayState::Missed,
            DayState::Missed,
            DayState::Unknown,
            DayState::Pending,
        ]
    );

    let strict = HabitDefinition {
        params: HabitParams::Sleep {
            min_hours: 6.0,
            bed_before: Some("23:30".into()),
        },
        ..habit
    };
    let mut ev2 = HabitEvidence::default();
    ev2.record_sleep(sleep_night(
        "2027-01-02",
        "2027-01-02T00:15:00+07:00",
        420,
        0,
    ));
    assert_eq!(
        evaluate_habit(&strict, d("2027-01-03")?, 2, 14, &ev2).days[0].state,
        DayState::Missed
    );
    Ok(())
}

#[test]
fn weekly_streak_uses_iso_weeks_and_counts_current_week_only_once_met() -> TestResult {
    let habit = HabitDefinition {
        id: "h-wk".into(),
        name: "Workout".into(),
        kind: HabitKind::Workout,
        params: HabitParams::Workout { min_minutes: 30 },
        per_week: 3,
        created_at: "2026-12-01T00:00:00+07:00".into(),
    };
    let mut ev = HabitEvidence::default();
    ev.record_workout("2026-12-14".into(), 30 * 60_000);
    ev.record_workout("2026-12-16".into(), 30 * 60_000);
    ev.record_workout("2026-12-21".into(), 30 * 60_000);
    ev.record_workout("2026-12-23".into(), 30 * 60_000);
    ev.record_workout("2026-12-27".into(), 30 * 60_000);
    ev.record_workout("2026-12-28".into(), 30 * 60_000);
    ev.record_workout("2026-12-30".into(), 30 * 60_000);
    ev.record_workout("2027-01-01".into(), 30 * 60_000);
    ev.record_workout("2027-01-04".into(), 30 * 60_000);
    ev.record_workout("2027-01-05".into(), 30 * 60_000);

    let prog = evaluate_habit(&habit, d("2027-01-06")?, 35, 84, &ev);
    assert_eq!(prog.streak_unit, StreakUnit::Week);
    assert_eq!(prog.week_done, 2);
    assert_eq!(prog.streak, 2);

    ev.record_workout("2027-01-06".into(), 30 * 60_000);
    let prog2 = evaluate_habit(&habit, d("2027-01-06")?, 35, 84, &ev);
    assert_eq!(prog2.week_done, 3);
    assert_eq!(prog2.streak, 3);
    Ok(())
}
