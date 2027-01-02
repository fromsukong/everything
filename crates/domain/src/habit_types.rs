//! Shared types for measured habits.

use crate::health::SleepNight;
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::fmt;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum HabitKind {
    Nfc,
    Workout,
    Sleep,
    Steps,
}

impl HabitKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Nfc => "nfc",
            Self::Workout => "workout",
            Self::Sleep => "sleep",
            Self::Steps => "steps",
        }
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq)]
#[serde(untagged)]
pub enum HabitParams {
    Nfc {
        #[serde(rename = "tagIds")]
        tag_ids: Vec<String>,
    },
    Workout {
        #[serde(rename = "minMinutes")]
        min_minutes: i64,
    },
    Sleep {
        #[serde(rename = "minHours")]
        min_hours: f64,
        #[serde(rename = "bedBefore", default)]
        bed_before: Option<String>,
    },
    Steps {
        #[serde(rename = "minSteps")]
        min_steps: i64,
    },
}

impl fmt::Debug for HabitParams {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Nfc { tag_ids } => f.debug_struct("Nfc").field("tags", &tag_ids.len()).finish(),
            Self::Workout { min_minutes } => {
                f.debug_struct("Workout").field("min", min_minutes).finish()
            }
            Self::Sleep {
                min_hours,
                bed_before,
            } => f
                .debug_struct("Sleep")
                .field("hours", min_hours)
                .field("has_bed_before", &bed_before.is_some())
                .finish(),
            Self::Steps { min_steps } => f.debug_struct("Steps").field("steps", min_steps).finish(),
        }
    }
}

#[derive(Clone)]
pub struct HabitDefinition {
    pub id: String,
    pub name: String,
    pub kind: HabitKind,
    pub params: HabitParams,
    pub per_week: u8,
    pub created_at: String,
}

impl fmt::Debug for HabitDefinition {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HabitDefinition")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .field("per_week", &self.per_week)
            .finish_non_exhaustive()
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum DayState {
    Done,
    Missed,
    Pending,
    Unknown,
    Before,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum StreakUnit {
    Day,
    Week,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct HabitDay {
    pub date: String,
    pub state: DayState,
}

#[derive(Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct HabitProgress {
    pub id: String,
    pub name: String,
    pub kind: HabitKind,
    pub params: HabitParams,
    pub per_week: u8,
    pub today: DayState,
    pub week_done: u32,
    pub streak: u32,
    pub streak_unit: StreakUnit,
    pub days: Vec<HabitDay>,
}

impl fmt::Debug for HabitProgress {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HabitProgress")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .field("per_week", &self.per_week)
            .field("today", &self.today)
            .field("streak", &self.streak)
            .finish_non_exhaustive()
    }
}

/// Measured inputs indexed by Asia/Bangkok date (`YYYY-MM-DD`).
#[derive(Default)]
pub struct HabitEvidence {
    pub nfc_tags_by_day: HashMap<String, HashSet<String>>,
    pub workout_ms_by_day: HashMap<String, i64>,
    pub steps_by_day: HashMap<String, i64>,
    pub sleep_by_day: HashMap<String, SleepNight>,
    pub phone_data_days: HashSet<String>,
}

impl fmt::Debug for HabitEvidence {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HabitEvidence")
            .field("nfc_days", &self.nfc_tags_by_day.len())
            .field("workout_days", &self.workout_ms_by_day.len())
            .field("steps_days", &self.steps_by_day.len())
            .field("sleep_days", &self.sleep_by_day.len())
            .finish_non_exhaustive()
    }
}

impl HabitEvidence {
    pub fn record_nfc(&mut self, day: String, tag_id: &str) {
        let trimmed = tag_id.trim();
        if !trimmed.is_empty() {
            self.phone_data_days.insert(day.clone());
            self.nfc_tags_by_day
                .entry(day)
                .or_default()
                .insert(trimmed.to_ascii_lowercase());
        }
    }

    pub fn record_workout(&mut self, day: String, duration_ms: i64) {
        if duration_ms > 0 {
            self.phone_data_days.insert(day.clone());
            *self.workout_ms_by_day.entry(day).or_default() += duration_ms;
        }
    }

    pub fn record_steps(&mut self, day: String, count: i64) {
        if count > 0 {
            self.phone_data_days.insert(day.clone());
            *self.steps_by_day.entry(day).or_default() += count;
        }
    }

    pub fn record_sleep(&mut self, night: SleepNight) {
        self.sleep_by_day.insert(night.sleep_date.clone(), night);
    }
}
