//! Pairs the two legs of a transfer between the owner's own accounts.

use crate::money_ledger::timestamp;
use crate::money_ledger_types::LedgerInputTx;
use std::collections::{HashMap, HashSet};

const PAIR_WINDOW_SECS: i64 = 180;

/// Indexes of rows matched as own transfers: equal and opposite amounts on different
/// accounts within the window, closest in time first.
pub(crate) fn detect_own_transfer_pairs(txs: &[LedgerInputTx]) -> HashSet<usize> {
    // Incoming rows per amount in time order, so an outgoing row reads only its window.
    let mut incoming: HashMap<i64, Vec<(i64, usize, &str)>> = HashMap::new();
    for (j, b) in txs.iter().enumerate() {
        if b.amount_satang <= 0 || b.kind == "reversal" {
            continue;
        }
        if let Some(tb) = timestamp(&b.occurred_at) {
            let rows = incoming.entry(b.amount_satang).or_default();
            rows.push((tb, j, b.account_tail.as_str()));
        }
    }
    for rows in incoming.values_mut() {
        rows.sort_unstable();
    }

    let mut candidates: Vec<(i64, usize, usize)> = Vec::new();
    for (i, a) in txs.iter().enumerate() {
        if a.amount_satang >= 0 || a.kind == "reversal" {
            continue;
        }
        let Some(rows) = a
            .amount_satang
            .checked_neg()
            .and_then(|target| incoming.get(&target))
        else {
            continue;
        };
        let Some(ta) = timestamp(&a.occurred_at) else {
            continue;
        };
        let earliest = ta.saturating_sub(PAIR_WINDOW_SECS);
        let latest = ta.saturating_add(PAIR_WINDOW_SECS);
        let first = rows.partition_point(|&(tb, _, _)| tb < earliest);
        for &(tb, j, tail) in rows.iter().skip(first) {
            if tb > latest {
                break;
            }
            if tail != a.account_tail {
                candidates.push((ta.saturating_sub(tb).saturating_abs(), i, j));
            }
        }
    }
    candidates.sort_unstable();
    let mut matched = HashSet::new();
    for (_, i, j) in candidates {
        if !matched.contains(&i) && !matched.contains(&j) {
            matched.insert(i);
            matched.insert(j);
        }
    }
    matched
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The pairing as first written: every outgoing row against every row.
    fn compare_all(txs: &[LedgerInputTx]) -> HashSet<usize> {
        let times: Vec<_> = txs.iter().map(|t| timestamp(&t.occurred_at)).collect();
        let mut candidates = Vec::new();
        for (i, (a, ta)) in txs.iter().zip(&times).enumerate() {
            for (j, (b, tb)) in txs.iter().zip(&times).enumerate() {
                let (Some(ta), Some(tb)) = (ta, tb) else {
                    continue;
                };
                let diff = ta.saturating_sub(*tb).saturating_abs();
                if a.amount_satang < 0
                    && b.amount_satang == -a.amount_satang
                    && a.kind != "reversal"
                    && b.kind != "reversal"
                    && a.account_tail != b.account_tail
                    && diff <= PAIR_WINDOW_SECS
                {
                    candidates.push((diff, i, j));
                }
            }
        }
        candidates.sort_unstable();
        let mut matched = HashSet::new();
        for (_, i, j) in candidates {
            if !matched.contains(&i) && !matched.contains(&j) {
                matched.insert(i);
                matched.insert(j);
            }
        }
        matched
    }

    #[test]
    fn matches_the_all_rows_comparison_on_crowded_input() {
        let mut seed = 7u64;
        let mut below = move |n: u64| {
            seed = seed.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1);
            (seed >> 33) % n
        };
        let mut paired = 0;
        for _ in 0..50 {
            let txs: Vec<LedgerInputTx> = (0..300)
                .map(|n| {
                    // Half-minute steps over 40 minutes: many ties and exact window edges.
                    let at = below(80) * 30;
                    let amount = [-200, -100, 100, 200][below(4) as usize % 4];
                    LedgerInputTx {
                        id: n.to_string(),
                        occurred_at: if below(40) == 0 {
                            "unknown".to_string()
                        } else {
                            format!("2027-01-01T10:{:02}:{:02}+07:00", at / 60, at % 60)
                        },
                        amount_satang: amount,
                        account_tail: ["1111", "2222", "3333"][below(3) as usize % 3].into(),
                        name: String::new(),
                        note: None,
                        kind: if below(10) == 0 { "reversal" } else { "other" }.into(),
                        provisional: false,
                        source_package: None,
                    }
                })
                .collect();
            let expected = compare_all(&txs);
            paired += expected.len();
            assert_eq!(detect_own_transfer_pairs(&txs), expected);
        }
        assert!(paired > 1_000, "the input should produce many pairs");
    }
}
