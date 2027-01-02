use everything_domain::{
    Contact, KPLUS_PACKAGE, LedgerContext, LedgerInputTx, MoneyOwe, OweKind, OweValidationError,
    TxOverride, TxTreatment, compute_contact_balances, compute_money_month, drop_alerts_with_remap,
    effective_tx_amount, validate_owe_against_tx,
};
use std::collections::{HashMap, HashSet};

fn contact(id: &str, name: &str) -> Contact {
    Contact {
        id: id.into(),
        name: name.into(),
        note: None,
    }
}

fn owe(
    id: &str,
    contact_id: &str,
    kind: OweKind,
    amount_satang: i64,
    tx_id: Option<&str>,
    occurred_on: &str,
    space: Option<&str>,
) -> MoneyOwe {
    MoneyOwe {
        id: id.into(),
        contact_id: contact_id.into(),
        kind,
        amount_satang,
        tx_id: tx_id.map(str::to_string),
        occurred_on: occurred_on.into(),
        note: None,
        space: space.map(str::to_string),
    }
}

fn tx(
    id: &str,
    occurred_at: &str,
    amount_satang: i64,
    tail: &str,
    name: &str,
    kind: &str,
    provisional: bool,
) -> LedgerInputTx {
    LedgerInputTx {
        id: id.into(),
        occurred_at: occurred_at.into(),
        amount_satang,
        account_tail: tail.into(),
        name: name.into(),
        note: None,
        kind: kind.into(),
        provisional,
        source_package: provisional.then(|| KPLUS_PACKAGE.to_string()),
    }
}

#[test]
fn balance_formula_and_all_time_totals() {
    let contacts = vec![contact("c1", "Brother"), contact("c2", "Friend")];
    let owes = vec![
        owe(
            "o1",
            "c1",
            OweKind::TheyOwe,
            10_000,
            None,
            "2026-12-01",
            None,
        ),
        owe(
            "o2",
            "c1",
            OweKind::TheyPaid,
            4_000,
            None,
            "2026-12-02",
            None,
        ),
        owe("o3", "c2", OweKind::IOwe, 8_000, None, "2026-12-03", None),
        owe("o4", "c2", OweKind::IPaid, 3_000, None, "2026-12-04", None),
        owe(
            "o5",
            "deleted",
            OweKind::TheyOwe,
            99_999,
            None,
            "2026-12-05",
            None,
        ),
    ];
    let (views, owed_to_me, i_owe) = compute_contact_balances(&contacts, &owes);
    assert_eq!(views[0].balance_satang, 6_000);
    assert_eq!(views[1].balance_satang, -5_000);
    assert_eq!(owed_to_me, 6_000);
    assert_eq!(i_owe, 5_000);
}

#[test]
fn validates_direction_sum_mixing_and_idempotent_replace() {
    let share = owe(
        "o1",
        "c1",
        OweKind::TheyOwe,
        6_000,
        Some("tx-1"),
        "2027-01-02",
        None,
    );
    let paid = owe(
        "o2",
        "c1",
        OweKind::IPaid,
        4_000,
        Some("tx-1"),
        "2027-01-02",
        None,
    );

    // Zero or negative rejected
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 0, -12_000, &[], "o1"),
        Err(OweValidationError::InvalidAmount)
    );
    // i_owe forbidden on any tx
    assert_eq!(
        validate_owe_against_tx(OweKind::IOwe, 1_000, -12_000, &[], "o1"),
        Err(OweValidationError::TxForbidden)
    );
    // Direction checks
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 1_000, 12_000, &[], "o1"),
        Err(OweValidationError::WrongDirection)
    );
    assert_eq!(
        validate_owe_against_tx(OweKind::IPaid, 1_000, 12_000, &[], "o1"),
        Err(OweValidationError::WrongDirection)
    );
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyPaid, 1_000, -12_000, &[], "o1"),
        Err(OweValidationError::WrongDirection)
    );
    // Multiple shares allowed up to full amount
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 6_000, -12_000, &[&share], "o2"),
        Ok(())
    );
    // Exceeds amount rejected
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 6_001, -12_000, &[&share], "o2"),
        Err(OweValidationError::ExceedsTxAmount)
    );
    // Replacing same id ignores its previous amount
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 12_000, -12_000, &[&share], "o1"),
        Ok(())
    );
    // Mixing share and repayment rejected
    assert_eq!(
        validate_owe_against_tx(OweKind::IPaid, 1_000, -12_000, &[&share], "o3"),
        Err(OweValidationError::MixedKinds)
    );
    assert_eq!(
        validate_owe_against_tx(OweKind::TheyOwe, 1_000, -12_000, &[&paid], "o3"),
        Err(OweValidationError::MixedKinds)
    );
}

