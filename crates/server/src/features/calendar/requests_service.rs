use crate::error::AppError;
use crate::features::calendar::device_validate::validate_device_id;
use crate::features::calendar::people_dto::{
    CalendarEventRequestDto, EventPersonDto, EventRequestResultBody, EventRequestsQuery,
    PutEventPeopleBody, PutEventRequestBody, ValidatedEventRequest,
};
use crate::features::calendar::people_validate::{
    parse_calendar_key, parse_start_iso_ms, validate_contact_ids, validate_date, validate_duration,
    validate_id, validate_repeat, validate_start_time, validate_status_filter, validate_title,
};
use crate::features::calendar::{people_repo, requests_repo};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn put_event_people(
    state: &AppState,
    body: PutEventPeopleBody,
) -> Result<Vec<EventPersonDto>, AppError> {
    let key = parse_calendar_key(&body.calendar_key)?;
    if body.event_id < 0 {
        return Err(AppError::BadRequest(
            "eventId must be non-negative".to_string(),
        ));
    }
    let (start_iso, fallback_ms) = parse_start_iso_ms(&body.start_iso)?;
    let contact_ids = validate_contact_ids(body.contact_ids)?;
    let now = now_iso();
    state
        .write(move |conn| {
            let begin_ms =
                people_repo::resolve_begin_ms(conn, &key, body.event_id, &start_iso, fallback_ms)?;
            people_repo::replace_event_people(
                conn,
                &key,
                body.event_id,
                begin_ms,
                &contact_ids,
                &now,
            )
        })
        .await
}

pub async fn put_event_request(
    state: &AppState,
    id: &str,
    body: PutEventRequestBody,
) -> Result<CalendarEventRequestDto, AppError> {
    let id = validate_id(id, "id")?;
    let key = parse_calendar_key(&body.calendar_key)?;
    let req = ValidatedEventRequest {
        id,
        device_id: key.device_id,
        calendar_id: key.calendar_id,
        calendar_key: key.calendar_key,
        title: validate_title(&body.title)?,
        date: validate_date(&body.date, "date")?,
        start_time: validate_start_time(&body.start_time)?,
        duration_minutes: validate_duration(body.duration_minutes)?,
        repeat: validate_repeat(body.repeat.as_deref())?,
        contact_ids: validate_contact_ids(body.contact_ids)?,
    };
    let now = now_iso();
    state
        .write(move |conn| requests_repo::put_request(conn, &req, &now))
        .await
}

pub async fn list_event_requests(
    state: &AppState,
    token: &VerifiedToken,
    query: EventRequestsQuery,
) -> Result<Vec<CalendarEventRequestDto>, AppError> {
    let status = validate_status_filter(query.status.as_deref())?;
    let device_id = query
        .device_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(validate_device_id)
        .transpose()?;
    if let Some(dev) = device_id.as_deref() {
        token.require_bound_device(dev)?;
    }
    let from = query
        .from
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| validate_date(s, "from"))
        .transpose()?;
    let to = query
        .to
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| validate_date(s, "to"))
        .transpose()?;
    state
        .read(move |conn| {
            requests_repo::list_requests(
                conn,
                status.as_deref(),
                device_id.as_deref(),
                from.as_deref(),
                to.as_deref(),
            )
        })
        .await
}

pub async fn cancel_event_request(
    state: &AppState,
    id: &str,
) -> Result<CalendarEventRequestDto, AppError> {
    let id = validate_id(id, "id")?;
    let now = now_iso();
    state
        .write(move |conn| requests_repo::cancel_request(conn, &id, &now))
        .await
}

pub async fn record_event_request_result(
    state: &AppState,
    token: &VerifiedToken,
    id: &str,
    body: EventRequestResultBody,
) -> Result<CalendarEventRequestDto, AppError> {
    let id = validate_id(id, "id")?;
    let status = match body.status.trim() {
        "created" => {
            match body.event_id {
                Some(ev_id) if ev_id >= 0 => {}
                _ => {
                    return Err(AppError::BadRequest(
                        "eventId must be non-negative when status is created".to_string(),
                    ));
                }
            }
            "created".to_string()
        }
        "failed" => "failed".to_string(),
        _ => {
            return Err(AppError::BadRequest(
                "status must be created or failed".to_string(),
            ));
        }
    };
    let event_id = if status == "created" {
        body.event_id
    } else {
        None
    };
    let bound_device = token.bound_device_id.clone();
    let now = now_iso();
    state
        .write(move |conn| {
            requests_repo::record_request_result(
                conn,
                &id,
                &status,
                event_id,
                bound_device.as_deref(),
                &now,
            )
        })
        .await
}
