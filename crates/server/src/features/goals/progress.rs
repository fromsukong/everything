use crate::error::AppError;
use crate::features::goals::repo::DecodedGoal;
use crate::features::habits::{repo as habits_repo, service as habits_service};
use crate::features::health::weight_repo;
use crate::features::money::month_repo;
use crate::state::AppState;
use chrono::NaiveDate;
use everything_domain::{
    BodyMetric, Goal, GoalMeasure, HabitDefinition, HabitProgress, LedgerContext,
    compute_money_month, compute_money_saved_since, evaluate_habit_goal, evaluate_save_goal,
    evaluate_spend_goal, evaluate_steps_goal, evaluate_weight_goal,
};
use std::collections::{HashMap, HashSet};

const MAX_WEIGHT_READINGS: i64 = 10_000;
const HABIT_EVAL_DISPLAY_DAYS: usize = 7;

fn parse_date(raw: &str) -> Result<NaiveDate, AppError> {
    NaiveDate::parse_from_str(raw, "%Y-%m-%d")
        .map_err(|_| AppError::Internal("stored goal date is invalid".into()))
}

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
    let habit_ids: HashSet<String> = goals
        .iter()
        .filter_map(|g| match &g.measure {
            GoalMeasure::Habit { habit_id } => Some(habit_id.clone()),
            _ => None,
        })
        .collect();

    let (weights, ledger_snap, habit_defs): (
        Vec<BodyMetric>,
        Option<month_repo::LedgerSnapshot>,
        Vec<HabitDefinition>,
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
            Ok((weights, ledger, habit_defs))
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
    let mut out = Vec::with_capacity(goals.len());
    for g in goals {
        let start_date = parse_date(&g.start_date)?;
        let target_date = g.target_date.as_deref().map(parse_date).transpose()?;
        let progress = match &g.measure {
            GoalMeasure::None => evaluate_steps_goal(&g.steps, start_date, target_date, today),
            GoalMeasure::Weight { target_kg } => {
                evaluate_weight_goal(&weights, start_date, target_date, *target_kg, today)
            }
            GoalMeasure::Save { target_satang } => {
                if let Some(snap) = ledger_snap.as_ref() {
                    let ctx = LedgerContext {
                        month: &current_month,
                        space: "all",
                        statement_through: snap.statement_through.as_deref(),
                        statement_cutoffs: &snap.statement_cutoffs,
                        active_projects: &snap.active_projects,
                        budgets: &snap.budgets,
                        rules: &snap.rules,
                        overrides: &snap.overrides,
                        contacts: &snap.contacts,
                        owes: &snap.owes,
                    };
                    let saved =
                        compute_money_saved_since(&ctx, snap.transactions.clone(), &g.start_date);
                    evaluate_save_goal(&saved, start_date, target_date, *target_satang, today)
                } else {
                    evaluate_steps_goal(&[], start_date, target_date, today)
                }
            }
            GoalMeasure::Spend {
                limit_satang,
                space,
            } => {
                if let Some(snap) = ledger_snap.as_ref() {
                    let ctx = LedgerContext {
                        month: &current_month,
                        space,
                        statement_through: snap.statement_through.as_deref(),
                        statement_cutoffs: &snap.statement_cutoffs,
                        active_projects: &snap.active_projects,
                        budgets: &snap.budgets,
                        rules: &snap.rules,
                        overrides: &snap.overrides,
                        contacts: &snap.contacts,
                        owes: &snap.owes,
                    };
                    let month_view = compute_money_month(&ctx, snap.transactions.clone());
                    evaluate_spend_goal(
                        month_view.spent_satang,
                        *limit_satang,
                        month_view.statement_through,
                        today,
                    )
                } else {
                    evaluate_steps_goal(&[], start_date, target_date, today)
                }
            }
            GoalMeasure::Habit { habit_id } => evaluate_habit_goal(habit_map.get(habit_id), today),
        };
        out.push(Goal {
            id: g.id,
            title: g.title,
            note: g.note,
            area_id: g.area_id,
            start_date: g.start_date,
            target_date: g.target_date,
            measure: g.measure,
            steps: g.steps,
            status: g.status,
            progress,
        });
    }
    Ok(out)
}
