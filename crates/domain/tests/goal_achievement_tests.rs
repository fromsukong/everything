use chrono::NaiveDate;
use everything_domain::{
    BodyMetric, CareerRoleInput, GoalPace, GoalStatus, GoalStep, MoneySavedSummary,
    career_goal_achieved, derive_goal_status, evaluate_career_goal, parse_iso_date,
    save_goal_achieved, steps_goal_achieved, weight_goal_achieved,
};

type TestResult<T = ()> = Result<T, String>;

fn d(raw: &str) -> TestResult<NaiveDate> {
    parse_iso_date(raw)
}

fn role(id: &str, end_date: Option<&str>) -> CareerRoleInput {
    CareerRoleInput {
        id: id.to_string(),
        company: "Northstar Labs".to_string(),
        title: "Senior Builder".to_string(),
        start_date: "2025-01-01".to_string(),
        end_date: end_date.map(ToOwned::to_owned),
        notes: None,
        pay: Vec::new(),
    }
}

fn weight(id: &str, kg: f64, measured_at: &str) -> BodyMetric {
    BodyMetric {
        id: id.to_string(),
        device_id: "scale".to_string(),
        metric: "weight_kg".to_string(),
        value_num: kg,
        unit: "kg".to_string(),
        measured_at: measured_at.to_string(),
        source: "manual".to_string(),
    }
}

fn step(id: &str, done: bool) -> GoalStep {
    GoalStep {
        id: id.to_string(),
        title: "Step".to_string(),
        done,
        due_date: None,
    }
}

#[test]
fn career_achievement_role_specific_any_and_window() -> TestResult {
    let today = d("2027-01-20")?;
    let roles = vec![
        role("r-ended", Some("2027-01-10")),
        role("r-current", None),
        role("r-bad", Some("not-a-date")),
        role("r-spaced", Some(" 2027-01-12 ")),
    ];
    let start = d("2027-01-01")?;

    assert!(career_goal_achieved(&roles, None, start, today));
    assert!(career_goal_achieved(&roles, Some("r-ended"), start, today));
    assert!(career_goal_achieved(&roles, Some("r-spaced"), start, today));
    assert!(!career_goal_achieved(
        &roles,
        Some("r-current"),
        start,
        today
    ));
    assert!(!career_goal_achieved(&roles, Some("r-bad"), start, today));
    assert!(!career_goal_achieved(&roles, Some("missing"), start, today));

    // End date must be inside [start_date, today].
    assert!(!career_goal_achieved(
        &roles,
        Some("r-ended"),
        d("2027-01-11")?,
        today
    ));
    assert!(career_goal_achieved(
        &roles,
        Some("r-ended"),
        d("2027-01-10")?,
        today
    ));
    assert!(!career_goal_achieved(
        &roles,
        Some("r-ended"),
        start,
        d("2027-01-09")?
    ));
    assert!(career_goal_achieved(
        &roles,
        Some("r-ended"),
        start,
        d("2027-01-10")?
    ));
    assert!(!career_goal_achieved(&[], None, start, today));

    let only_current = vec![
        role("r-current", None),
        role("r-future", Some("2027-02-01")),
    ];
    assert!(!career_goal_achieved(&only_current, None, start, today));
    Ok(())
}

#[test]
fn career_progress_has_null_metrics_and_pace_rules() -> TestResult {
    let today = d("2027-01-20")?;
    let passed = Some(d("2027-01-19")?);
    let ahead = Some(d("2027-01-21")?);
    let equal = Some(today);

    let achieved = evaluate_career_goal(true, passed, today);
    assert_eq!(achieved.pace, GoalPace::NoData);
    for progress in [
        achieved,
        evaluate_career_goal(false, passed, today),
        evaluate_career_goal(false, equal, today),
        evaluate_career_goal(false, ahead, today),
        evaluate_career_goal(false, None, today),
    ] {
        assert_eq!(progress.percent, None);
        assert_eq!(progress.current, None);
        assert_eq!(progress.target, None);
        assert_eq!(progress.start, None);
        assert_eq!(progress.as_of, None);
        assert_eq!(progress.week_done, None);
        assert_eq!(progress.per_week, None);
        assert_eq!(progress.streak, None);
        assert_eq!(progress.streak_unit, None);
    }
    assert_eq!(
        evaluate_career_goal(false, passed, today).pace,
        GoalPace::Behind
    );
    assert_eq!(
        evaluate_career_goal(false, equal, today).pace,
        GoalPace::NoData
    );
    assert_eq!(
        evaluate_career_goal(false, ahead, today).pace,
        GoalPace::NoData
    );
    assert_eq!(
        evaluate_career_goal(false, None, today).pace,
        GoalPace::NoData
    );
    Ok(())
}