#[test]
fn effective_tx_amount_handles_shares_and_repayments() {
    let s1 = owe(
        "o1",
        "c1",
        OweKind::TheyOwe,
        4_000,
        Some("tx-out"),
        "2027-01-02",
        None,
    );
    let s2 = owe(
        "o2",
        "c2",
        OweKind::TheyOwe,
        4_000,
        Some("tx-out"),
        "2027-01-02",
        None,
    );
    assert_eq!(effective_tx_amount(-12_000, &[&s1, &s2]), -4_000);

    let full = owe(
        "o3",
        "c1",
        OweKind::TheyOwe,
        12_000,
        Some("tx-out"),
        "2027-01-02",
        None,
    );
    assert_eq!(effective_tx_amount(-12_000, &[&full]), 0);

    let i_paid = owe(
        "o4",
        "c1",
        OweKind::IPaid,
        5_000,
        Some("tx-out"),
        "2027-01-02",
        None,
    );
    assert_eq!(effective_tx_amount(-12_000, &[&i_paid]), -7_000);

    let they_paid = owe(
        "o5",
        "c1",
        OweKind::TheyPaid,
        6_000,
        Some("tx-in"),
        "2027-01-02",
        None,
    );
    assert_eq!(effective_tx_amount(10_000, &[&they_paid]), 4_000);
    assert_eq!(effective_tx_amount(6_000, &[&they_paid]), 0);
}

