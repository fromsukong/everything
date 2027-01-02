use chrono::NaiveDate;
use everything_domain::{
    CareerPay, CareerRoleInput, build_career_view, change_percent, days_to_months, period_months,
    union_months,
};

fn d(s: &str) -> NaiveDate {
    NaiveDate::parse_from_str(s, "%Y-%m-%d").unwrap_or(NaiveDate::MIN)
}

fn pay(id: &str, effective_date: &str, monthly_satang: i64) -> CareerPay {
    CareerPay {
        id: id.to_string(),
        effective_date: effective_date.to_string(),
        monthly_satang,
        bonus_satang: None,
        note: None,
    }
}

fn role(
    id: &str,
    company: &str,
    title: &str,
    start_date: &str,
    end_date: Option<&str>,
    pay: Vec<CareerPay>,
) -> CareerRoleInput {
    CareerRoleInput {
        id: id.to_string(),
        company: company.to_string(),
        title: title.to_string(),
        start_date: start_date.to_string(),
        end_date: end_date.map(str::to_string),
        notes: None,
        pay,
    }
}

#[test]
fn days_and_period_months_boundaries() {
    assert_eq!(days_to_months(0), 0);
    assert_eq!(days_to_months(-5), 0);
    assert_eq!(days_to_months(15), 0);
    assert_eq!(days_to_months(16), 1);
    assert_eq!(days_to_months(28), 1);
    assert_eq!(days_to_months(31), 1);
    assert_eq!(days_to_months(365), 12);
    assert_eq!(days_to_months(366), 12);
    assert_eq!(days_to_months(3652), 120);

    let today = d("2026-06-30");
    assert_eq!(period_months("2025-07-01", None, today), 12);
    assert_eq!(period_months("2024-01-01", Some("2024-12-31"), today), 12);
    assert_eq!(period_months("2027-01-01", None, today), 0);
    assert_eq!(period_months("2024-06-01", Some("2024-05-01"), today), 0);
    assert_eq!(period_months("invalid", None, today), 0);
}

#[test]
fn union_months_counts_overlaps_once() {
    let today = d("2025-12-31");
    // Two overlapping 6-month periods -> 9 months total (Jan..Sep 2024).
    let overlapping = vec![
        ("2024-01-01".to_string(), Some("2024-06-30".to_string())),
        ("2024-04-01".to_string(), Some("2024-09-30".to_string())),
    ];
    assert_eq!(union_months(&overlapping, today), 9);

    // Role fully contained inside another role.
    let contained = vec![
        ("2024-01-01".to_string(), Some("2024-12-31".to_string())),
        ("2024-05-01".to_string(), Some("2024-08-31".to_string())),
    ];
    assert_eq!(union_months(&contained, today), 12);

    // Disjoint periods with a 3-month gap (3 + 3 = 6).
    let disjoint = vec![
        ("2024-01-01".to_string(), Some("2024-03-31".to_string())),
        ("2024-07-01".to_string(), Some("2024-09-30".to_string())),
    ];
    assert_eq!(union_months(&disjoint, today), 6);

    // Adjacent periods and an open role running to `today`.
    let adjacent_and_open = vec![
        ("2024-01-01".to_string(), Some("2024-12-31".to_string())),
        ("2025-01-01".to_string(), None),
    ];
    assert_eq!(union_months(&adjacent_and_open, today), 24);

    // Empty and future-only periods.
    assert_eq!(union_months(&[], today), 0);
    let future = vec![("2026-01-01".to_string(), None)];
    assert_eq!(union_months(&future, today), 0);
}

#[test]
fn change_percent_integer_rounding() {
    assert_eq!(change_percent(Some(6_000_000), Some(3_000_000)), Some(100));
    assert_eq!(change_percent(Some(5_000_000), Some(4_000_000)), Some(25));
    assert_eq!(change_percent(Some(5_000_000), Some(5_000_000)), Some(0));
    assert_eq!(change_percent(Some(4_000_000), Some(5_000_000)), Some(-20));
    assert_eq!(change_percent(Some(5_000_000), Some(3_000_000)), Some(67));
    assert_eq!(change_percent(Some(3_000_000), Some(6_000_000)), Some(-50));
    assert_eq!(change_percent(Some(1_000_000), Some(3_000_000)), Some(-67));
    assert_eq!(change_percent(None, Some(3_000_000)), None);
    assert_eq!(change_percent(Some(3_000_000), None), None);
    assert_eq!(change_percent(Some(3_000_000), Some(0)), None);
    assert_eq!(change_percent(Some(3_000_000), Some(-100)), None);
}

