use chrono::NaiveDate;
use everything_domain::{
    BodyMetric, Contact, DayState, GoalMetricValue, GoalPace, GoalStep, HabitKind, HabitParams,
    HabitProgress, LedgerContext, LedgerInputTx, MoneyOwe, MoneySavedSummary, OweKind, StreakUnit,
    TxOverride, TxTreatment, compute_money_saved_since, evaluate_habit_goal, evaluate_save_goal,
    evaluate_spend_goal, evaluate_steps_goal, evaluate_weight_goal,
};
use std::collections::{HashMap, HashSet};

fn d(s: &str) -> NaiveDate {
    NaiveDate::parse_from_str(s, "%Y-%m-%d").unwrap_or(NaiveDate::MIN)
}

fn weight(id: &str, kg: f64, measured_at: &str) -> BodyMetric {
    BodyMetric {
        id: id.into(),
        device_id: "scale".into(),
        metric: "weight_kg".into(),
        value_num: kg,
        unit: "kg".into(),
        measured_at: measured_at.into(),
        source: "manual".into(),
    }
}

fn tx(id: &str, occurred_at: &str, amount: i64, name: &str, kind: &str) -> LedgerInputTx {
    LedgerInputTx {
        id: id.into(),
        occurred_at: occurred_at.into(),
        amount_satang: amount,
        account_tail: "1234".into(),
        name: name.into(),
        note: None,
        kind: kind.into(),
        provisional: false,
        source_package: None,
    }
}

#[test]
fn weight_goal_losing_gaining_tolerance_and_fallback_start() {
    let empty = evaluate_weight_goal(
        &[],
        d("2027-01-01"),
        Some(d("2027-03-01")),
        68.0,
        d("2027-01-15"),
    );
    assert_eq!(empty.pace, GoalPace::NoData);
    assert_eq!(empty.percent, None);

    // Losing: first reading on/after start_date becomes start; earlier reading is ignored.
    let readings = vec![
        weight("w0", 73.0, "2026-12-28T08:00:00+07:00"),
        weight("w1", 72.0, "2027-01-02T08:00:00+07:00"),
        weight("w2", 70.0, "2027-01-16T08:00:00+07:00"),
    ];
    let p = evaluate_weight_goal(
        &readings,
        d("2027-01-01"),
        Some(d("2027-02-01")),
        68.0,
        d("2027-01-16"),
    );
    assert_eq!(p.start, Some(GoalMetricValue::Float(72.0)));
    assert_eq!(p.current, Some(GoalMetricValue::Float(70.0)));
    assert_eq!(p.target, Some(GoalMetricValue::Float(68.0)));
    assert_eq!(p.percent, Some(50));
    assert_eq!(p.pace, GoalPace::OnTrack);

    // Fallback: no reading on/after start_date => latest reading before it.
    let p_fallback = evaluate_weight_goal(
        &readings,
        d("2027-01-20"),
        Some(d("2027-02-20")),
        68.0,
        d("2027-01-20"),
    );
    assert_eq!(p_fallback.start, Some(GoalMetricValue::Float(70.0)));
    assert_eq!(p_fallback.current, Some(GoalMetricValue::Float(70.0)));
    assert_eq!(p_fallback.percent, Some(0));

    // Within 0.3 kg tolerance when losing.
    let readings_tol = vec![
        weight("w1", 72.0, "2027-01-01T08:00:00+07:00"),
        weight("w2", 70.25, "2027-01-16T08:00:00+07:00"),
    ];
    let p_tol = evaluate_weight_goal(
        &readings_tol,
        d("2027-01-01"),
        Some(d("2027-01-31")),
        68.0,
        d("2027-01-16"),
    );
    assert_eq!(p_tol.pace, GoalPace::OnTrack);

    let readings_behind = vec![
        weight("w1", 72.0, "2027-01-01T08:00:00+07:00"),
        weight("w2", 70.5, "2027-01-16T08:00:00+07:00"),
    ];
    let p_behind = evaluate_weight_goal(
        &readings_behind,
        d("2027-01-01"),
        Some(d("2027-01-31")),
        68.0,
        d("2027-01-16"),
    );
    assert_eq!(p_behind.pace, GoalPace::Behind);

    // Gaining weight and reaching target.
    let gain = vec![
        weight("w1", 60.0, "2027-01-01T08:00:00+07:00"),
        weight("w2", 62.5, "2027-01-16T08:00:00+07:00"),
    ];
    let p_gain = evaluate_weight_goal(&gain, d("2027-01-01"), None, 65.0, d("2027-01-16"));
    assert_eq!(p_gain.percent, Some(50));
    assert_eq!(p_gain.pace, GoalPace::OnTrack);

    let reached = vec![
        weight("w1", 72.0, "2027-01-01T08:00:00+07:00"),
        weight("w2", 67.5, "2027-01-10T08:00:00+07:00"),
    ];
    let p_done = evaluate_weight_goal(&reached, d("2027-01-01"), None, 68.0, d("2027-01-10"));
    assert_eq!(p_done.percent, Some(100));
    assert_eq!(p_done.pace, GoalPace::OnTrack);
}