#[test]
fn month_view_uses_owner_part_applies_i_owe_and_keeps_transfer_detection_on_full_amounts() {
    let contacts = vec![contact("bro", "Brother"), contact("sis", "Sister")];
    let mut active_projects = HashSet::new();
    active_projects.insert("proj-trip".to_string());
    let budgets = HashMap::from([("personal".to_string(), 50_000)]);

    let inputs = vec![
        // 120 baht split half with brother -> owner spending = 60
        tx(
            "tx-lunch",
            "2027-01-05T12:00:00+07:00",
            -12_000,
            "1234",
            "Noodle Shop",
            "payment",
            false,
        ),
        // 90 baht provisional alert split 30 + 30 -> owner provisional spending = 30
        tx(
            "notif:coffee",
            "2027-01-20T09:00:00+07:00",
            -9_000,
            "1234",
            "Coffee Place",
            "other_out",
            true,
        ),
        // 100 baht incoming, brother paid back 60 -> income = 40
        tx(
            "tx-in",
            "2027-01-06T10:00:00+07:00",
            10_000,
            "1234",
            "Brother",
            "transfer_in",
            false,
        ),
        // 80 baht outgoing, paying back 50 I owed sister -> owner spending = 30
        tx(
            "tx-pay-sis",
            "2027-01-07T10:00:00+07:00",
            -8_000,
            "1234",
            "Sister",
            "transfer_out",
            false,
        ),
        // Own transfer pair: full amounts match even though we attach no owes (and check full amt)
        tx(
            "tx-own-out",
            "2027-01-08T10:00:00+07:00",
            -20_000,
            "1234",
            "Transfer",
            "transfer_out",
            false,
        ),
        tx(
            "tx-own-in",
            "2027-01-08T10:01:00+07:00",
            20_000,
            "5678",
            "Deposit",
            "transfer_in",
            false,
        ),
    ];
    let owes = vec![
        owe(
            "o1",
            "bro",
            OweKind::TheyOwe,
            6_000,
            Some("tx-lunch"),
            "2027-01-05",
            None,
        ),
        owe(
            "o2",
            "bro",
            OweKind::TheyOwe,
            3_000,
            Some("notif:coffee"),
            "2027-01-20",
            None,
        ),
        owe(
            "o3",
            "sis",
            OweKind::TheyOwe,
            3_000,
            Some("notif:coffee"),
            "2027-01-20",
            None,
        ),
        owe(
            "o4",
            "bro",
            OweKind::TheyPaid,
            6_000,
            Some("tx-in"),
            "2027-01-06",
            None,
        ),
        owe("o5", "sis", OweKind::IOwe, 5_000, None, "2027-01-03", None),
        owe(
            "o6",
            "sis",
            OweKind::IPaid,
            5_000,
            Some("tx-pay-sis"),
            "2027-01-07",
            None,
        ),
        // i_owe in another space: counted under proj-trip, not personal
        owe(
            "o7",
            "sis",
            OweKind::IOwe,
            10_000,
            None,
            "2027-01-04",
            Some("proj-trip"),
        ),
        // Cash repayment in previous month changes balance only
        owe(
            "o8",
            "bro",
            OweKind::TheyOwe,
            2_000,
            None,
            "2026-12-10",
            None,
        ),
        owe(
            "o9",
            "bro",
            OweKind::TheyPaid,
            1_000,
            None,
            "2026-12-11",
            None,
        ),
    ];

    let cutoffs = HashMap::from([("1234".to_string(), "2027-01-15".to_string())]);
    let view = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "personal",
            statement_through: Some("2027-01-15"),
            statement_cutoffs: &cutoffs,
            active_projects: &active_projects,
            budgets: &budgets,
            rules: &HashMap::new(),
            overrides: &HashMap::new(),
            contacts: &contacts,
            owes: &owes,
        },
        inputs.clone(),
    );

    // Personal spent: 60 (lunch) + 30 (coffee) + 30 (pay-sis) + 50 (i_owe personal) = 170
    assert_eq!(view.spent_satang, 17_000);
    assert_eq!(view.left_satang, Some(33_000));
    assert_eq!(view.provisional_satang, 3_000);
    assert_eq!(view.income_satang, 4_000);
    assert_eq!(view.own_transfer_satang, 20_000);
    assert_eq!(view.history[5].spent_satang, 17_000);

    // All-time, all-contact balances:
    // Brother: +6000 + 3000 - 6000 + 2000 - 1000 = +4000 (owes me 40)
    // Sister: +3000 - 5000 + 5000 - 10000 = -7000 (I owe 70)
    assert_eq!(view.owed_to_me_satang, 4_000);
    assert_eq!(view.i_owe_satang, 7_000);

    // Check per-tx fields
    let lunch = view.transactions.iter().find(|t| t.id == "tx-lunch");
    assert_eq!(lunch.map(|t| t.amount_satang), Some(-12_000));
    assert_eq!(lunch.map(|t| t.my_amount_satang), Some(-6_000));
    assert_eq!(lunch.map(|t| t.owes.len()), Some(1));
    assert_eq!(
        lunch
            .and_then(|t| t.owes.first())
            .map(|o| o.contact_name.as_str()),
        Some("Brother")
    );

    // Payees use owner's part
    let noodle = view.payees.iter().find(|p| p.name == "Noodle Shop");
    assert_eq!(noodle.map(|p| (p.count, p.spent_satang)), Some((1, 6_000)));
    let sis_payee = view.payees.iter().find(|p| p.name == "Sister");
    assert_eq!(sis_payee.map(|p| p.spent_satang), Some(8_000)); // 3_000 tx + 5_000 i_owe

    // Project view includes only proj-trip i_owe
    let proj_view = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "proj-trip",
            statement_through: Some("2027-01-15"),
            statement_cutoffs: &cutoffs,
            active_projects: &active_projects,
            budgets: &budgets,
            rules: &HashMap::new(),
            overrides: &HashMap::new(),
            contacts: &contacts,
            owes: &owes,
        },
        inputs,
    );
    assert_eq!(proj_view.spent_satang, 10_000);
    assert_eq!(proj_view.owed_to_me_satang, 4_000);
    assert_eq!(proj_view.i_owe_satang, 7_000);
}

