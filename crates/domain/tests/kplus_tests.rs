use everything_domain::{
    KPlusErrorCode, TransactionKind, account_tail, classify_kind, extract_counterparty,
    is_kplus_statement, is_own_account, parse_kplus_statement,
};

fn header_block(
    page: usize,
    total: usize,
    period: &str,
    with_totals: Option<(&str, &str, &str)>,
) -> String {
    let mut s = format!(
        "PAGE/OF {page}/{total}\n\
Ref. No. DD.000 : N00000000000000000000I/0000\n\
Account MR. SAMPLE PERSON Reference Code 00000000000000000000\n\
1 Example Road Example District 10000 Account Number 123-4-56789-0\n\
Period {period}\n\
Owner Branch Example Branch\n"
    );
    if let Some((ending, tw, td)) = with_totals {
        s.push_str(&format!("{page}/{total}(0000) Ending Balance {ending}\n"));
        s.push_str(&format!("Total Withdrawal {tw}\n"));
        s.push_str(&format!("Total Deposit {td}\n"));
    } else {
        s.push_str(&format!("{page}/{total}(0000)\n"));
    }
    s.push_str(
        "Time/ Outstanding Balance\n\
Date Descriptions Withdrawal / Deposit Channel Details\n\
Eff.Date (THB)\n",
    );
    s
}

fn footer_block() -> &'static str {
    "Issued by K PLUS\nKBPDF-FM000-CA_SA-V.0-00-00\n"
}

fn multi_page_fixture() -> String {
    // Opening: 1,000.00
    // +100.00 (own_in)          -> 1,100.00
    // -50.00  (payment)         -> 1,050.00
    // -200.00 (transfer_out)    ->   850.00
    // -40.00  (own_out)         ->   810.00
    // Page 2 beginning: 810.00
    // -75.00  (card)            ->   735.00
    // +25.00  (reversal)        ->   760.00
    // -30.00  (direct_debit)    ->   730.00
    // -10.00  (other_out, ATM)  ->   720.00
    // +500.00 (income, salary)  -> 1,220.00
    // +12.50  (income, interest)-> 1,232.50
    // Withdrawals: 6 items, 50+200+40+75+30+10 = 405.00
    // Deposits:    4 items, 100+25+500+12.50   = 637.50
    // Ending: 1,000.00 + 637.50 - 405.00 = 1,232.50
    let mut s = String::new();
    s.push_str(&header_block(
        1,
        2,
        "01/08/2026 - 31/08/2026",
        Some(("1,232.50", "6 Items 405.00", "4 Items 637.50")),
    ));
    s.push_str("01-08-26 Beginning Balance 1,000.00\n");
    s.push_str("02-08-26 09:15 Transfer Deposit 100.00 1,100.00 MAKE by KBank From X1111 MR. SAMPLE PERS+\n");
    s.push_str("03-08-26 12:01 Payment 50.00 1,050.00 K PLUS Paid for Ref X2222 EXAMPLE TRADING\n");
    s.push_str("COMPANY LIMITED\n");
    s.push_str(
        "04-08-26 13:10 Transfer Withdrawal 200.00 850.00 K PLUS To X2222 MS. OTHER NAME+\n",
    );
    s.push_str("05-08-26 14:20 Transfer Withdrawal 40.00 810.00 Internet/Mobile SCB From SCB X4444 MR.SAMPLE\n");
    s.push_str("PERSON+\n");
    s.push_str(footer_block());
    s.push_str(&header_block(2, 2, "01/08/2026 - 31/08/2026", None));
    s.push_str("05-08-26 Beginning Balance 810.00\n");
    s.push_str(
        "06-08-26 15:00 Debit Card Spending 75.00 735.00 EDC/E-Commerce Ref Code EDC12345\n",
    );
    s.push_str("07-08-26 15:30 Error Correction 25.00 760.00 EDC/E-Commerce Ref Code EDC12345\n");
    s.push_str("08-08-26 16:00 Direct Debit 30.00 730.00 Online Direct Debit To X7777 EXAMPLEPAY (THAILAND) + Ref\n");
    s.push_str("X7777 EXAMPLEPAY CO.,LTD. (\n");
    s.push_str("09-08-26 17:00 Cash Withdrawal 10.00 720.00 ATM Ref Code ATM1234\n");
    s.push_str("10-08-26 18:00 Automatic Deposit 500.00 1,220.00 Automatic Transfer From EXAMPLE BANK X9999 EXAMPLE EMPLOYER\n");
    s.push_str(".,LT+\n");
    s.push_str(
        "31-08-26 23:59 Interest Deposit 12.50 1,232.50 Automatic Transfer Ref Code INT001\n",
    );
    s.push_str("For more information, please contact Example Bank.\n");
    s.push_str(footer_block());
    s
}