#[test]
fn save_goal_reuses_ledger_owes_overrides_and_excludes_own_transfers() {
    let active_projects = HashSet::new();
    let budgets = HashMap::new();
    let rules = HashMap::new();
    let mut overrides = HashMap::new();
    overrides.insert(
        "t-override".into(),
        TxOverride {
            tx_id: "t-override".into(),
            space: None,
            treatment: Some(TxTreatment::NotSpending),
        },
    );
    let cutoffs = HashMap::new();
    let contacts = vec![Contact {
        id: "c1".into(),
        name: "Friend A".into(),
        note: None,
    }];
    let owes = vec![
        MoneyOwe {
            id: "o1".into(),
            contact_id: "c1".into(),
            kind: OweKind::TheyOwe,
            amount_satang: 30_000,
            tx_id: Some("t-spend".into()),
            space: None,
            occurred_on: "2027-01-05".into(),
            note: None,
        },
        MoneyOwe {
            id: "o2".into(),
            contact_id: "c1".into(),
            kind: OweKind::IOwe,
            amount_satang: 20_000,
            tx_id: None,
            space: Some("personal".into()),
            occurred_on: "2027-01-06".into(),
            note: None,
        },
    ];
    let ctx = LedgerContext {
        month: "2027-01",
        space: "all",
        statement_through: Some("2027-01-10"),
        statement_cutoffs: &cutoffs,
        active_projects: &active_projects,
        budgets: &budgets,
        rules: &rules,
        overrides: &overrides,
        contacts: &contacts,
        owes: &owes,
    };

    let txs = vec![
        tx(
            "t-old",
            "2026-12-31T10:00:00+07:00",
            500_000,
            "Employer",
            "income",
        ),
        tx(
            "t-inc",
            "2027-01-02T09:00:00+07:00",
            200_000,
            "Employer",
            "income",
        ),
        tx(
            "t-spend",
            "2027-01-05T12:00:00+07:00",
            -50_000,
            "Cafe",
            "card",
        ),
        tx(
            "t-own",
            "2027-01-05T13:00:00+07:00",
            -100_000,
            "Own",
            "own_out",
        ),
        tx(
            "t-override",
            "2027-01-06T12:00:00+07:00",
            -40_000,
            "Reimbursed",
            "other_out",
        ),
        tx(
            "t-debt",
            "2027-01-07T12:00:00+07:00",
            -30_000,
            "KBank Card",
            "other_out",
        ),
    ];
    // Expected: 2000 - 200 (own spend) - 300 (debt) - 200 (unlinked i_owe) = 1300.00 (130_000 satang)
    let saved = compute_money_saved_since(&ctx, txs, "2027-01-01");
    assert!(saved.has_tx);
    assert_eq!(saved.kept_satang, 130_000);
    assert_eq!(saved.statement_through.as_deref(), Some("2027-01-10"));

    let p = evaluate_save_goal(
        &saved,
        d("2027-01-01"),
        Some(d("2027-01-31")),
        260_000,
        d("2027-01-16"),
    );
    assert_eq!(p.current, Some(GoalMetricValue::Int(130_000)));
    assert_eq!(p.percent, Some(50));
    assert_eq!(p.pace, GoalPace::OnTrack);
    assert_eq!(p.as_of.as_deref(), Some("2027-01-10"));

    let neg = MoneySavedSummary {
        kept_satang: -50_000,
        has_tx: true,
        statement_through: None,
    };
    let p_neg = evaluate_save_goal(&neg, d("2027-01-01"), None, 100_000, d("2027-01-10"));
    assert_eq!(p_neg.current, Some(GoalMetricValue::Int(-50_000)));
    assert_eq!(p_neg.percent, Some(0));
    assert_eq!(p_neg.pace, GoalPace::Behind);

    let none = MoneySavedSummary {
        kept_satang: 0,
        has_tx: false,
        statement_through: None,
    };
    assert_eq!(
        evaluate_save_goal(&none, d("2027-01-01"), None, 100_000, d("2027-01-10")).pace,
        GoalPace::NoData
    );
}

