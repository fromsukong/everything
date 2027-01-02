pub mod blocks;
pub mod career;
pub mod contact_time;
pub mod contact_time_types;
pub mod drive_guard;
mod goal_achievement;
mod goal_types;
pub mod goals;
mod habit_types;
pub mod habits;
pub mod health;
pub mod holdings;
pub mod kplus;
pub mod kplus_details;
mod kplus_header;
pub mod life_periods;
pub mod models;
pub mod money;
pub mod money_ledger;
pub mod money_ledger_save;
pub mod money_ledger_types;
pub mod money_notif;
pub mod money_owe;
mod money_pairing;
pub mod money_remap;
pub mod repeat;
pub mod sleep_phone;
mod sleep_phone_events;
pub mod timeline;
mod timeline_apps;
mod timeline_events;
mod timeline_evidence;
mod timeline_signals;

pub use blocks::{
    BlockPerson, BlockPlace, BlockRepeatRule, MAX_BLOCK_DURATION_SECS, MAX_BLOCK_RANGE_DAYS,
    PlanBlockOccurrence, PlanBlockSeries, bkk_offset, expand_block_series, expand_blocks,
    format_bkk_iso, normalize_bkk_iso, normalize_block_bounds,
};

pub use career::{
    CareerPay, CareerRole, CareerRoleInput, CareerSummary, CareerView, build_career_role,
    build_career_view, change_percent, current_monthly_satang, days_to_months,
    first_monthly_satang, period_months, union_months,
};
pub use contact_time::{
    ContactEventInstance, ContactEventPersonLink, ContactLog, ContactTimeEntry, ContactTimeSource,
    ContactTimeSummary, compute_contact_time_entries, contact_history, contact_time_summary,
};
pub use drive_guard::{DriveNodeMetadata, is_allowed_drive_node, is_denied_drive_entry};
pub use goal_achievement::{
    career_goal_achieved, derive_goal_status, evaluate_career_goal, save_goal_achieved,
    steps_goal_achieved, weight_goal_achieved,
};
pub use goals::{
    Goal, GoalMeasure, GoalMetricValue, GoalPace, GoalProgress, GoalStatus, GoalStep,
    evaluate_habit_goal, evaluate_save_goal, evaluate_spend_goal, evaluate_steps_goal,
    evaluate_weight_goal,
};
pub use habits::{
    DayState, HabitDay, HabitDefinition, HabitEvidence, HabitKind, HabitParams, HabitProgress,
    StreakUnit, bed_before_cutoff_ms, evaluate_habit,
};
pub use health::{
    BodyMetric, HealthSummary, SleepNight, SleepSession, derive_sleep_night_for_session,
    derive_sleep_nights,
};
pub use holdings::{
    Holding, HoldingValue, HoldingsView, PriceQuote, THB, format_quantity, parse_price,
    parse_quantity, value_holdings, value_satang,
};
pub use kplus::{
    KPlusErrorCode, KPlusParseError, ParsedStatement, ParsedTransaction, is_kplus_statement,
    parse_kplus_statement,
};
pub use kplus_details::{
    TransactionKind, account_tail, alert_account_tail, classify_kind, extract_counterparty,
    is_own_account,
};
pub use life_periods::{
    DateSpan, LifePeriods, ProfileView, QuarterPeriod, UpcomingQuarter, compute_life_periods,
};
pub use models::{
    CalendarEvent, CalendarLayer, CalendarSource, CalendarView, ExternalTaskUpsert, ParaItem,
    ParaStatus, ParaType, PlanBlock, Task, TaskItem, TaskStatus, TokenScope, local_day_bkk,
    sleep_night_bkk,
};
pub use money::{
    MoneyAccountSummary, MoneyMonthSummary, MoneyNotification, MoneyPayeeSummary, MoneyStatement,
    MoneyStatementMeta, MoneySummary, MoneyTransactionView,
};
pub use money_ledger::{compute_money_month, last_six_months};
pub use money_ledger_save::compute_money_saved_since;
pub use money_ledger_types::{
    LedgerContext, LedgerInputTx, MoneyHistoryPoint, MoneyMonthPayee, MoneyMonthTx, MoneyMonthView,
    MoneySavedSummary, PayeeRule, TxOverride, TxTreatment,
};
pub use money_notif::{
    AlertTransaction, KPLUS_PACKAGE, MAKE_ACCOUNT_TAIL, MAKE_PACKAGE, is_generic_payee,
    normalize_payee, parse_money_notification,
};
pub use money_owe::{
    Contact, ContactView, MoneyOwe, OweKind, OweValidationError, TxOweView,
    compute_contact_balances, contact_balance_delta, effective_tx_amount, validate_owe_against_tx,
};
pub use money_remap::{drop_alerts_with_remap, resolve_effective_overrides};
pub use repeat::{
    RepeatRule, advance_date, days_in_month, is_leap_year, next_occurrence, parse_hex_color,
    parse_hhmm, parse_hhmm_or_24, parse_iso_date,
};
pub use sleep_phone::{
    SleepEvent, SleepSignal, estimate_sleep_night, merge_sleep_with_phone, sleep_window_ms,
};
pub use timeline::{
    PlannedItem, PlannedSource, TimelineBlock, TimelineCategory, TimelineInput, derive_timeline,
};
pub use timeline_events::{ActivityRecord, Fix, Signal, web_domain};
