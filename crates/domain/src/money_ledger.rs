use crate::money_ledger_types::{
    LedgerContext, LedgerInputTx, MoneyHistoryPoint, MoneyMonthPayee, MoneyMonthTx, MoneyMonthView,
    TxTreatment,
};
use crate::money_notif::{KPLUS_PACKAGE, MAKE_PACKAGE, normalize_payee};
use chrono::{DateTime, Datelike, NaiveDate};
use std::cmp::{Ordering, Reverse};
use std::collections::{BTreeMap, HashMap, HashSet};

const PAIR_WINDOW_SECS: i64 = 180;
const SAME_TX_WINDOW_SECS: u64 = 300;
const HISTORY_MONTH_COUNT: usize = 6;

struct ResolvedTx {
    raw: LedgerInputTx,
    month: String,
    is_own: bool,
    treatment: TxTreatment,
    space: String,
}

pub fn last_six_months(month: &str) -> Vec<String> {
    let parsed = NaiveDate::parse_from_str(&format!("{month}-01"), "%Y-%m-%d").ok();
    let Some(base) = parsed else {
        return vec![month.to_string()];
    };
    let mut out = Vec::with_capacity(HISTORY_MONTH_COUNT);
    let total = base.year() * 12 + (base.month() as i32 - 1);
    for offset in (0..HISTORY_MONTH_COUNT as i32).rev() {
        let t = total - offset;
        let y = t.div_euclid(12);
        let m = t.rem_euclid(12) + 1;
        out.push(format!("{y:04}-{m:02}"));
    }
    out
}

pub fn compute_money_month(ctx: &LedgerContext<'_>, inputs: Vec<LedgerInputTx>) -> MoneyMonthView {
    let kept = drop_alerts_in_statements(inputs, ctx.statement_cutoffs);

    let paired_own = detect_own_transfer_pairs(&kept);
    let resolved: Vec<ResolvedTx> = kept
        .into_iter()
        .enumerate()
        .map(|(idx, raw)| resolve_tx(ctx, raw, paired_own.contains(&idx)))
        .collect();

    let history_months = last_six_months(ctx.month);
    let mut history_map: BTreeMap<String, i64> =
        history_months.iter().map(|m| (m.clone(), 0i64)).collect();

    let mut spent_satang = 0i64;
    let mut income_satang = 0i64;
    let mut debt_paid_satang = 0i64;
    let mut own_transfer_satang = 0i64;
    let mut provisional_satang = 0i64;
    let mut payee_map: HashMap<String, (i64, i64)> = HashMap::new();
    let mut txs_out = Vec::new();

    for r in resolved {
        if ctx.space != "all" && ctx.space != r.space {
            continue;
        }
        if let Some(bucket) = history_map.get_mut(&r.month)
            && r.treatment == TxTreatment::Spend
        {
            *bucket = bucket.saturating_add(r.raw.amount_satang.saturating_neg());
        }
        if r.month != ctx.month {
            continue;
        }
        match r.treatment {
            TxTreatment::Spend => {
                let delta = r.raw.amount_satang.saturating_neg();
                spent_satang = spent_satang.saturating_add(delta);
                if r.raw.provisional {
                    provisional_satang = provisional_satang.saturating_add(delta);
                }
                let entry = payee_map.entry(r.raw.name.clone()).or_insert((0, 0));
                entry.1 = entry.1.saturating_add(delta);
                if r.raw.amount_satang < 0 {
                    entry.0 += 1;
                }
            }
            TxTreatment::Debt => {
                debt_paid_satang =
                    debt_paid_satang.saturating_add(r.raw.amount_satang.saturating_neg());
            }
            TxTreatment::NotSpending => {
                if r.is_own && r.raw.amount_satang < 0 {
                    own_transfer_satang =
                        own_transfer_satang.saturating_add(r.raw.amount_satang.saturating_neg());
                }
            }
            TxTreatment::Income => {
                income_satang = income_satang.saturating_add(r.raw.amount_satang);
            }
        }
        txs_out.push(MoneyMonthTx {
            id: r.raw.id,
            occurred_at: r.raw.occurred_at,
            amount_satang: r.raw.amount_satang,
            name: r.raw.name,
            note: r.raw.note,
            treatment: r.treatment.as_str().to_string(),
            space: r.space,
            provisional: r.raw.provisional,
        });
    }

    txs_out.sort_by(|a, b| {
        b.occurred_at
            .cmp(&a.occurred_at)
            .then_with(|| a.id.cmp(&b.id))
    });

    let mut payees: Vec<MoneyMonthPayee> = payee_map
        .into_iter()
        .filter(|(_, (_, spent))| *spent > 0)
        .map(|(name, (count, spent_satang))| MoneyMonthPayee {
            name,
            count,
            spent_satang,
        })
        .collect();
    payees.sort_by(|a, b| {
        Reverse(a.spent_satang)
            .cmp(&Reverse(b.spent_satang))
            .then_with(|| a.name.cmp(&b.name))
    });

    let history = history_months
        .into_iter()
        .map(|month| MoneyHistoryPoint {
            spent_satang: history_map.get(&month).copied().unwrap_or(0),
            month,
        })
        .collect();

    let budget_satang = compute_budget_for_space(ctx.space, ctx.active_projects, ctx.budgets);
    let left_satang = budget_satang.map(|b| b.saturating_sub(spent_satang));

    MoneyMonthView {
        month: ctx.month.to_string(),
        space: ctx.space.to_string(),
        budget_satang,
        spent_satang,
        left_satang,
        income_satang,
        debt_paid_satang,
        own_transfer_satang,
        provisional_satang,
        statement_through: ctx.statement_through.map(str::to_string),
        history,
        payees,
        transactions: txs_out,
    }
}

