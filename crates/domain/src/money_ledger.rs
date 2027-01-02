use crate::money_ledger_types::{
    LedgerContext, LedgerInputTx, MoneyHistoryPoint, MoneyMonthPayee, MoneyMonthTx, MoneyMonthView,
    TxOverride, TxTreatment,
};
use crate::money_notif::normalize_payee;
use crate::money_owe::{
    MoneyOwe, OweKind, TxOweView, compute_contact_balances, effective_tx_amount,
};
use crate::money_pairing::detect_own_transfer_pairs;
use crate::money_remap::{drop_alerts_with_remap, resolve_effective_overrides};
use chrono::{DateTime, Datelike, NaiveDate};
use std::cmp::Reverse;
use std::collections::{BTreeMap, HashMap, HashSet};

const HISTORY_MONTH_COUNT: usize = 6;

pub(crate) struct ResolvedTx {
    pub(crate) raw: LedgerInputTx,
    pub(crate) month: String,
    pub(crate) is_own: bool,
    pub(crate) treatment: TxTreatment,
    pub(crate) space: String,
}

pub(crate) fn prepare_ledger<'a>(
    ctx: &'a LedgerContext<'a>,
    inputs: Vec<LedgerInputTx>,
) -> (HashMap<String, Vec<&'a MoneyOwe>>, Vec<ResolvedTx>) {
    let (kept, remapped) = drop_alerts_with_remap(inputs, ctx.statement_cutoffs);
    let effective_overrides = resolve_effective_overrides(ctx.overrides, &remapped);

    let mut owes_by_tx: HashMap<String, Vec<&'a MoneyOwe>> = HashMap::new();
    for owe in ctx.owes {
        if let Some(tx_id) = owe.tx_id.as_deref() {
            let eff = remapped
                .get(tx_id)
                .cloned()
                .unwrap_or_else(|| tx_id.to_string());
            owes_by_tx.entry(eff).or_default().push(owe);
        }
    }
    let paired_own = detect_own_transfer_pairs(&kept);
    let resolved = kept
        .into_iter()
        .enumerate()
        .map(|(i, raw)| resolve_tx(ctx, &effective_overrides, raw, paired_own.contains(&i)))
        .collect();
    (owes_by_tx, resolved)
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
    let (owes_by_tx, resolved) = prepare_ledger(ctx, inputs);
    let contact_names: HashMap<&str, &str> = ctx
        .contacts
        .iter()
        .map(|c| (c.id.as_str(), c.name.as_str()))
        .collect();
    let (_, owed_to_me_satang, i_owe_satang) = compute_contact_balances(ctx.contacts, ctx.owes);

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
        let tx_owes = owes_by_tx
            .get(r.raw.id.as_str())
            .map(Vec::as_slice)
            .unwrap_or(&[]);
        let my_amount_satang = effective_tx_amount(r.raw.amount_satang, tx_owes);

        if let Some(bucket) = history_map.get_mut(&r.month)
            && r.treatment == TxTreatment::Spend
        {
            *bucket = bucket.saturating_add(my_amount_satang.saturating_neg());
        }
        if r.month != ctx.month {
            continue;
        }
        match r.treatment {
            TxTreatment::Spend => {
                let delta = my_amount_satang.saturating_neg();
                spent_satang = spent_satang.saturating_add(delta);
                if r.raw.provisional {
                    provisional_satang = provisional_satang.saturating_add(delta);
                }
                if delta != 0 {
                    let entry = payee_map.entry(r.raw.name.clone()).or_insert((0, 0));
                    entry.1 = entry.1.saturating_add(delta);
                    if my_amount_satang < 0 {
                        entry.0 += 1;
                    }
                }
            }
            TxTreatment::Debt => {
                debt_paid_satang =
                    debt_paid_satang.saturating_add(my_amount_satang.saturating_neg());
            }
            TxTreatment::NotSpending => {
                if r.is_own && r.raw.amount_satang < 0 {
                    own_transfer_satang =
                        own_transfer_satang.saturating_add(r.raw.amount_satang.saturating_neg());
                }
            }
            TxTreatment::Income => {
                income_satang = income_satang.saturating_add(my_amount_satang);
            }
        }
        let owe_views: Vec<TxOweView> = tx_owes
            .iter()
            .map(|o| TxOweView {
                id: o.id.clone(),
                contact_id: o.contact_id.clone(),
                contact_name: contact_names
                    .get(o.contact_id.as_str())
                    .copied()
                    .unwrap_or("")
                    .to_string(),
                kind: o.kind.as_str().to_string(),
                amount_satang: o.amount_satang,
            })
            .collect();
        txs_out.push(MoneyMonthTx {
            id: r.raw.id,
            occurred_at: r.raw.occurred_at,
            amount_satang: r.raw.amount_satang,
            my_amount_satang,
            name: r.raw.name,
            note: r.raw.note,
            treatment: r.treatment.as_str().to_string(),
            space: r.space,
            provisional: r.raw.provisional,
            owes: owe_views,
        });
    }

    // Apply `i_owe` entries (someone paid for the owner) as spending on occurred_on in `space`.
    for owe in ctx.owes {
        if owe.kind != OweKind::IOwe || owe.tx_id.is_some() {
            continue;
        }
        let space = normalize_space(owe.space.as_deref(), ctx.active_projects);
        if ctx.space != "all" && ctx.space != space {
            continue;
        }
        let month = owe.occurred_on.get(..7).unwrap_or("");
        if let Some(bucket) = history_map.get_mut(month) {
            *bucket = bucket.saturating_add(owe.amount_satang);
        }
        if month == ctx.month {
            spent_satang = spent_satang.saturating_add(owe.amount_satang);
            let name = contact_names
                .get(owe.contact_id.as_str())
                .copied()
                .unwrap_or("Contact");
            let entry = payee_map.entry(name.to_string()).or_insert((0, 0));
            entry.1 = entry.1.saturating_add(owe.amount_satang);
            entry.0 += 1;
        }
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
        owed_to_me_satang,
        i_owe_satang,
        statement_through: ctx.statement_through.map(str::to_string),
        history,
        payees,
        transactions: txs_out,
    }
}

pub(crate) fn timestamp(iso: &str) -> Option<i64> {
    DateTime::parse_from_rfc3339(iso)
        .ok()
        .map(|dt| dt.timestamp())
}

fn normalize_space(raw: Option<&str>, active_projects: &HashSet<String>) -> String {
    let raw_space = raw.unwrap_or("personal");
    if raw_space == "personal" || active_projects.contains(raw_space) {
        raw_space.to_string()
    } else {
        "personal".to_string()
    }
}

fn resolve_tx(
    ctx: &LedgerContext<'_>,
    overrides: &HashMap<String, &TxOverride>,
    raw: LedgerInputTx,
    paired_own: bool,
) -> ResolvedTx {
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
    let ov = overrides.get(&raw.id).copied();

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

    let space = normalize_space(
        ov.and_then(|o| o.space.as_deref())
            .or_else(|| rule.and_then(|r| r.space.as_deref())),
        ctx.active_projects,
    );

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
    if space != "all" {
        return budgets.get(space).copied().filter(|v| *v > 0);
    }
    let vals: Vec<i64> = budgets
        .iter()
        .filter(|(k, v)| (**k == "personal" || active_projects.contains(*k)) && **v > 0)
        .map(|(_, v)| *v)
        .collect();
    (!vals.is_empty()).then(|| vals.into_iter().fold(0i64, i64::saturating_add))
}
