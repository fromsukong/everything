use crate::error::AppError;

#[derive(Debug, Clone, Copy)]
pub struct StatusFilter {
    pub inbox: bool,
    pub todo: bool,
    pub doing: bool,
    pub done: bool,
    pub archived: bool,
}

impl StatusFilter {
    pub const fn empty() -> Self {
        Self {
            inbox: false,
            todo: false,
            doing: false,
            done: false,
            archived: false,
        }
    }

    pub const fn default_open() -> Self {
        Self {
            inbox: true,
            todo: true,
            doing: true,
            done: false,
            archived: false,
        }
    }

    pub const fn all() -> Self {
        Self {
            inbox: true,
            todo: true,
            doing: true,
            done: true,
            archived: true,
        }
    }
}

pub fn parse_status_filter(raw: Option<&str>) -> Result<StatusFilter, AppError> {
    let Some(text) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(StatusFilter::default_open());
    };
    if text.eq_ignore_ascii_case("all") {
        return Ok(StatusFilter::all());
    }
    let mut filter = StatusFilter::empty();
    for part in text.split(',') {
        let token = part.trim().to_ascii_lowercase();
        match token.as_str() {
            "inbox" => filter.inbox = true,
            "todo" => filter.todo = true,
            "doing" => filter.doing = true,
            "done" => filter.done = true,
            "archived" => filter.archived = true,
            _ => {
                return Err(AppError::BadRequest(format!(
                    "invalid status filter value: {token}"
                )));
            }
        }
    }
    Ok(filter)
}
