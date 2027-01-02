use everything_domain::{
    KPLUS_PACKAGE, LedgerContext, LedgerInputTx, MAKE_ACCOUNT_TAIL, MAKE_PACKAGE, PayeeRule,
    TxOverride, TxTreatment, alert_account_tail, compute_money_month, is_generic_payee,
    last_six_months, normalize_payee, parse_money_notification,
};
use std::collections::{HashMap, HashSet};

#[test]
fn parses_kplus_deposit_and_withdrawal() -> Result<(), Box<dyn std::error::Error>> {
    let dep = parse_money_notification(
        KPLUS_PACKAGE,
        "2027-01-02T03:49:00Z",
        "Deposit",
        "Account No.  xxx-x-x1234-x Amount 1,234.50 Baht  Date 2 Jan 27  10:48 AM",
    )
    .ok_or("deposit should parse")?;
    assert_eq!(dep.amount_satang, 123_450);
    assert_eq!(dep.account_tail, "1234");
    assert_eq!(dep.occurred_at, "2027-01-02T10:48:00+07:00");
    assert_eq!(dep.name, "Deposit");
    assert_eq!(dep.note, None);

    let wd = parse_money_notification(
        KPLUS_PACKAGE,
        "2027-01-02T05:00:00Z",
        "Withdrawal",
        "Account No. xxx-x-x5678-x Amount 500.00 Baht Date 2 Jan 27 12:05 PM",
    )
    .ok_or("withdrawal should parse")?;
    assert_eq!(wd.amount_satang, -50_000);
    assert_eq!(wd.account_tail, "5678");
    assert_eq!(wd.occurred_at, "2027-01-02T12:05:00+07:00");

    let midnight = parse_money_notification(
        KPLUS_PACKAGE,
        "2027-01-01T17:01:00Z",
        "Withdrawal",
        "Account No. xxx-x-x5678-x Amount 10.00 Baht Date 2 Jan 27 12:01 AM",
    )
    .ok_or("midnight should parse")?;
    assert_eq!(midnight.occurred_at, "2027-01-02T00:01:00+07:00");

    let late = parse_money_notification(
        KPLUS_PACKAGE,
        "2027-01-02T16:59:00Z",
        "Deposit",
        "Account No. xxx-x-x1234-x Amount 10.00 Baht Date 2 Jan 27 11:59 PM",
    )
    .ok_or("pm should parse")?;
    assert_eq!(late.occurred_at, "2027-01-02T23:59:00+07:00");
    Ok(())
}

#[test]
fn parses_make_transfer_with_and_without_note() -> Result<(), Box<dyn std::error::Error>> {
    let tx = parse_money_notification(
        MAKE_PACKAGE,
        "2027-01-02T03:48:12Z",
        "💸 คุณโอน ฿1,234.00 ",
        "ให้ นาย ตัวอย่าง ทดสอบ; \"shopping \"",
    )
    .ok_or("make transfer should parse")?;
    assert_eq!(tx.amount_satang, -123_400);
    assert_eq!(tx.account_tail, MAKE_ACCOUNT_TAIL);
    assert_eq!(tx.name, "นาย ตัวอย่าง ทดสอบ");
    assert_eq!(tx.note.as_deref(), Some("shopping"));
    assert_eq!(tx.occurred_at, "2027-01-02T10:48:12+07:00");

    let no_note = parse_money_notification(
        MAKE_PACKAGE,
        "2027-01-02T04:00:00Z",
        "💸 คุณโอน ฿85.50",
        "ให้ EXAMPLE SHOP",
    )
    .ok_or("make transfer without note should parse")?;
    assert_eq!(no_note.amount_satang, -8_550);
    assert_eq!(no_note.name, "EXAMPLE SHOP");
    assert_eq!(no_note.note, None);

    let trailing_quote = parse_money_notification(
        MAKE_PACKAGE,
        "2027-01-02T04:00:00Z",
        "💸 คุณโอน ฿40",
        "ให้ EXAMPLE SHOP “coffee”",
    )
    .ok_or("make transfer with trailing quote should parse")?;
    assert_eq!(trailing_quote.amount_satang, -4_000);
    assert_eq!(trailing_quote.name, "EXAMPLE SHOP");
    assert_eq!(trailing_quote.note.as_deref(), Some("coffee"));
    Ok(())
}

