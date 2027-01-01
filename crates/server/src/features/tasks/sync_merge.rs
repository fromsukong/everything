use everything_domain::{ExternalTaskUpsert, Task, TaskStatus};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub(super) struct ExternalSnapshot {
    pub title: String,
    pub notes: Option<String>,
    pub closed: bool,
}

impl ExternalSnapshot {
    pub fn from_item(item: &ExternalTaskUpsert) -> Self {
        Self {
            title: item.title.clone(),
            notes: item.notes.clone(),
            closed: item.status == TaskStatus::Done,
        }
    }
}

pub(super) struct MergedFields<'a> {
    pub title: &'a str,
    pub notes: Option<&'a str>,
    pub status: TaskStatus,
    pub para_item_id: Option<&'a str>,
    pub external_url: &'a str,
}

pub(super) fn merge_fields<'a>(
    current: &'a Task,
    item: &'a ExternalTaskUpsert,
    snapshot: Option<&ExternalSnapshot>,
    remote_closed: bool,
) -> MergedFields<'a> {
    let (title, notes, status) = match snapshot {
        None => {
            let next_status = if remote_closed && current.status != TaskStatus::Archived {
                TaskStatus::Done
            } else {
                current.status
            };
            (
                current.title.as_str(),
                current.notes.as_deref(),
                next_status,
            )
        }
        Some(snap) => {
            let title = if item.title != snap.title && current.title == snap.title {
                item.title.as_str()
            } else {
                current.title.as_str()
            };
            let notes = if item.notes != snap.notes && current.notes == snap.notes {
                item.notes.as_deref()
            } else {
                current.notes.as_deref()
            };
            let status = if current.status == TaskStatus::Archived {
                TaskStatus::Archived
            } else if remote_closed != snap.closed {
                if remote_closed {
                    TaskStatus::Done
                } else if current.status == TaskStatus::Done {
                    TaskStatus::Todo
                } else {
                    current.status
                }
            } else {
                current.status
            };
            (title, notes, status)
        }
    };
    let para_item_id = current
        .para_item_id
        .as_deref()
        .or(item.para_item_id.as_deref());
    MergedFields {
        title,
        notes,
        status,
        para_item_id,
        external_url: item.external_url.as_str(),
    }
}
