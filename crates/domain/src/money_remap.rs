use crate::money_ledger::timestamp;
use crate::money_ledger_types::{LedgerInputTx, TxOverride};
use crate::money_notif::{KPLUS_PACKAGE, MAKE_PACKAGE};
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};

const SAME_TX_WINDOW_SECS: u64 = 300;

/// Drops K PLUS alerts covered by statements of the same account and returns a map
/// from each dropped alert id to its matching statement transaction id (if any).
pub fn drop_alerts_with_remap(
    inputs: Vec<LedgerInputTx>,
    cutoffs: &HashMap<String, String>,
) -> (Vec<LedgerInputTx>, HashMap<String, String>) {
    let posted: Vec<(String, String, i64, i64)> = inputs
        .iter()
        .filter(|t| !t.provisional)
        .filter_map(|t| {
            let at = timestamp(&t.occurred_at)?;
            Some((t.id.clone(), t.account_tail.clone(), t.amount_satang, at))
        })
        .collect();

    let mut pairs: Vec<(u64, String, String)> = Vec::new();
    for tx in &inputs {
        if !tx.provisional || tx.source_package.as_deref() != Some(KPLUS_PACKAGE) {
            continue;
        }
        let Some(at) = timestamp(&tx.occurred_at) else {
            continue;
        };
        for (stmt_id, tail, amount, posted_at) in &posted {
            let diff = at.abs_diff(*posted_at);
            if *tail == tx.account_tail
                && *amount == tx.amount_satang
                && diff <= SAME_TX_WINDOW_SECS
            {
                pairs.push((diff, tx.id.clone(), stmt_id.clone()));
            }
        }
    }
    pairs.sort();
    let mut used_alerts = HashSet::new();
    let mut used_stmts = HashSet::new();
    let mut matched: HashMap<String, String> = HashMap::new();
    for (_, alert_id, stmt_id) in pairs {
        if !used_alerts.contains(&alert_id) && !used_stmts.contains(&stmt_id) {
            used_alerts.insert(alert_id.clone());
            used_stmts.insert(stmt_id.clone());
            matched.insert(alert_id, stmt_id);
        }
    }

    let mut remapped = HashMap::new();
    let kept = inputs
        .into_iter()
        .filter(|tx| {
            if !tx.provisional || tx.source_package.as_deref() == Some(MAKE_PACKAGE) {
                return true;
            }
            if tx.source_package.as_deref() != Some(KPLUS_PACKAGE) {
                return false;
            }
            let Some(cutoff) = cutoffs.get(&tx.account_tail) else {
                return true;
            };
            let drop_tx = match tx.occurred_at.get(..10).unwrap_or("").cmp(cutoff.as_str()) {
                Ordering::Greater => false,
                Ordering::Less => true,
                // A statement can be downloaded partway through its last day.
                Ordering::Equal => matched.contains_key(&tx.id),
            };
            if drop_tx {
                if let Some(stmt_id) = matched.remove(&tx.id) {
                    remapped.insert(tx.id.clone(), stmt_id);
                }
                false
            } else {
                true
            }
        })
        .collect();
    (kept, remapped)
}

/// Builds effective overrides for kept statement rows without mutating stored rows.
/// An override directly on the statement row wins over one inherited from a dropped alert.
pub fn resolve_effective_overrides<'a>(
    overrides: &'a HashMap<String, TxOverride>,
    remapped: &HashMap<String, String>,
) -> HashMap<String, &'a TxOverride> {
    let mut out: HashMap<String, &'a TxOverride> =
        overrides.iter().map(|(k, v)| (k.clone(), v)).collect();
    let mut inherited: Vec<(&str, &str)> = remapped
        .iter()
        .map(|(alert_id, stmt_id)| (alert_id.as_str(), stmt_id.as_str()))
        .collect();
    inherited.sort_unstable();
    for (alert_id, stmt_id) in inherited {
        if !out.contains_key(stmt_id)
            && let Some(ov) = overrides.get(alert_id)
        {
            out.insert(stmt_id.to_string(), ov);
        }
    }
    out
}