#[test]
fn ignores_adverts_edocuments_and_malformed_inputs() {
    let cases = [
        (
            KPLUS_PACKAGE,
            "2027-01-02T03:00:00Z",
            "eDocument",
            "Your statement is ready",
        ),
        (
            KPLUS_PACKAGE,
            "2027-01-02T03:00:00Z",
            "Deposit bonus!",
            "Account No. xxx-x-x1234-x Amount 100.00 Baht Date 2 Jan 27 10:00 AM",
        ),
        (
            KPLUS_PACKAGE,
            "2027-01-02T03:00:00Z",
            "Withdrawal",
            "Account No. xxx-x-x1234-x Amount 0.00 Baht Date 2 Jan 27 10:00 AM",
        ),
        (
            KPLUS_PACKAGE,
            "2027-01-02T03:00:00Z",
            "Withdrawal",
            "Account No. xxx-x-x1234-x Amount 100.00 Baht Date 31 Feb 27 10:00 AM",
        ),
        (
            KPLUS_PACKAGE,
            "2027-01-02T03:00:00Z",
            "Withdrawal",
            "Account No. xxx-x-x1234-x Amount 100.00 Baht Date 2 Jan 27 13:00 PM",
        ),
        (
            MAKE_PACKAGE,
            "2027-01-02T03:00:00Z",
            "Special cashback promo!",
            "Tap to earn 5%",
        ),
        (
            MAKE_PACKAGE,
            "2027-01-02T03:00:00Z",
            "💸 คุณโอน ฿100.00",
            "Promo text without recipient prefix",
        ),
        (
            MAKE_PACKAGE,
            "not-a-timestamp",
            "💸 คุณโอน ฿100.00",
            "ให้ EXAMPLE SHOP",
        ),
        (
            "com.example.other",
            "2027-01-02T03:00:00Z",
            "Deposit",
            "Account No. xxx-x-x1234-x Amount 100.00 Baht Date 2 Jan 27 10:00 AM",
        ),
        ("", "", "", ""),
    ];
    for (pkg, ts, title, body) in cases {
        assert_eq!(
            parse_money_notification(pkg, ts, title, body),
            None,
            "should ignore {pkg} / {title}"
        );
    }
}

#[test]
fn debug_redacts_sensitive_fields() -> Result<(), Box<dyn std::error::Error>> {
    let tx = parse_money_notification(
        MAKE_PACKAGE,
        "2027-01-02T03:48:12Z",
        "💸 คุณโอน ฿1,234.00",
        "ให้ SAMPLE PERSON; \"SECRET_NOTE\"",
    )
    .ok_or("should parse")?;
    let rendered = format!("{tx:?}");
    assert!(!rendered.contains("123400"));
    assert!(!rendered.contains("SAMPLE PERSON"));
    assert!(!rendered.contains("SECRET_NOTE"));
    Ok(())
}

