use crate::error::AppError;
use crate::features::contacts::dto::{MeetingView, PutMeetingBody};
use crate::features::contacts::meeting_repo;
use crate::features::contacts::validate::{
    MAX_ID_CHARS, MAX_MEETING_NOTE_CHARS, today_bkk, validate_meeting_date, validate_required,
    validate_text_patch,
};
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn put_meeting(
    state: &AppState,
    raw_contact_id: &str,
    raw_meeting_id: &str,
    body: PutMeetingBody,
) -> Result<MeetingView, AppError> {
    let contact_id = validate_required(raw_contact_id, "contactId", MAX_ID_CHARS)?;
    let meeting_id = validate_required(raw_meeting_id, "meetingId", MAX_ID_CHARS)?;
    let today = today_bkk()?;
    let date = validate_meeting_date(&body.date, &today)?;
    let note = validate_text_patch(body.note, "note", MAX_MEETING_NOTE_CHARS, true)?;
    let now = now_iso();
    state
        .write(move |conn| {
            let saved =
                meeting_repo::upsert_meeting(conn, &meeting_id, &contact_id, &date, note, &now)?;
            Ok(MeetingView {
                id: saved.id,
                contact_id: saved.contact_id,
                date: saved.occurred_at,
                note: if saved.summary.is_empty() {
                    None
                } else {
                    Some(saved.summary)
                },
            })
        })
        .await
}

pub async fn delete_meeting(
    state: &AppState,
    raw_contact_id: &str,
    raw_meeting_id: &str,
) -> Result<(), AppError> {
    let contact_id = validate_required(raw_contact_id, "contactId", MAX_ID_CHARS)?;
    let meeting_id = validate_required(raw_meeting_id, "meetingId", MAX_ID_CHARS)?;
    let now = now_iso();
    state
        .write(move |conn| meeting_repo::soft_delete_meeting(conn, &meeting_id, &contact_id, &now))
        .await
}
