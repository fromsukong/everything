//! Pure goal models and serde contracts.

use crate::habits::StreakUnit;
use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum GoalStatus {
    Active,
    Done,
    Dropped,
}

impl GoalStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Active => "active",
            Self::Done => "done",
            Self::Dropped => "dropped",
        }
    }

    pub fn parse(raw: &str) -> Option<Self> {
        match raw {
            "active" => Some(Self::Active),
            "done" => Some(Self::Done),
            "dropped" => Some(Self::Dropped),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum GoalMeasure {
    None,
    Weight {
        #[serde(rename = "targetKg")]
        target_kg: f64,
    },
    Save {
        #[serde(rename = "targetSatang")]
        target_satang: i64,
    },
    Spend {
        #[serde(rename = "limitSatang")]
        limit_satang: i64,
        space: String,
    },
    Habit {
        #[serde(rename = "habitId")]
        habit_id: String,
    },
    Career {
        #[serde(rename = "roleId", default, skip_serializing_if = "Option::is_none")]
        role_id: Option<String>,
    },
}

impl GoalMeasure {
    pub fn kind_str(&self) -> &'static str {
        match self {
            Self::None => "none",
            Self::Weight { .. } => "weight",
            Self::Save { .. } => "save",
            Self::Spend { .. } => "spend",
            Self::Habit { .. } => "habit",
            Self::Career { .. } => "career",
        }
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct GoalStep {
    pub id: String,
    pub title: String,
    pub done: bool,
    #[serde(rename = "dueDate", default, skip_serializing_if = "Option::is_none")]
    pub due_date: Option<String>,
}

impl fmt::Debug for GoalStep {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("GoalStep")
            .field("id", &self.id)
            .field("done", &self.done)
            .field("due_date", &self.due_date)
            .finish_non_exhaustive()
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum GoalPace {
    OnTrack,
    Behind,
    Over,
    NoData,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq)]
#[serde(untagged)]
pub enum GoalMetricValue {
    Int(i64),
    Float(f64),
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct GoalProgress {
    pub percent: Option<i64>,
    pub current: Option<GoalMetricValue>,
    pub target: Option<GoalMetricValue>,
    pub start: Option<GoalMetricValue>,
    pub pace: GoalPace,
    pub as_of: Option<String>,
    pub week_done: Option<u32>,
    pub per_week: Option<u8>,
    pub streak: Option<u32>,
    pub streak_unit: Option<StreakUnit>,
}

impl GoalProgress {
    pub fn no_data(
        target: Option<GoalMetricValue>,
        start: Option<GoalMetricValue>,
        as_of: Option<String>,
    ) -> Self {
        Self {
            percent: None,
            current: None,
            target,
            start,
            pace: GoalPace::NoData,
            as_of,
            week_done: None,
            per_week: None,
            streak: None,
            streak_unit: None,
        }
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Goal {
    pub id: String,
    pub title: String,
    pub note: Option<String>,
    pub area_id: Option<String>,
    pub start_date: String,
    pub target_date: Option<String>,
    pub measure: GoalMeasure,
    pub steps: Vec<GoalStep>,
    pub status: GoalStatus,
    pub progress: GoalProgress,
}

impl fmt::Debug for Goal {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Goal")
            .field("id", &self.id)
            .field("area_id", &self.area_id)
            .field("measure_kind", &self.measure.kind_str())
            .field("status", &self.status)
            .field("pace", &self.progress.pace)
            .finish_non_exhaustive()
    }
}
