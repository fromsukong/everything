use chrono::{DateTime, FixedOffset};
use everything_domain::{LedgerContext, LedgerInputTx, compute_money_month};
use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

#[test]
fn many_transfers_of_one_amount_pair_quickly() -> Result<(), Box<dyn std::error::Error>> {
    const PAIRS: i64 = 40_000;
    let start = DateTime::parse_from_rfc3339("2027-01-01T00:00:00+07:00")?;
    let zone = FixedOffset::east_opt(7 * 3600).ok_or("offset")?;
    let mut inputs = Vec::new();
    for n in 0..PAIRS {
        // One transfer a minute, so every row has several others inside its window.
        for (leg, amount, tail) in [(0, -50_000, "1111"), (1, 50_000, "2222")] {
            let at = DateTime::from_timestamp(start.timestamp() + n * 60 + leg, 0).ok_or("time")?;
            inputs.push(LedgerInputTx {
                id: format!("tx-{n}-{leg}"),
                occurred_at: at.with_timezone(&zone).to_rfc3339(),
                amount_satang: amount,
                account_tail: tail.into(),
                name: "Transfer".into(),
                note: None,
                kind: "transfer".into(),
                provisional: false,
                source_package: None,
            });
        }
    }
    let (cutoffs, projects, budgets, rules, overrides) = (
        HashMap::new(),
        HashSet::new(),
        HashMap::new(),
        HashMap::new(),
        HashMap::new(),
    );

    let started = Instant::now();
    let view = compute_money_month(
        &LedgerContext {
            month: "2027-01",
            space: "personal",
            statement_through: None,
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
    let elapsed = started.elapsed();

    assert_eq!(view.own_transfer_satang, PAIRS * 50_000);
    assert_eq!(view.spent_satang, 0);
    assert_eq!(view.income_satang, 0);
    // Comparing every row with every other row takes far longer than this.
    assert!(elapsed < Duration::from_secs(10), "took {elapsed:?}");
    Ok(())
}
