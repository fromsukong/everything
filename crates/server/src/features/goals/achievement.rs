use crate::error::AppError;
use crate::features::goals::repo::DecodedGoal;
use crate::features::money::month_repo;
use chrono::NaiveDate;
use everything_domain::{
    BodyMetric, CareerRoleInput, Goal, GoalMeasure, GoalProgress, GoalStep, HabitProgress,
    LedgerContext, MoneySavedSummary, career_goal_achieved, compute_money_month,
    compute_money_saved_since, derive_goal_status, evaluate_career_goal, evaluate_habit_goal,
    evaluate_save_goal, evaluate_spend_goal, evaluate_steps_goal, evaluate_weight_goal,
    save_goal_achieved, steps_goal_achieved, weight_goal_achieved,
};
use std::collections::HashMap;
use std::fmt;

pub struct EvalContext<'a> {
    pub weights: &'a [BodyMetric],
    pub ledger_snap: Option<&'a month_repo::LedgerSnapshot>,
    pub habit_map: &'a HashMap<String, HabitProgress>,
    pub roles: &'a [CareerRoleInput],
    pub current_month: &'a str,
}

impl fmt::Debug for EvalContext<'_> {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("EvalContext")
    }
}

fn parse_date(raw: &str) -> Result<NaiveDate, AppError> {
    NaiveDate::parse_from_str(raw, "%Y-%m-%d")
        .map_err(|_| AppError::Internal("stored goal date is invalid".into()))
}

fn ledger_ctx<'a>(
    snap: &'a month_repo::LedgerSnapshot,
    current_month: &'a str,
    space: &'a str,
) -> LedgerContext<'a> {
    LedgerContext {
        month: current_month,
        space,
        statement_through: snap.statement_through.as_deref(),
        statement_cutoffs: &snap.statement_cutoffs,
        active_projects: &snap.active_projects,
        budgets: &snap.budgets,
        rules: &snap.rules,
        overrides: &snap.overrides,
        contacts: &snap.contacts,
        owes: &snap.owes,
    }
}

fn saved_for(
    snap: &month_repo::LedgerSnapshot,
    current_month: &str,
    start_date: &str,
) -> MoneySavedSummary {
    let ctx = ledger_ctx(snap, current_month, "all");
    compute_money_saved_since(&ctx, snap.transactions.clone(), start_date)
}

fn spend_eval(
    ctx: &EvalContext<'_>,
    limit_satang: i64,
    space: &str,
    steps: &[GoalStep],
    target_date: Option<NaiveDate>,
    start_date: NaiveDate,
    today: NaiveDate,
) -> GoalProgress {
    if let Some(snap) = ctx.ledger_snap {
        let ledger = ledger_ctx(snap, ctx.current_month, space);
        let month_view = compute_money_month(&ledger, snap.transactions.clone());
        evaluate_spend_goal(
            month_view.spent_satang,
            limit_satang,
            month_view.statement_through,
            today,
        )
    } else {
        evaluate_steps_goal(steps, start_date, target_date, today)
    }
}

pub fn evaluate_one(
    g: DecodedGoal,
    ctx: &EvalContext<'_>,
    today: NaiveDate,
) -> Result<Goal, AppError> {
    let start_date = parse_date(&g.start_date)?;
    let target_date = g.target_date.as_deref().map(parse_date).transpose()?;
    let (progress, achieved) = match &g.measure {
        GoalMeasure::None => (
            evaluate_steps_goal(&g.steps, start_date, target_date, today),
            steps_goal_achieved(&g.steps),
        ),
        GoalMeasure::Weight { target_kg } => (
            evaluate_weight_goal(ctx.weights, start_date, target_date, *target_kg, today),
            weight_goal_achieved(ctx.weights, start_date, *target_kg),
        ),
        GoalMeasure::Save { target_satang } => {
            if let Some(snap) = ctx.ledger_snap {
                let saved = saved_for(snap, ctx.current_month, &g.start_date);
                (
                    evaluate_save_goal(&saved, start_date, target_date, *target_satang, today),
                    save_goal_achieved(&saved, *target_satang),
                )
            } else {
                (
                    evaluate_steps_goal(&[], start_date, target_date, today),
                    false,
                )
            }
        }
        GoalMeasure::Spend {
            limit_satang,
            space,
        } => {
            let progress = spend_eval(
                ctx,
                *limit_satang,
                space,
                &g.steps,
                target_date,
                start_date,
                today,
            );
            (progress, false)
        }
        GoalMeasure::Habit { habit_id } => (
            evaluate_habit_goal(ctx.habit_map.get(habit_id), today),
            false,
        ),
        GoalMeasure::Career { role_id } => {
            let achieved = career_goal_achieved(ctx.roles, role_id.as_deref(), start_date, today);
            (evaluate_career_goal(achieved, target_date, today), achieved)
        }
    };
    let status = derive_goal_status(g.status, achieved);
    Ok(Goal {
        id: g.id,
        title: g.title,
        note: g.note,
        area_id: g.area_id,
        start_date: g.start_date,
        target_date: g.target_date,
        measure: g.measure,
        steps: g.steps,
        status,
        progress,
    })
}