#[test]
fn parses_multi_page_fixture_with_all_kinds_and_redacted_debug()
-> Result<(), Box<dyn std::error::Error>> {
    let text = multi_page_fixture();
    assert!(is_kplus_statement(&text));
    let stmt = parse_kplus_statement(&text)?;
    assert_eq!(stmt.page_count, 2);
    assert_eq!(stmt.account, "123-4-56789-0");
    assert_eq!(account_tail(&stmt.account), "7890");
    assert_eq!(stmt.period_start, "2026-08-01");
    assert_eq!(stmt.period_end, "2026-08-31");
    assert_eq!(stmt.opening_satang, 100_000);
    assert_eq!(stmt.closing_satang, 123_250);
    assert_eq!(stmt.transactions.len(), 10);

    let kinds: Vec<TransactionKind> = stmt.transactions.iter().map(|t| t.kind).collect();
    assert_eq!(
        kinds,
        vec![
            TransactionKind::OwnIn,
            TransactionKind::Payment,
            TransactionKind::TransferOut,
            TransactionKind::OwnOut,
            TransactionKind::Card,
            TransactionKind::Reversal,
            TransactionKind::DirectDebit,
            TransactionKind::OtherOut,
            TransactionKind::Income,
            TransactionKind::Income,
        ]
    );
    assert_eq!(
        stmt.transactions[0].occurred_at,
        "2026-08-02T09:15:00+07:00"
    );
    assert_eq!(
        stmt.transactions[1].counterparty.as_deref(),
        Some("EXAMPLE TRADING COMPANY LIMITED")
    );
    assert_eq!(
        stmt.transactions[2].counterparty.as_deref(),
        Some("MS. OTHER NAME")
    );
    assert_eq!(
        stmt.transactions[3].counterparty.as_deref(),
        Some("MR.SAMPLE PERSON")
    );
    assert_eq!(stmt.transactions[4].counterparty, None);
    assert_eq!(stmt.transactions[5].counterparty, None);
    assert_eq!(
        stmt.transactions[6].counterparty.as_deref(),
        Some("EXAMPLEPAY")
    );
    assert_eq!(stmt.transactions[7].counterparty, None);
    assert_eq!(
        stmt.transactions[8].counterparty.as_deref(),
        Some("EXAMPLE EMPLOYER .,LT")
    );
    assert_eq!(stmt.transactions[9].counterparty, None);

    // Check Debug redaction.
    let dbg_stmt = format!("{stmt:?}");
    let dbg_tx = format!("{:?}", stmt.transactions[1]);
    for leaked in [
        "123-4-56789-0",
        "SAMPLE PERSON",
        "EXAMPLE TRADING",
        "100000",
        "123250",
        "5000",
        "105000",
    ] {
        assert!(!dbg_stmt.contains(leaked), "stmt debug leaked {leaked}");
        assert!(!dbg_tx.contains(leaked), "tx debug leaked {leaked}");
    }
    Ok(())
}