#[test]
fn cutoff_pairing_treatments_precedence_and_all_space() {
    let mut active_projects = HashSet::new();
    active_projects.insert("proj-a".to_string());

    let mut budgets = HashMap::new();
    budgets.insert("personal".to_string(), 100_000);
    budgets.insert("proj-a".to_string(), 50_000);
    budgets.insert("proj-archived".to_string(), 999_999);

    let mut rules = HashMap::new();
    rules.insert(
        normalize_payee("EXAMPLE SHOP"),
        PayeeRule {
            payee_norm: normalize_payee("EXAMPLE SHOP"),
            space: Some("proj-a".to_string()),
            treatment: TxTreatment::Spend,
        },
    );
    rules.insert(
        normalize_payee("EXAMPLE CLUB"),
        PayeeRule {
            payee_norm: normalize_payee("EXAMPLE CLUB"),
            space: Some("personal".to_string()),
            treatment: TxTreatment::NotSpending,
        },
    );

    let mut overrides = HashMap::new();
    overrides.insert(
        "tx-override".to_string(),
        TxOverride {
            tx_id: "tx-override".to_string(),
            space: Some("personal".to_string()),
            treatment: Some(TxTreatment::Spend),
        },
    );

    let inputs = vec![
        LedgerInputTx {
            id: "tx-kcard".into(),
            occurred_at: "2027-01-01T10:00:00+07:00".into(),
            amount_satang: -20_000,
            account_tail: "1234".into(),
            name: "KBank Card".into(),
            note: None,
            kind: "payment".into(),
            provisional: false,
            source_package: None,
        },
        LedgerInputTx {
            id: "tx-pair-stmt".into(),
            occurred_at: "2027-01-01T23:59:00+07:00".into(),
            amount_satang: -30_000,
            account_tail: "1234".into(),
            name: "Transfer".into(),
            note: None,
            kind: "transfer_out".into(),
            provisional: false,
            source_package: None,
        },
        LedgerInputTx {
            id: "notif:pair-alert".into(),
            occurred_at: "2027-01-02T00:01:00+07:00".into(),
            amount_satang: 30_000,
            account_tail: "5678".into(),
            name: "Deposit".into(),
            note: None,
            kind: "income".into(),
            provisional: true,
            source_package: Some(KPLUS_PACKAGE.into()),
        },
        LedgerInputTx {
            id: "notif:old-kplus".into(),
            occurred_at: "2026-12-31T12:00:00+07:00".into(),
            amount_satang: -99_000,
            account_tail: "1234".into(),
            name: "Withdrawal".into(),
            note: None,
            kind: "other_out".into(),
            provisional: true,
            source_package: Some(KPLUS_PACKAGE.into()),
        },
        LedgerInputTx {
            id: "notif:make-old".into(),
            occurred_at: "2027-01-01T09:00:00+07:00".into(),
            amount_satang: -10_000,
            account_tail: MAKE_ACCOUNT_TAIL.into(),
            name: "EXAMPLE SHOP".into(),
            note: Some("supplies".into()),
            kind: "other_out".into(),
            provisional: true,
            source_package: Some(MAKE_PACKAGE.into()),
        },
        LedgerInputTx {
            id: "tx-override".into(),
            occurred_at: "2027-01-01T15:00:00+07:00".into(),
            amount_satang: -5_000,
            account_tail: "1234".into(),
            name: "EXAMPLE CLUB".into(),
            note: None,
            kind: "payment".into(),
            provisional: false,
            source_package: None,
        },
        LedgerInputTx {
            id: "tx-rev".into(),
            occurred_at: "2027-01-01T16:00:00+07:00".into(),
            amount_satang: 2_000,
            account_tail: "1234".into(),
            name: "Card".into(),
            note: None,
            kind: "reversal".into(),
            provisional: false,
            source_package: None,
        },
        LedgerInputTx {
            id: "notif:same-out".into(),
            occurred_at: "2027-01-02T10:00:00+07:00".into(),
            amount_satang: -7_000,
            account_tail: "1234".into(),
            name: "Withdrawal".into(),
            note: None,
            kind: "other_out".into(),
            provisional: true,
            source_package: Some(KPLUS_PACKAGE.into()),
        },
        LedgerInputTx {
            id: "notif:same-in".into(),
            occurred_at: "2027-01-02T10:01:00+07:00".into(),
            amount_satang: 7_000,
            account_tail: "1234".into(),
            name: "Deposit".into(),
            note: None,
            kind: "income".into(),
            provisional: true,
            source_package: Some(KPLUS_PACKAGE.into()),
        },
    ];

    let cutoffs = HashMap::from([("1234".to_string(), "2027-01-01".to_string())]);
    let ctx_personal = LedgerContext {
        month: "2027-01",
        space: "personal",
        statement_through: Some("2027-01-01"),
        statement_cutoffs: &cutoffs,
        active_projects: &active_projects,
        budgets: &budgets,
        rules: &rules,
        overrides: &overrides,
        contacts: &[],
        owes: &[],
    };
    let personal = compute_money_month(&ctx_personal, inputs.clone());
    assert_eq!(personal.budget_satang, Some(100_000));
    assert_eq!(personal.spent_satang, 10_000);
    assert_eq!(personal.left_satang, Some(90_000));
    assert_eq!(personal.debt_paid_satang, 20_000);
    assert_eq!(personal.own_transfer_satang, 30_000);
    assert_eq!(personal.income_satang, 7_000);
    assert_eq!(personal.provisional_satang, 7_000);
    assert_eq!(personal.history.len(), 6);
    assert_eq!(personal.history[0].month, "2026-08");
    assert_eq!(personal.history[5].month, "2027-01");

    let ctx_proj = LedgerContext {
        space: "proj-a",
        ..ctx_personal
    };
    let proj = compute_money_month(&ctx_proj, inputs.clone());
    assert_eq!(proj.budget_satang, Some(50_000));
    assert_eq!(proj.spent_satang, 10_000);
    assert_eq!(proj.provisional_satang, 10_000);
    assert_eq!(proj.transactions.len(), 1);
    assert_eq!(proj.transactions[0].note.as_deref(), Some("supplies"));

    let ctx_all = LedgerContext {
        space: "all",
        ..ctx_personal
    };
    let all = compute_money_month(&ctx_all, inputs);
    assert_eq!(all.budget_satang, Some(150_000));
    assert_eq!(all.spent_satang, 20_000);
    assert_eq!(all.left_satang, Some(130_000));
    assert_eq!(all.provisional_satang, 17_000);

    assert_eq!(
        last_six_months("2027-01"),
        vec![
            "2026-08", "2026-09", "2026-10", "2026-11", "2026-12", "2027-01"
        ]
    );
}