#[test]
fn spend_habit_and_steps_goals() {
    let on = evaluate_spend_goal(
        400_000,
        1_000_000,
        Some("2027-01-14".into()),
        d("2027-01-15"),
    );
    assert_eq!(on.percent, Some(40));
    assert_eq!(on.pace, GoalPace::OnTrack);
    assert_eq!(on.as_of.as_deref(), Some("2027-01-14"));

    let behind = evaluate_spend_goal(600_000, 1_000_000, None, d("2027-01-15"));
    assert_eq!(behind.pace, GoalPace::Behind);

    let over = evaluate_spend_goal(1_200_000, 1_000_000, None, d("2027-01-15"));
    assert_eq!(over.percent, Some(100));
    assert_eq!(over.pace, GoalPace::Over);

    // Habit: Sunday (0 days after today). Done today => 0 open days. 2/3 => behind.
    let sunday = d("2027-01-10");
    let hp_sunday_done = HabitProgress {
        id: "h1".into(),
        name: "Guitar".into(),
        kind: HabitKind::Nfc,
        params: HabitParams::Nfc { tag_ids: vec![] },
        per_week: 3,
        today: DayState::Done,
        week_done: 2,
        streak: 1,
        streak_unit: StreakUnit::Week,
        days: vec![],
    };
    let hg = evaluate_habit_goal(Some(&hp_sunday_done), sunday);
    assert_eq!(hg.percent, Some(67));
    assert_eq!(hg.pace, GoalPace::Behind);
    assert_eq!(hg.week_done, Some(2));
    assert_eq!(hg.per_week, Some(3));
    assert_eq!(hg.streak, Some(1));
    assert_eq!(hg.streak_unit, Some(StreakUnit::Week));

    // Habit: Sunday, today pending => 1 open day. 2 + 1 >= 3 => on_track.
    let mut hp_sunday_pending = hp_sunday_done.clone();
    hp_sunday_pending.today = DayState::Pending;
    assert_eq!(
        evaluate_habit_goal(Some(&hp_sunday_pending), sunday).pace,
        GoalPace::OnTrack
    );
    assert_eq!(evaluate_habit_goal(None, sunday).pace, GoalPace::NoData);

    // Steps
    assert_eq!(
        evaluate_steps_goal(&[], d("2027-01-01"), None, d("2027-01-10")).pace,
        GoalPace::NoData
    );
    let steps = vec![
        GoalStep {
            id: "s1".into(),
            title: "One".into(),
            done: true,
            due_date: None,
        },
        GoalStep {
            id: "s2".into(),
            title: "Two".into(),
            done: false,
            due_date: None,
        },
    ];
    let sp = evaluate_steps_goal(
        &steps,
        d("2027-01-01"),
        Some(d("2027-01-31")),
        d("2027-01-10"),
    );
    assert_eq!(sp.percent, Some(50));
    assert_eq!(sp.pace, GoalPace::OnTrack);
}