#[test]
fn parses_all_detail_shapes_and_own_account_rules() {
    let cases = [
        ("K PLUS To X2222 MS. OTHER NAME+", Some("MS. OTHER NAME")),
        ("K PLUS To PromptPay X3333 SOME NAME+", Some("SOME NAME")),
        (
            "Internet/Mobile SCB From SCB X4444 MR.SAMPLE PERSON+",
            Some("MR.SAMPLE PERSON"),
        ),
        ("ATM Ref Code ATM1234", None),
        ("EDC/E-Commerce Ref Code EDC12345", None),
        ("Automatic Transfer Ref Code ABC123", None),
        (
            "EDC/K SHOP/MYQR Paid for Ref X5555 SHOP NAME (1/2 ...",
            Some("SHOP NAME"),
        ),
        (
            "K PLUS Paid for Ref AB12C EXAMPLE CO.,LTD.",
            Some("EXAMPLE CO.,LTD."),
        ),
        (
            "Online Direct Debit To X7777 EXAMPLEPAY (THAILAND) + Ref X7777 EXAMPLEPAY CO.,LTD. (",
            Some("EXAMPLEPAY"),
        ),
        (
            "Automatic Transfer From EXAMPLE BANK X9999 EXAMPLE EMPLOYER .,LT+",
            Some("EXAMPLE EMPLOYER .,LT"),
        ),
    ];
    for (details, expected) in cases {
        assert_eq!(
            extract_counterparty(details).as_deref(),
            expected,
            "details: {details}"
        );
    }

    assert!(is_own_account("MR. SAMPLE PERS", "MR. SAMPLE PERSON"));
    assert!(is_own_account("mr.sample person", "MR. SAMPLE PERSON"));
    assert!(!is_own_account("MR. SAMPL", "MR. SAMPLE PERSON")); // 7 alnum chars < 8
    assert!(is_own_account("MR. SAMPLE", "MR. SAMPLE PERSON")); // 8 alnum chars >= 8
    assert!(!is_own_account("MS. OTHER NAME", "MR. SAMPLE PERSON"));
    assert_eq!(
        classify_kind("Unknown Fee", -100, None, "MR. SAMPLE PERSON"),
        TransactionKind::OtherOut
    );
    assert_eq!(
        classify_kind("Mystery Credit", 100, None, "MR. SAMPLE PERSON"),
        TransactionKind::Income
    );
}

#[test]
fn handles_buddhist_era_year_and_century_rollover_and_zero_rows()
-> Result<(), Box<dyn std::error::Error>> {
    let mut zero = String::new();
    zero.push_str(&header_block(
        1,
        1,
        "01/08/2569 - 31/08/2569",
        Some(("1,000.00", "0 Items 0.00", "0 Items 0.00")),
    ));
    zero.push_str("01-08-26 Beginning Balance 1,000.00\n");
    zero.push_str(footer_block());
    let parsed = parse_kplus_statement(&zero)?;
    assert_eq!(parsed.period_start, "2026-08-01");
    assert_eq!(parsed.period_end, "2026-08-31");
    assert!(parsed.transactions.is_empty());

    let mut rollover = String::new();
    rollover.push_str(&header_block(
        1,
        1,
        "01/12/1999 - 31/01/2000",
        Some(("1,050.00", "1 Items 50.00", "1 Items 100.00")),
    ));
    rollover.push_str("01-12-99 Beginning Balance 1,000.00\n");
    rollover.push_str(
        "31-12-99 23:59 Transfer Withdrawal 50.00 950.00 K PLUS To X2222 MS. OTHER NAME+\n",
    );
    rollover.push_str(
        "01-01-00 00:01 Transfer Deposit 100.00 1,050.00 K PLUS From X2222 MS. OTHER NAME+\n",
    );
    rollover.push_str(footer_block());
    let r = parse_kplus_statement(&rollover)?;
    assert_eq!(r.transactions[0].occurred_at, "1999-12-31T23:59:00+07:00");
    assert_eq!(r.transactions[1].occurred_at, "2000-01-01T00:01:00+07:00");
    Ok(())
}

#[test]
fn direction_comes_from_balance_change_and_identical_rows_in_same_minute_parse()
-> Result<(), Box<dyn std::error::Error>> {
    let mut s = String::new();
    s.push_str(&header_block(
        1,
        1,
        "01/08/2026 - 31/08/2026",
        Some(("1,000.00", "2 Items 100.00", "2 Items 100.00")),
    ));
    s.push_str("01-08-26 Beginning Balance 1,000.00\n");
    // Word says "Deposit", but balance goes DOWN -> withdrawal (-50.00)
    s.push_str("02-08-26 12:01 Transfer Deposit 50.00 950.00 K PLUS To X2222 MS. OTHER NAME+\n");
    s.push_str(
        "02-08-26 12:01 Transfer Deposit 50.00 1,000.00 K PLUS From X2222 MS. OTHER NAME+\n",
    );
    s.push_str("02-08-26 12:01 Transfer Deposit 50.00 950.00 K PLUS To X2222 MS. OTHER NAME+\n");
    s.push_str(
        "02-08-26 12:01 Transfer Deposit 50.00 1,000.00 K PLUS From X2222 MS. OTHER NAME+\n",
    );
    s.push_str(footer_block());
    let parsed = parse_kplus_statement(&s)?;
    assert_eq!(parsed.transactions[0].amount_satang, -5_000);
    assert_eq!(parsed.transactions[1].amount_satang, 5_000);
    assert_eq!(parsed.transactions[2].amount_satang, -5_000);
    assert_eq!(parsed.transactions[3].amount_satang, 5_000);
    Ok(())
}