/// A K PLUS alert is dropped once a statement of the same account covers it.
fn drop_alerts_in_statements(
    inputs: Vec<LedgerInputTx>,
    cutoffs: &HashMap<String, String>,
) -> Vec<LedgerInputTx> {
    let posted: Vec<(String, i64, i64)> = inputs
        .iter()
        .filter(|t| !t.provisional)
        .filter_map(|t| {
            let at = timestamp(&t.occurred_at)?;
            Some((t.account_tail.clone(), t.amount_satang, at))
        })
        .collect();
    let in_statement = |tx: &LedgerInputTx| {
        timestamp(&tx.occurred_at).is_some_and(|at| {
            posted.iter().any(|(tail, amount, posted_at)| {
                *tail == tx.account_tail
                    && *amount == tx.amount_satang
                    && at.abs_diff(*posted_at) <= SAME_TX_WINDOW_SECS
            })
        })
    };
    inputs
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
            match tx.occurred_at.get(..10).unwrap_or("").cmp(cutoff.as_str()) {
                Ordering::Greater => true,
                Ordering::Less => false,
                // A statement can be downloaded partway through its last day.
                Ordering::Equal => !in_statement(tx),
            }
        })
        .collect()
}

fn timestamp(iso: &str) -> Option<i64> {
    DateTime::parse_from_rfc3339(iso)
        .ok()
        .map(|dt| dt.timestamp())
}

fn detect_own_transfer_pairs(txs: &[LedgerInputTx]) -> HashSet<usize> {
    let timestamps: Vec<Option<i64>> = txs.iter().map(|t| timestamp(&t.occurred_at)).collect();
    let mut candidates: Vec<(i64, usize, usize)> = Vec::new();
    for (i, a) in txs.iter().enumerate() {
        if a.amount_satang >= 0 || a.kind == "reversal" {
            continue;
        }
        let Some(ta) = timestamps[i] else { continue };
        let Some(target_in) = a.amount_satang.checked_neg() else {
            continue;
        };
        for (j, b) in txs.iter().enumerate() {
            if b.amount_satang != target_in
                || b.kind == "reversal"
                || b.account_tail == a.account_tail
            {
                continue;
            }
            let Some(tb) = timestamps[j] else { continue };
            let diff = ta.saturating_sub(tb).saturating_abs();
            if diff <= PAIR_WINDOW_SECS {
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

fn resolve_tx(ctx: &LedgerContext<'_>, raw: LedgerInputTx, paired_own: bool) -> ResolvedTx {
    let is_own = paired_own || raw.kind == "own_in" || raw.kind == "own_out";
    let default_treatment = if is_own {
        TxTreatment::NotSpending
    } else if normalize_payee(&raw.name) == "kbank card" {
        TxTreatment::Debt
    } else if raw.kind == "reversal" {
        TxTreatment::Spend
    } else if raw.amount_satang > 0 {
        TxTreatment::Income
    } else {
        TxTreatment::Spend
    };

    let rule = ctx.rules.get(&normalize_payee(&raw.name));
    let ov = ctx.overrides.get(&raw.id);

    let treatment = ov
        .and_then(|o| o.treatment)
        .or_else(|| {
            if default_treatment == TxTreatment::Income {
                None
            } else {
                rule.map(|r| r.treatment)
            }
        })
        .unwrap_or(default_treatment);

    let raw_space = ov
        .and_then(|o| o.space.as_deref())
        .or_else(|| rule.and_then(|r| r.space.as_deref()))
        .unwrap_or("personal");
    let space = if raw_space == "personal" || ctx.active_projects.contains(raw_space) {
        raw_space.to_string()
    } else {
        "personal".to_string()
    };

    let month = raw.occurred_at.get(..7).unwrap_or("").to_string();
    ResolvedTx {
        raw,
        month,
        is_own,
        treatment,
        space,
    }
}

fn compute_budget_for_space(
    space: &str,
    active_projects: &HashSet<String>,
    budgets: &HashMap<String, i64>,
) -> Option<i64> {
    if space == "all" {
        let mut found = false;
        let mut sum = 0i64;
        for (k, v) in budgets {
            if (k == "personal" || active_projects.contains(k)) && *v > 0 {
                found = true;
                sum = sum.saturating_add(*v);
            }
        }
        found.then_some(sum)
    } else {
        budgets.get(space).copied().filter(|v| *v > 0)
    }
}
