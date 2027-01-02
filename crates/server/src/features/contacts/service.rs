use crate::error::AppError;
use crate::features::contacts::dto::PutContactBody;
use crate::features::contacts::repo::{self, ContactRecord};
use crate::features::contacts::time_repo;
use crate::features::contacts::time_service;
use crate::features::contacts::validate::{
    MAX_HOW_MET_CHARS, MAX_ID_CHARS, MAX_NAME_CHARS, MAX_NOTE_CHARS, MAX_RELATIONSHIP_CHARS,
    validate_birthday_patch, validate_date_patch, validate_required, validate_text_patch,
};
use crate::features::money::owes_repo;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};
use everything_domain::{
    Contact, ContactTimeSummary, ContactView, compute_contact_balances, contact_balance_delta,
    contact_time_summary,
};
use std::collections::HashMap;

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

fn apply_patch(base: Option<String>, patch: Option<Option<String>>) -> Option<String> {
    patch.unwrap_or(base)
}

fn build_view(rec: ContactRecord, balance_satang: i64, summary: ContactTimeSummary) -> ContactView {
    let has_photo = rec.photo_updated_at.is_some();
    ContactView {
        id: rec.id,
        name: rec.name,
        note: rec.note,
        balance_satang,
        relationship: rec.relationship,
        how_met: rec.how_met,
        first_met_on: rec.first_met_on,
        birthday: rec.birthday,
        has_photo,
        photo_updated_at: rec.photo_updated_at,
        last_met_on: summary.last_met_on,
        minutes_together_90d: summary.minutes_together_90d,
    }
}

pub async fn list_contacts(state: &AppState) -> Result<Vec<ContactView>, AppError> {
    let (today, now_ms) = time_service::now_context()?;
    state
        .read(move |conn| {
            let records = repo::list_contact_records(conn)?;
            let owes = owes_repo::list_active_owes(conn, None)?;
            let entries = time_repo::load_contact_entries(conn, today, now_ms)?;
            let contacts: Vec<Contact> = records
                .iter()
                .map(|r| Contact {
                    id: r.id.clone(),
                    name: r.name.clone(),
                    note: r.note.clone(),
                })
                .collect();
            let (base_views, _, _) = compute_contact_balances(&contacts, &owes);
            let balances: HashMap<String, i64> = base_views
                .into_iter()
                .map(|v| (v.id, v.balance_satang))
                .collect();
            let mut views = Vec::with_capacity(records.len());
            for rec in records {
                let summary = contact_time_summary(&entries, &rec.id, today);
                let balance = balances.get(&rec.id).copied().unwrap_or(0);
                views.push(build_view(rec, balance, summary));
            }
            Ok(views)
        })
        .await
}

pub async fn put_contact(
    state: &AppState,
    raw_id: &str,
    body: PutContactBody,
) -> Result<ContactView, AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    let name = validate_required(&body.name, "name", MAX_NAME_CHARS)?;
    let note_patch = validate_text_patch(body.note, "note", MAX_NOTE_CHARS, true)?;
    let relationship_patch = validate_text_patch(
        body.relationship,
        "relationship",
        MAX_RELATIONSHIP_CHARS,
        false,
    )?;
    let how_patch = validate_text_patch(body.how_met, "howMet", MAX_HOW_MET_CHARS, true)?;
    let first_patch = validate_date_patch(body.first_met_on, "firstMetOn")?;
    let birthday_patch = validate_birthday_patch(body.birthday)?;
    let now = now_iso();
    let (today, now_ms) = time_service::now_context()?;
    state
        .write(move |conn| {
            let existing = repo::load_contact_any(conn, &id)?;
            let base = existing.unwrap_or(ContactRecord {
                id: id.clone(),
                name: String::new(),
                note: None,
                relationship: None,
                how_met: None,
                first_met_on: None,
                birthday: None,
                photo_updated_at: None,
            });
            let rec = ContactRecord {
                id: id.clone(),
                name,
                note: apply_patch(base.note, note_patch),
                relationship: apply_patch(base.relationship, relationship_patch),
                how_met: apply_patch(base.how_met, how_patch),
                first_met_on: apply_patch(base.first_met_on, first_patch),
                birthday: apply_patch(base.birthday, birthday_patch),
                photo_updated_at: base.photo_updated_at,
            };
            repo::upsert_contact_record(conn, &rec, &now)?;
            let owes = owes_repo::list_active_owes(conn, Some(&id))?;
            let balance = owes.iter().fold(0i64, |acc, o| {
                acc.saturating_add(contact_balance_delta(o.kind, o.amount_satang))
            });
            let entries = time_repo::load_contact_entries(conn, today, now_ms)?;
            let summary = contact_time_summary(&entries, &id, today);
            Ok(build_view(rec, balance, summary))
        })
        .await
}

pub async fn delete_contact(state: &AppState, raw_id: &str) -> Result<(), AppError> {
    let id = validate_required(raw_id, "id", MAX_ID_CHARS)?;
    let now = now_iso();
    state
        .write(move |conn| {
            if !repo::contact_exists(conn, &id)? {
                return Err(AppError::NotFound("contact not found".to_string()));
            }
            let owes = owes_repo::list_active_owes(conn, Some(&id))?;
            let balance = owes.iter().fold(0i64, |acc, o| {
                acc.saturating_add(contact_balance_delta(o.kind, o.amount_satang))
            });
            if balance != 0 {
                return Err(AppError::Conflict(
                    "contact balance is not zero".to_string(),
                ));
            }
            repo::soft_delete_contact(conn, &id, &now)?;
            Ok(())
        })
        .await
}