#[test]
fn every_mandatory_check_fails_with_code_and_line() -> Result<(), Box<dyn std::error::Error>> {
    let e = parse_kplus_statement("NOT A BANK STATEMENT")
        .err()
        .ok_or("expected NotKPlus")?;
    assert_eq!(e.code, KPlusErrorCode::NotKPlus);

    let base = multi_page_fixture();
    let bad_amount = base.replace("Payment 50.00 1,050.00", "Payment 51.00 1,050.00");
    let e = parse_kplus_statement(&bad_amount)
        .err()
        .ok_or("expected AmountMismatch")?;
    assert_eq!(e.code, KPlusErrorCode::AmountMismatch);
    assert!(e.line > 1);

    let bad_beg = base.replace(
        "05-08-26 Beginning Balance 810.00",
        "05-08-26 Beginning Balance 800.00",
    );
    let e = parse_kplus_statement(&bad_beg)
        .err()
        .ok_or("expected BeginningBalanceMismatch")?;
    assert_eq!(e.code, KPlusErrorCode::BeginningBalanceMismatch);
    assert!(e.line > 10);

    let bad_end = base.replace("Ending Balance 1,232.50", "Ending Balance 1,232.00");
    assert_eq!(
        parse_kplus_statement(&bad_end).err().map(|e| e.code),
        Some(KPlusErrorCode::EndingBalanceMismatch)
    );

    let bad_wc = base.replace(
        "Total Withdrawal 6 Items 405.00",
        "Total Withdrawal 5 Items 405.00",
    );
    assert_eq!(
        parse_kplus_statement(&bad_wc).err().map(|e| e.code),
        Some(KPlusErrorCode::WithdrawalCountMismatch)
    );

    let bad_ws = base.replace(
        "Total Withdrawal 6 Items 405.00",
        "Total Withdrawal 6 Items 400.00",
    );
    assert_eq!(
        parse_kplus_statement(&bad_ws).err().map(|e| e.code),
        Some(KPlusErrorCode::WithdrawalSumMismatch)
    );

    let bad_dc = base.replace(
        "Total Deposit 4 Items 637.50",
        "Total Deposit 3 Items 637.50",
    );
    assert_eq!(
        parse_kplus_statement(&bad_dc).err().map(|e| e.code),
        Some(KPlusErrorCode::DepositCountMismatch)
    );

    let bad_ds = base.replace(
        "Total Deposit 4 Items 637.50",
        "Total Deposit 4 Items 637.00",
    );
    assert_eq!(
        parse_kplus_statement(&bad_ds).err().map(|e| e.code),
        Some(KPlusErrorCode::DepositSumMismatch)
    );

    let bad_page = base.replace("PAGE/OF 2/2", "PAGE/OF 1/2");
    assert_eq!(
        parse_kplus_statement(&bad_page).err().map(|e| e.code),
        Some(KPlusErrorCode::PageSequence)
    );

    let missing_acct = base.replace("Account Number 123-4-56789-0", "No account here");
    assert_eq!(
        parse_kplus_statement(&missing_acct).err().map(|e| e.code),
        Some(KPlusErrorCode::MissingHeader)
    );
    Ok(())
}

#[test]
#[ignore]
fn parse_local_statement_from_env() -> Result<(), Box<dyn std::error::Error>> {
    let path = std::env::var("EVERYTHING_STATEMENT_FILE")?;
    let text = std::fs::read_to_string(path)?;
    match parse_kplus_statement(&text) {
        Ok(parsed) => {
            println!(
                "pages={} rows={} status=OK",
                parsed.page_count,
                parsed.transactions.len()
            );
            Ok(())
        }
        Err(err) => {
            println!("status=ERR code={:?} line={}", err.code, err.line);
            Err(format!("code={:?} line={}", err.code, err.line).into())
        }
    }
}