#[test]
fn a_statement_covers_only_its_own_account_and_matching_rows_on_its_last_day() {
    let row = |id: &str, at: &str, amount: i64, tail: &str, provisional: bool| LedgerInputTx {
        id: id.into(),
        occurred_at: at.into(),
        amount_satang: amount,
        account_tail: tail.into(),
        name: "EXAMPLE SHOP".into(),
        note: None,
        kind: "other_out".into(),
        provisional,
        source_package: provisional.then(|| KPLUS_PACKAGE.to_string()),
    };
    let inputs = vec![
        row("stmt", "2027-01-15T09:00:00+07:00", -1_000, "6789", false),
        row(
            "in-statement",
            "2027-01-15T09:01:00+07:00",
            -1_000,
            "6789",
            true,
        ),
        row(
            "later-that-day",
            "2027-01-15T18:00:00+07:00",
            -2_000,
            "6789",
            true,
        ),
        row(
            "other-account",
            "2027-01-10T09:00:00+07:00",
            -4_000,
            "1111",
            true,
        ),
        row("covered", "2027-01-14T09:00:00+07:00", -8_000, "6789", true),
    ];
    let cutoffs = HashMap::from([("6789".to_string(), "2027-01-15".to_string())]);
    let (projects, budgets, rules, overrides) = (
        HashSet::new(),
        HashMap::new(),
        HashMap::new(),
        HashMap::new(),
    );
    let view = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "personal",
            statement_through: Some("2027-01-15"),
            statement_cutoffs: &cutoffs,
            active_projects: &projects,
            budgets: &budgets,
            rules: &rules,
            overrides: &overrides,
            contacts: &[],
            owes: &[],
        },
        inputs,
    );
    let ids: Vec<&str> = view.transactions.iter().map(|t| t.id.as_str()).collect();
    assert_eq!(ids, ["later-that-day", "stmt", "other-account"]);
    assert_eq!(view.spent_satang, 7_000);
}

#[test]
fn alert_tail_skips_the_check_digit() {
    assert_eq!(alert_account_tail("123-4-56789-0"), "6789");
    assert_eq!(alert_account_tail(""), "");
}

#[test]
fn only_the_shared_fallback_names_are_generic_payees() {
    for name in ["Deposit", "Withdrawal", "Card", "  WITHDRAWAL ", "card"] {
        assert!(is_generic_payee(name));
    }
    for name in ["EXAMPLE CARD SHOP", "Deposit Cafe", "KBank Card", ""] {
        assert!(!is_generic_payee(name));
    }
}