fn step(id: &str, done: bool, due_date: Option<&str>) -> GoalStep {
    GoalStep {
        id: id.into(),
        title: format!("Step {id}"),
        done,
        due_date: due_date.map(str::to_string),
    }
}

#[test]
fn goal_step_due_date_serde_omits_none_and_accepts_legacy_json() {
    let without = step("s1", false, None);
    let encoded = serde_json::to_value(&without).unwrap_or_default();
    assert!(encoded.get("dueDate").is_none());

    let with = step("s2", false, Some("2027-05-01"));
    let encoded_with = serde_json::to_value(&with).unwrap_or_default();
    assert_eq!(encoded_with["dueDate"], "2027-05-01");

    let legacy: Result<GoalStep, _> =
        serde_json::from_str(r#"{"id":"s3","title":"Old","done":true}"#);
    assert_eq!(legacy.ok().and_then(|s| s.due_date), None);
}

#[test]
fn steps_goal_pace_precedence_and_due_date_rules() {
    let start = d("2027-01-01");
    let today = d("2027-01-20");

    // 1. All done -> on_track even when target date passed and old due dates are in the past.
    let all_done = vec![step("s1", true, Some("2027-01-05"))];
    assert_eq!(
        evaluate_steps_goal(&all_done, start, Some(d("2027-01-10")), today).pace,
        GoalPace::OnTrack
    );

    // 2. Target date passed -> behind even when all undone steps have future due dates.
    let future_dated = vec![step("s1", false, Some("2027-01-25"))];
    assert_eq!(
        evaluate_steps_goal(&future_dated, start, Some(d("2027-01-19")), today).pace,
        GoalPace::Behind
    );

    // Target date == today has NOT passed yet; all undone steps dated today -> on_track.
    let due_today = vec![step("s1", false, Some("2027-01-20"))];
    assert_eq!(
        evaluate_steps_goal(&due_today, start, Some(today), today).pace,
        GoalPace::OnTrack
    );

    // 3. Any undone step with dueDate < today -> behind (even if a done step is old or another is future).
    let one_overdue = vec![
        step("s1", true, Some("2027-01-02")),
        step("s2", false, Some("2027-01-19")),
        step("s3", false, Some("2027-02-01")),
    ];
    assert_eq!(
        evaluate_steps_goal(&one_overdue, start, Some(d("2027-03-01")), today).pace,
        GoalPace::Behind
    );

    // Completed step with past dueDate is NOT overdue.
    let done_past = vec![
        step("s1", true, Some("2027-01-02")),
        step("s2", false, Some("2027-01-20")),
    ];
    assert_eq!(
        evaluate_steps_goal(&done_past, start, Some(d("2027-01-25")), today).pace,
        GoalPace::OnTrack
    );

    // 4. Every undone step has a dueDate >= today -> on_track even if linear pace would be behind.
    let all_undone_dated = vec![
        step("s1", false, Some("2027-01-20")),
        step("s2", false, Some("2027-01-25")),
    ];
    assert_eq!(
        evaluate_steps_goal(&all_undone_dated, start, Some(d("2027-01-26")), today).pace,
        GoalPace::OnTrack
    );

    // 5. Fallback to linear rule when an undone step lacks a dueDate.
    let mixed_undated = vec![
        step("s1", false, Some("2027-01-25")),
        step("s2", false, None),
    ];
    assert_eq!(
        evaluate_steps_goal(&mixed_undated, start, Some(d("2027-01-26")), today).pace,
        GoalPace::Behind
    );
    // Without targetDate, fallback linear branch is on_track.
    assert_eq!(
        evaluate_steps_goal(&mixed_undated, start, None, today).pace,
        GoalPace::OnTrack
    );
}

#[test]
fn weight_goal_with_one_reading_and_no_deadline_has_no_pace_yet() {
    let one = [weight("w1", 72.0, "2027-01-02T08:00:00+07:00")];
    let p = evaluate_weight_goal(&one, d("2027-01-02"), None, 68.0, d("2027-01-02"));
    assert_eq!(p.pace, GoalPace::NoData);
    assert_eq!(p.percent, Some(0));
}
