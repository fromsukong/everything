use crate::error::AppError;
use crate::features::money::contacts_dto::{
    MAX_ID_CHARS, MAX_NAME_CHARS, MAX_NOTE_CHARS, MAX_OWE_SATANG, PutContactBody, PutOweBody,
    validate_date, validate_optional_text, validate_required,
};
use crate::features::money::{contacts_repo, month_tx_repo, rules_repo};
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};
use everything_domain::{
    Contact, ContactView, MoneyOwe, OweKind, compute_contact_balances, contact_balance_delta,
    drop_alerts_with_remap, validate_owe_against_tx,
};
use std::collections::HashMap;

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn list_contacts(state: &AppState) -> Result<Vec<ContactView>, AppError> {
    state
        .read(|conn| {
            let contacts = contacts_repo::list_active_contacts(conn)?;
            let owes = contacts_repo::list_active_owes(conn, None)?;
            let (views, _, _) = compute_contact_balances(&contacts, &owes);
            Ok(views)
        })
        .await
}

pub async fn put_contact(
    state: &AppState,
    id: &str,
    body: PutContactBody,
) -> Result<ContactView, AppError> {
    let contact = Contact {
        id: validate_required(id, "id", MAX_ID_CHARS)?,
        name: validate_required(&body.name, "name", MAX_NAME_CHARS)?,
        note: validate_optional_text(body.note.as_deref(), "note", MAX_NOTE_CHARS)?,
    };
    let now = now_iso();
    state
        .write(move |conn| {
            contacts_repo::upsert_contact(conn, &contact, &now)?;
            let owes = contacts_repo::list_active_owes(conn, Some(&contact.id))?;
            let balance_satang = owes.iter().fold(0i64, |acc, o| {
                acc.saturating_add(contact_balance_delta(o.kind, o.amount_satang))
            });
            Ok(ContactView {
                id: contact.id,
                name: contact.name,
                note: contact.note,
                balance_satang,
            })
        })
        .await
}

pub async fn delete_contact(state: &AppState, id: &str) -> Result<(), AppError> {
    let id = validate_required(id, "id", MAX_ID_CHARS)?;
    let now = now_iso();
    state
        .write(move |conn| {
            if !contacts_repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            let owes = contacts_repo::list_active_owes(conn, Some(&id))?;
            let balance = owes.iter().fold(0i64, |acc, o| {
                acc.saturating_add(contact_balance_delta(o.kind, o.amount_satang))
            });
            if balance != 0 {
                return Err(AppError::Conflict(
                    "contact balance is not zero".to_string(),
                ));
            }
            contacts_repo::soft_delete_contact(conn, &id, &now)?;
            Ok(())
        })
        .await
}

pub async fn list_owes(
    state: &AppState,
    contact_id: Option<&str>,
) -> Result<Vec<MoneyOwe>, AppError> {
    let filter = contact_id
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| validate_required(s, "contactId", MAX_ID_CHARS))
        .transpose()?;
    state
        .read(move |conn| contacts_repo::list_active_owes(conn, filter.as_deref()))
        .await
}

pub async fn put_owe(state: &AppState, id: &str, body: PutOweBody) -> Result<MoneyOwe, AppError> {
    let kind = OweKind::parse(&body.kind).ok_or_else(|| {
        AppError::BadRequest("kind must be they_owe, i_owe, they_paid, or i_paid".to_string())
    })?;
    if !(1..=MAX_OWE_SATANG).contains(&body.amount_satang) {
        return Err(AppError::BadRequest("amountSatang must be > 0".to_string()));
    }
    let tx_id = validate_optional_text(body.tx_id.as_deref(), "txId", MAX_ID_CHARS)?;
    if kind == OweKind::IOwe && tx_id.is_some() {
        return Err(AppError::BadRequest(
            "i_owe cannot be attached to a transaction".to_string(),
        ));
    }
    let space = validate_optional_text(body.space.as_deref(), "space", MAX_ID_CHARS)?;
    if space.as_deref() == Some("all") {
        return Err(AppError::BadRequest("invalid space".to_string()));
    }
    let owe = MoneyOwe {
        id: validate_required(id, "id", MAX_ID_CHARS)?,
        contact_id: validate_required(&body.contact_id, "contactId", MAX_ID_CHARS)?,
        kind,
        amount_satang: body.amount_satang,
        tx_id,
        occurred_on: validate_date(&body.occurred_on)?,
        note: validate_optional_text(body.note.as_deref(), "note", MAX_NOTE_CHARS)?,
        space,
    };
    let now = now_iso();
    state
        .write(move |conn| {
            if !contacts_repo::contact_exists(conn, &owe.contact_id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            if let Some(sp) = owe.space.as_deref()
                && sp != "personal"
                && !rules_repo::is_active_project(conn, sp)?
            {
                return Err(AppError::BadRequest("invalid space".to_string()));
            }
            if let Some(target_tx) = owe.tx_id.as_deref() {
                let mut txs = Vec::new();
                let mut cutoffs = HashMap::new();
                month_tx_repo::load_statement_txs(conn, &mut txs, &mut cutoffs)?;
                month_tx_repo::load_alert_txs(conn, &mut txs)?;
                let raw_amount = txs
                    .iter()
                    .find(|t| t.id == target_tx)
                    .map(|t| t.amount_satang);
                let (kept, remapped) = drop_alerts_with_remap(txs, &cutoffs);
                let eff_tx = remapped
                    .get(target_tx)
                    .map(String::as_str)
                    .unwrap_or(target_tx);
                let tx_amount = kept
                    .iter()
                    .find(|t| t.id == eff_tx)
                    .map(|t| t.amount_satang)
                    .or(raw_amount)
                    .ok_or_else(|| AppError::NotFound("transaction not found".to_string()))?;
                let all_owes = contacts_repo::list_active_owes(conn, None)?;
                let existing: Vec<&MoneyOwe> = all_owes
                    .iter()
                    .filter(|o| {
                        o.tx_id
                            .as_deref()
                            .map(|id| remapped.get(id).map(String::as_str).unwrap_or(id))
                            == Some(eff_tx)
                    })
                    .collect();
                validate_owe_against_tx(owe.kind, owe.amount_satang, tx_amount, &existing, &owe.id)
                    .map_err(|e| AppError::BadRequest(e.message().to_string()))?;
            }
            contacts_repo::upsert_owe(conn, &owe, &now)?;
            Ok(owe)
        })
        .await
}

pub async fn delete_owe(state: &AppState, id: &str) -> Result<(), AppError> {
    let id = validate_required(id, "id", MAX_ID_CHARS)?;
    let now = now_iso();
    let found = state
        .write(move |conn| contacts_repo::soft_delete_owe(conn, &id, &now))
        .await?;
    if !found {
        return Err(AppError::NotFound("owe not found".to_string()));
    }
    Ok(())
}
