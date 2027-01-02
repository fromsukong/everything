use crate::error::AppError;
use crate::features::calendar::device_dto::DeviceCalendarEventDto;
use crate::features::calendar::people_dto::EventPersonDto;
use rusqlite::{Connection, params};
use std::collections::{HashMap, HashSet};

type TaggedPersonRow = (i64, String, EventPersonDto);

pub fn attach_people_to_events(
    conn: &Connection,
    events: &mut [(DeviceCalendarEventDto, i64)],
) -> Result<(), AppError> {
    if events.is_empty() {
        return Ok(());
    }
    let pairs: HashSet<(String, i64)> = events
        .iter()
        .map(|(ev, _)| (ev.calendar_key.clone(), ev.event_id))
        .collect();
    let mut counts: HashMap<(String, i64), i64> = HashMap::with_capacity(pairs.len());
    let mut exact: HashMap<(String, i64, i64), Vec<EventPersonDto>> = HashMap::new();
    let mut by_ev: HashMap<(String, i64), Vec<TaggedPersonRow>> = HashMap::new();
    let mut count_stmt = conn.prepare_cached(
        "SELECT COUNT(DISTINCT begin_ms) FROM device_calendar_events
         WHERE (device_id || ':' || calendar_id) = ?1 AND event_id = ?2 AND deleted_at IS NULL",
    )?;
    let mut p_stmt = conn.prepare_cached(
        "SELECT p.begin_ms, p.updated_at, p.contact_id, c.display_name
         FROM calendar_event_people p
         INNER JOIN contacts c ON c.id = p.contact_id AND c.deleted_at IS NULL
         WHERE p.calendar_key = ?1 AND p.event_id = ?2 AND p.deleted_at IS NULL
         ORDER BY LOWER(c.display_name) ASC, p.contact_id ASC",
    )?;
    for (cal_key, ev_id) in &pairs {
        let count: i64 = count_stmt.query_row(params![cal_key, ev_id], |r| r.get(0))?;
        counts.insert((cal_key.clone(), *ev_id), count);
        let rows = p_stmt.query_map(params![cal_key, ev_id], |r| {
            Ok((
                r.get(0)?,
                r.get(1)?,
                EventPersonDto {
                    contact_id: r.get(2)?,
                    name: r.get(3)?,
                },
            ))
        })?;
        for row in rows {
            let (bms, upd, person): TaggedPersonRow = row?;
            exact
                .entry((cal_key.clone(), *ev_id, bms))
                .or_default()
                .push(person.clone());
            by_ev
                .entry((cal_key.clone(), *ev_id))
                .or_default()
                .push((bms, upd, person));
        }
    }
    for (ev, bms) in events.iter_mut() {
        if let Some(people) = exact.get(&(ev.calendar_key.clone(), ev.event_id, *bms)) {
            ev.people = people.clone();
        } else if counts.get(&(ev.calendar_key.clone(), ev.event_id)).copied() == Some(1)
            && let Some(cands) = by_ev.get(&(ev.calendar_key.clone(), ev.event_id))
            && let Some((latest, _, _)) = cands.iter().max_by(|a, b| a.1.cmp(&b.1))
        {
            ev.people = cands
                .iter()
                .filter(|(b, _, _)| b == latest)
                .map(|(_, _, p)| p.clone())
                .collect();
        }
    }
    Ok(())
}