#[test]
fn derived_status_respects_stored_dropped_and_done() {
    assert_eq!(
        derive_goal_status(GoalStatus::Dropped, true),
        GoalStatus::Dropped
    );
    assert_eq!(
        derive_goal_status(GoalStatus::Dropped, false),
        GoalStatus::Dropped
    );
    assert_eq!(
        derive_goal_status(GoalStatus::Done, false),
        GoalStatus::Done
    );
    assert_eq!(
        derive_goal_status(GoalStatus::Active, true),
        GoalStatus::Done
    );
    assert_eq!(
        derive_goal_status(GoalStatus::Active, false),
        GoalStatus::Active
    );
}

#[test]
fn weight_achievement_follows_goal_direction() -> TestResult {
    let start = d("2027-01-01")?;
    // A reading before the start date is ignored for the starting value.
    let down = vec![
        weight("before", 95.0, "2026-12-31T08:00:00+07:00"),
        weight("start", 80.0, "2027-01-01T08:00:00+07:00"),
        weight("mid", 74.0, "2027-01-05T08:00:00+07:00"),
        weight("current", 70.0, "2027-01-10T08:00:00+07:00"),
    ];
    assert!(weight_goal_achieved(&down, start, 70.0));
    assert!(!weight_goal_achieved(&down, start, 69.0));
    assert!(weight_goal_achieved(&down, start, 75.0));

    let up = vec![
        weight("start", 60.0, "2027-01-01T08:00:00+07:00"),
        weight("current", 72.0, "2027-01-10T08:00:00+07:00"),
    ];
    assert!(weight_goal_achieved(&up, start, 72.0));
    assert!(weight_goal_achieved(&up, start, 70.0));
    assert!(!weight_goal_achieved(&up, start, 75.0));

    // Non-weight metrics and non-finite values do not create readings.
    let ignored = vec![
        BodyMetric {
            metric: "steps".to_string(),
            ..weight("steps", 99.0, "2027-01-02T08:00:00+07:00")
        },
        weight("bad", f64::NAN, "2027-01-03T08:00:00+07:00"),
    ];
    assert!(!weight_goal_achieved(&ignored, start, 10.0));
    assert!(!weight_goal_achieved(&[], start, 70.0));

    // BKK day bucketing: 2027-01-01T01:00+07 is still the prior UTC day.
    let tz_edge = vec![
        weight("start", 80.0, "2026-12-31T18:00:00Z"),
        weight("current", 70.0, "2027-01-10T08:00:00+07:00"),
    ];
    assert!(weight_goal_achieved(&tz_edge, start, 70.0));
    Ok(())
}

#[test]
fn save_steps_and_career_debug_redaction() -> TestResult {
    let saved = |kept_satang, has_tx| MoneySavedSummary {
        kept_satang,
        has_tx,
        statement_through: None,
    };
    assert!(save_goal_achieved(&saved(10_000, true), 10_000));
    assert!(!save_goal_achieved(&saved(9_999, true), 10_000));
    assert!(!save_goal_achieved(&saved(999_999, false), 10_000));

    assert!(!steps_goal_achieved(&[]));
    assert!(!steps_goal_achieved(&[step("s1", true), step("s2", false)]));
    assert!(!steps_goal_achieved(&[step("s1", false)]));
    assert!(steps_goal_achieved(&[step("s1", true), step("s2", true)]));

    let hidden = role("r", Some("2027-01-10"));
    let rendered = format!("{hidden:?}");
    assert!(rendered.contains("<redacted>"));
    assert!(!rendered.contains("Northstar Labs"));
    assert!(!rendered.contains("Senior Builder"));
    Ok(())
}