#[test]
fn build_view_sorts_and_excludes_future_and_closed_for_current_pay() {
    let today = d("2026-06-30");
    let view = build_career_view(
        vec![
            role(
                "r-old",
                "Paperkite Co",
                "Junior Builder",
                "2023-01-01",
                Some("2024-06-30"),
                vec![
                    pay("p-old-2", "2024-01-01", 3_800_000),
                    pay("p-old-1", "2023-01-01", 3_000_000),
                ],
            ),
            role(
                "r-cur",
                "Northstar Labs",
                "Builder",
                "2024-04-01",
                None,
                vec![
                    pay("p-future", "2026-09-01", 9_900_000),
                    pay("p-now", "2025-07-01", 5_400_000),
                    pay("p-join", "2024-04-01", 4_500_000),
                ],
            ),
        ],
        today,
    );

    // Roles newest first.
    assert_eq!(view.roles.len(), 2);
    assert_eq!(view.roles[0].id, "r-cur");
    assert_eq!(view.roles[1].id, "r-old");

    // Pay oldest first within each role.
    let cur_pay_ids: Vec<&str> = view.roles[0].pay.iter().map(|p| p.id.as_str()).collect();
    assert_eq!(cur_pay_ids, vec!["p-join", "p-now", "p-future"]);
    let old_pay_ids: Vec<&str> = view.roles[1].pay.iter().map(|p| p.id.as_str()).collect();
    assert_eq!(old_pay_ids, vec!["p-old-1", "p-old-2"]);

    // Future pay ignored for currentMonthlySatang.
    assert_eq!(view.summary.current_monthly_satang, Some(5_400_000));
    assert_eq!(view.summary.first_monthly_satang, Some(3_000_000));
    assert_eq!(view.summary.change_percent, Some(80));
    // Union: 2023-01-01..2026-06-30 = 42 months (3-month overlap counted once).
    assert_eq!(view.summary.total_months, 42);
}

#[test]
fn future_last_day_roles_stay_current_and_periods_stop_at_today() {
    let today = d("2026-06-30");
    // Last day in the future: current role, future pay ignored, months capped at today.
    let view = build_career_view(
        vec![role(
            "r-leaving",
            "Harborline Studio",
            "Platform Engineer",
            "2025-01-01",
            Some("2027-12-08"),
            vec![
                pay("p-join", "2025-01-01", 4_000_000),
                pay("p-raise", "2026-02-01", 5_000_000),
                pay("p-future", "2027-02-01", 6_500_000),
            ],
        )],
        today,
    );
    assert_eq!(view.summary.current_monthly_satang, Some(5_000_000));
    assert_eq!(view.summary.first_monthly_satang, Some(4_000_000));
    assert_eq!(view.summary.change_percent, Some(25));
    assert_eq!(view.roles[0].months, 18);
    assert_eq!(view.summary.total_months, 18);

    // Last day today is still current; last day yesterday is not.
    let boundary = build_career_view(
        vec![
            role(
                "r-last-today",
                "Quill & Co",
                "Designer",
                "2024-01-01",
                Some("2026-06-30"),
                vec![pay("p-today", "2024-01-01", 4_100_000)],
            ),
            role(
                "r-last-yesterday",
                "Cedar Works",
                "Analyst",
                "2023-01-01",
                Some("2026-06-29"),
                vec![pay("p-past", "2026-06-01", 9_900_000)],
            ),
        ],
        today,
    );
    assert_eq!(boundary.summary.current_monthly_satang, Some(4_100_000));

    // Future starts count zero; union also clips future ends at today.
    assert_eq!(period_months("2027-01-01", Some("2027-12-08"), today), 0);
    assert_eq!(period_months("2027-01-01", None, today), 0);
    let periods = vec![
        ("2025-01-01".to_string(), Some("2027-12-08".to_string())),
        ("2025-06-01".to_string(), Some("2027-12-08".to_string())),
        ("2027-01-01".to_string(), Some("2027-12-08".to_string())),
    ];
    assert_eq!(union_months(&periods, today), 18);
}

#[test]
fn closed_only_roles_have_no_current_pay_and_debug_redacts_secrets() {
    let today = d("2026-06-30");
    let view = build_career_view(
        vec![role(
            "r1",
            "Cedar Works",
            "Secret Title",
            "2024-01-01",
            Some("2024-12-31"),
            vec![pay("p1", "2024-01-01", 4_200_000)],
        )],
        today,
    );
    assert_eq!(view.summary.current_monthly_satang, None);
    assert_eq!(view.summary.first_monthly_satang, Some(4_200_000));
    assert_eq!(view.summary.change_percent, None);
    assert_eq!(view.summary.total_months, 12);

    let dbg = format!("{view:?}");
    assert!(!dbg.contains("Cedar Works"));
    assert!(!dbg.contains("Secret Title"));
    assert!(!dbg.contains("4200000"));
}