#[test]
fn owes_and_overrides_follow_dropped_alert_to_statement_row() {
    let contacts = vec![contact("bro", "Brother")];
    let inputs = vec![
        // Before cutoff (< 2027-01-15)
        tx(
            "stmt-old",
            "2027-01-10T10:00:00+07:00",
            -12_000,
            "1234",
            "Shop A",
            "payment",
            false,
        ),
        tx(
            "notif:old",
            "2027-01-10T10:02:00+07:00",
            -12_000,
            "1234",
            "Withdrawal",
            "other_out",
            true,
        ),
        // On cutoff (== 2027-01-15)
        tx(
            "stmt-edge",
            "2027-01-15T14:00:00+07:00",
            -8_000,
            "1234",
            "Shop B",
            "payment",
            false,
        ),
        tx(
            "notif:edge",
            "2027-01-15T14:01:00+07:00",
            -8_000,
            "1234",
            "Withdrawal",
            "other_out",
            true,
        ),
    ];
    let cutoffs = HashMap::from([("1234".to_string(), "2027-01-15".to_string())]);
    let (_, remapped) = drop_alerts_with_remap(inputs.clone(), &cutoffs);
    assert_eq!(
        remapped.get("notif:old").map(String::as_str),
        Some("stmt-old")
    );
    assert_eq!(
        remapped.get("notif:edge").map(String::as_str),
        Some("stmt-edge")
    );

    let mut active_projects = HashSet::new();
    active_projects.insert("proj-a".to_string());
    let overrides = HashMap::from([
        (
            "notif:old".to_string(),
            TxOverride {
                tx_id: "notif:old".to_string(),
                space: Some("proj-a".to_string()),
                treatment: None,
            },
        ),
        (
            "notif:edge".to_string(),
            TxOverride {
                tx_id: "notif:edge".to_string(),
                space: Some("personal".to_string()),
                treatment: Some(TxTreatment::NotSpending),
            },
        ),
    ]);
    let owes = vec![owe(
        "o-old",
        "bro",
        OweKind::TheyOwe,
        6_000,
        Some("notif:old"),
        "2027-01-10",
        None,
    )];

    let proj = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "proj-a",
            statement_through: Some("2027-01-15"),
            statement_cutoffs: &cutoffs,
            active_projects: &active_projects,
            budgets: &HashMap::new(),
            rules: &HashMap::new(),
            overrides: &overrides,
            contacts: &contacts,
            owes: &owes,
        },
        inputs.clone(),
    );
    assert_eq!(proj.transactions.len(), 1);
    assert_eq!(proj.transactions[0].id, "stmt-old");
    assert_eq!(proj.transactions[0].my_amount_satang, -6_000);
    assert_eq!(proj.transactions[0].owes.len(), 1);
    assert_eq!(proj.spent_satang, 6_000);

    let personal = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "personal",
            statement_through: Some("2027-01-15"),
            statement_cutoffs: &cutoffs,
            active_projects: &active_projects,
            budgets: &HashMap::new(),
            rules: &HashMap::new(),
            overrides: &overrides,
            contacts: &contacts,
            owes: &owes,
        },
        inputs,
    );
    assert_eq!(personal.transactions.len(), 1);
    assert_eq!(personal.transactions[0].id, "stmt-edge");
    assert_eq!(personal.transactions[0].treatment, "not_spending");
    assert_eq!(personal.spent_satang, 0);
}

#[test]
fn debug_redacts_contact_and_owe_details() {
    let c = contact("c1", "SECRET_NAME");
    let o = owe(
        "o1",
        "c1",
        OweKind::TheyOwe,
        12_345,
        Some("tx-1"),
        "2027-01-01",
        None,
    );
    let c_dbg = format!("{c:?}");
    let o_dbg = format!("{o:?}");
    assert!(!c_dbg.contains("SECRET_NAME"));
    assert!(!o_dbg.contains("12345"));
}

#[test]
fn remap_handles_two_identical_alerts_one_to_one() {
    let inputs = vec![
        tx(
            "s1",
            "2027-01-10T10:00:00+07:00",
            -5_000,
            "1234",
            "Cafe",
            "payment",
            false,
        ),
        tx(
            "s2",
            "2027-01-10T10:03:00+07:00",
            -5_000,
            "1234",
            "Cafe",
            "payment",
            false,
        ),
        tx(
            "notif:1",
            "2027-01-10T10:00:30+07:00",
            -5_000,
            "1234",
            "Withdrawal",
            "other_out",
            true,
        ),
        tx(
            "notif:2",
            "2027-01-10T10:03:20+07:00",
            -5_000,
            "1234",
            "Withdrawal",
            "other_out",
            true,
        ),
    ];
    let cutoffs = HashMap::from([("1234".to_string(), "2027-01-15".to_string())]);
    let (kept, remapped) = drop_alerts_with_remap(inputs, &cutoffs);
    assert_eq!(kept.len(), 2);
    assert_eq!(remapped.get("notif:1").map(String::as_str), Some("s1"));
    assert_eq!(remapped.get("notif:2").map(String::as_str), Some("s2"));
}
