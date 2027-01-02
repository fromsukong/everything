//! Pure savings computation reusing the money ledger's remap, override, owe, and transfer logic.

use crate::models::local_day_bkk;
use crate::money_ledger::prepare_ledger;
use crate::money_ledger_types::{LedgerContext, LedgerInputTx, MoneySavedSummary, TxTreatment};
use crate::money_owe::{OweKind, effective_tx_amount};

fn tx_day_owned(occurred_at: &str) -> String {
    local_day_bkk(occurred_at).unwrap_or_else(|_| occurred_at.get(..10).unwrap_or("").to_string())
}

/// Computes money kept since `start_date` (inclusive, Asia/Bangkok `YYYY-MM-DD`):
/// `income (own part) - spend (own part) - debt paid - unlinked i_owe entries`.
/// Own transfers and dropped provisional alerts are excluded identically to `compute_money_month`.
pub fn compute_money_saved_since(
    ctx: &LedgerContext<'_>,
    inputs: Vec<LedgerInputTx>,
    start_date: &str,
) -> MoneySavedSummary {
    let (owes_by_tx, resolved) = prepare_ledger(ctx, inputs);

    let mut income_satang = 0i64;
    let mut spend_satang = 0i64;
    let mut debt_paid_satang = 0i64;
    let mut has_tx = false;

    for r in resolved {
        let day = tx_day_owned(&r.raw.occurred_at);
        if day.as_str() < start_date {
            continue;
        }
        has_tx = true;
        let tx_owes = owes_by_tx
            .get(r.raw.id.as_str())
            .map(Vec::as_slice)
            .unwrap_or(&[]);
        let my_amount_satang = effective_tx_amount(r.raw.amount_satang, tx_owes);

        match r.treatment {
            TxTreatment::Income => {
                income_satang = income_satang.saturating_add(my_amount_satang);
            }
            TxTreatment::Spend => {
                spend_satang = spend_satang.saturating_add(my_amount_satang.saturating_neg());
            }
            TxTreatment::Debt => {
                debt_paid_satang =
                    debt_paid_satang.saturating_add(my_amount_satang.saturating_neg());
            }
            TxTreatment::NotSpending => {}
        }
    }

    let mut unlinked_i_owe = 0i64;
    for owe in ctx.owes {
        if owe.kind != OweKind::IOwe || owe.tx_id.is_some() {
            continue;
        }
        if owe.occurred_on.as_str() >= start_date {
            has_tx = true;
            unlinked_i_owe = unlinked_i_owe.saturating_add(owe.amount_satang);
        }
    }

    let kept_satang = income_satang
        .saturating_sub(spend_satang)
        .saturating_sub(debt_paid_satang)
        .saturating_sub(unlinked_i_owe);

    MoneySavedSummary {
        kept_satang,
        has_tx,
        statement_through: ctx.statement_through.map(str::to_string),
    }
}
