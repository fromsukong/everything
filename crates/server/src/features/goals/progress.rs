use crate::error::AppError;
use crate::features::career::repo as career_repo;
use crate::features::goals::achievement::{EvalContext, evaluate_one};
use crate::features::goals::repo::DecodedGoal;
use crate::features::habits::{repo as habits_repo, service as habits_service};
use crate::features::health::weight_repo;
use crate::features::money::month_repo;
use crate::state::AppState;
use chrono::NaiveDate;
use everything_domain::{
    BodyMetric, CareerRoleInput, Goal, GoalMeasure, HabitDefinition, HabitProgress,
};
use std::collections::{HashMap, HashSet};

const MAX_WEIGHT_READINGS: i64 = 10_000;
const HABIT_EVAL_DISPLAY_DAYS: usize = 7;

pub async fn evaluate_goals(
    state: &AppState,
    goals: Vec<DecodedGoal>,
    today: NaiveDate,
) -> Result<Vec<Goal>, AppError> {
    if goals.is_empty() {
        return Ok(Vec::new());
    }
    let need_weight = goals
        .iter()
        .any(|g| matches!(g.measure, GoalMeasure::Weight { .. }));
    let need_money = goals.iter().any(|g| {
        matches!(
            g.measure,
            GoalMeasure::Save { .. } | GoalMeasure::Spend { .. }
        )
    });
    let need_career = goals
        .iter()
        .any(|g| matches!(g.measure, GoalMeasure::Career { .. }));
    let habit_ids: HashSet<String> = goals
        .iter()
        .filter_map(|g| match &g.measure {
            GoalMeasure::Habit { habit_id } => Some(habit_id.clone()),
            _ => None,
        })
        .collect();

    let (weights, ledger_snap, habit_defs, roles): (
        Vec<BodyMetric>,
        Option<month_repo::LedgerSnapshot>,
        Vec<HabitDefinition>,
        Vec<CareerRoleInput>,
    ) = state
        .read(move |conn| {
            let weights = if need_weight {
                weight_repo::list_weight(conn, MAX_WEIGHT_READINGS)?
            } else {
                Vec::new()
            };
            let ledger = if need_money {
                Some(month_repo::load_ledger_snapshot(conn)?)
            } else {
                None
            };
            let habit_defs = if !habit_ids.is_empty() {
                habits_repo::list_active_habits(conn)?
                    .into_iter()
                    .filter(|r| habit_ids.contains(&r.id))
                    .map(habits_repo::decode_habit)
                    .collect::<Result<Vec<_>, _>>()?
            } else {
                Vec::new()
            };
            let roles = if need_career {
                career_repo::list_roles(conn)?
            } else {
                Vec::new()
            };
            Ok((weights, ledger, habit_defs, roles))
        })
        .await?;

    let habit_map: HashMap<String, HabitProgress> = if !habit_defs.is_empty() {
        habits_service::evaluate_all(state, habit_defs, HABIT_EVAL_DISPLAY_DAYS)
            .await?
            .into_iter()
            .map(|h| (h.id.clone(), h))
            .collect()
    } else {
        HashMap::new()
    };

    let current_month = today.format("%Y-%m").to_string();
    let ctx = EvalContext {
        weights: &weights,
        ledger_snap: ledger_snap.as_ref(),
        habit_map: &habit_map,
        roles: &roles,
        current_month: &current_month,
    };
    goals
        .into_iter()
        .map(|g| evaluate_one(g, &ctx, today))
        .collect()
}
