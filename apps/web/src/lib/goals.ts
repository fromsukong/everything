// Goals: strict response parsing, plain-word formatting, and form validation.
// Nothing here ever logs goal titles, notes, or amounts.

import {
  type Habit,
  type HabitDraft,
  type HabitKind,
  type UpsertHabitBody,
  validateHabitDraft,
} from './habits';

export type GoalStatus = 'active' | 'done' | 'dropped';
export type GoalPace = 'on_track' | 'behind' | 'over' | 'no_data';
export type GoalMeasureKind = 'none' | 'weight' | 'save' | 'spend' | 'habit' | 'career';

export type GoalMeasure =
  | { kind: 'none' }
  | { kind: 'weight'; targetKg: number }
  | { kind: 'save'; targetSatang: number }
  | { kind: 'spend'; limitSatang: number; space: string }
  | { kind: 'habit'; habitId: string }
  | { kind: 'career'; roleId?: string };

export interface GoalStep {
  id: string;
  title: string;
  done: boolean;
  dueDate?: string;
}

export interface GoalStepWrite {
  id: string;
  title: string;
  done: boolean;
  /** `string` sets, `null` clears, omitted keeps the stored due date. */
  dueDate?: string | null;
}

export interface GoalDraftStep {
  id: string;
  title: string;
  done: boolean;
  /** Empty string means unset (omitted on write unless clearing a previously saved date). */
  dueDate: string;
}

export interface GoalProgress {
  percent: number | null;
  current: number | null;
  target: number | null;
  start: number | null;
  pace: GoalPace;
  asOf: string | null;
  weekDone: number | null;
  perWeek: number | null;
  streak: number | null;
  streakUnit: 'day' | 'week' | null;
}

export interface Goal {
  id: string;
  title: string;
  note: string | null;
  areaId: string | null;
  startDate: string;
  targetDate: string | null;
  measure: GoalMeasure;
  steps: GoalStep[];
  status: GoalStatus;
  progress: GoalProgress;
}

export interface UpsertGoalBody {
  title: string;
  note: string | null;
  areaId: string | null;
  startDate: string;
  targetDate: string | null;
  measure: GoalMeasure;
  steps: GoalStepWrite[];
}

export interface GoalFailure {
  status: number;
  isNetwork: boolean;
}

const STATUSES = new Set<string>(['active', 'done', 'dropped']);
const PACES = new Set<string>(['on_track', 'behind', 'over', 'no_data']);
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'] as const;
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const BAHT_FORMAT = new Intl.NumberFormat('en-US', { maximumFractionDigits: 0 });
const MAX_MONEY_SATANG = 10_000_000_000_000;

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function isNumOrNull(v: unknown): v is number | null {
  return v === null || (typeof v === 'number' && Number.isFinite(v));
}

function isStrOrNull(v: unknown): v is string | null {
  return v === null || typeof v === 'string';
}

function parseMeasure(raw: unknown): GoalMeasure | null {
  if (!isRecord(raw) || typeof raw.kind !== 'string') return null;
  if (raw.kind === 'none') return { kind: 'none' };
  if (raw.kind === 'weight' && typeof raw.targetKg === 'number' && Number.isFinite(raw.targetKg)) {
    return { kind: 'weight', targetKg: raw.targetKg };
  }
  if (raw.kind === 'save' && typeof raw.targetSatang === 'number' && Number.isSafeInteger(raw.targetSatang)) {
    return { kind: 'save', targetSatang: raw.targetSatang };
  }
  if (
    raw.kind === 'spend' &&
    typeof raw.limitSatang === 'number' &&
    Number.isSafeInteger(raw.limitSatang) &&
    typeof raw.space === 'string'
  ) {
    return { kind: 'spend', limitSatang: raw.limitSatang, space: raw.space };
  }
  if (raw.kind === 'habit' && typeof raw.habitId === 'string') {
    return { kind: 'habit', habitId: raw.habitId };
  }
  if (raw.kind === 'career') {
    if (raw.roleId === undefined || raw.roleId === null) return { kind: 'career' };
    if (typeof raw.roleId === 'string') return { kind: 'career', roleId: raw.roleId };
    return null;
  }
  return null;
}

export function parseGoal(raw: unknown): Goal | null {
  if (!isRecord(raw)) return null;
  const { id, title, note, areaId, startDate, targetDate, measure, steps, status, progress } = raw;
  if (
    typeof id !== 'string' ||
    typeof title !== 'string' ||
    !isStrOrNull(note ?? null) ||
    !isStrOrNull(areaId ?? null) ||
    typeof startDate !== 'string' ||
    !isStrOrNull(targetDate ?? null) ||
    typeof status !== 'string' ||
    !STATUSES.has(status) ||
    !Array.isArray(steps) ||
    !isRecord(progress)
  ) {
    return null;
  }
  const parsedMeasure = parseMeasure(measure);
  if (!parsedMeasure) return null;
  const parsedSteps: GoalStep[] = [];
  for (const s of steps) {
    if (!isRecord(s) || typeof s.id !== 'string' || typeof s.title !== 'string' || typeof s.done !== 'boolean') {
      return null;
    }
    if (s.dueDate !== undefined && s.dueDate !== null && (typeof s.dueDate !== 'string' || !DATE_RE.test(s.dueDate))) {
      return null;
    }
    const parsedStep: GoalStep = { id: s.id, title: s.title, done: s.done };
    if (typeof s.dueDate === 'string') parsedStep.dueDate = s.dueDate;
    parsedSteps.push(parsedStep);
  }
  if (
    typeof progress.pace !== 'string' ||
    !PACES.has(progress.pace) ||
    !isNumOrNull(progress.percent ?? null) ||
    !isNumOrNull(progress.current ?? null) ||
    !isNumOrNull(progress.target ?? null) ||
    !isNumOrNull(progress.start ?? null) ||
    !isStrOrNull(progress.asOf ?? null) ||
    !isNumOrNull(progress.weekDone ?? null) ||
    !isNumOrNull(progress.perWeek ?? null) ||
    !isNumOrNull(progress.streak ?? null) ||
    (progress.streakUnit !== null &&
      progress.streakUnit !== undefined &&
      progress.streakUnit !== 'day' &&
      progress.streakUnit !== 'week')
  ) {
    return null;
  }
  return {
    id,
    title,
    note: typeof note === 'string' ? note : null,
    areaId: typeof areaId === 'string' ? areaId : null,
    startDate,
    targetDate: typeof targetDate === 'string' ? targetDate : null,
    measure: parsedMeasure,
    steps: parsedSteps,
    status: status as GoalStatus,
    progress: {
      percent: typeof progress.percent === 'number' ? progress.percent : null,
      current: typeof progress.current === 'number' ? progress.current : null,
      target: typeof progress.target === 'number' ? progress.target : null,
      start: typeof progress.start === 'number' ? progress.start : null,
      pace: progress.pace as GoalPace,
      asOf: typeof progress.asOf === 'string' ? progress.asOf : null,
      weekDone: typeof progress.weekDone === 'number' ? progress.weekDone : null,
      perWeek: typeof progress.perWeek === 'number' ? progress.perWeek : null,
      streak: typeof progress.streak === 'number' ? progress.streak : null,
      streakUnit:
        progress.streakUnit === 'day' || progress.streakUnit === 'week' ? progress.streakUnit : null,
    },
  };
}

export function parseGoalsResponse(raw: unknown): Goal[] | null {
  if (!isRecord(raw) || !Array.isArray(raw.goals)) return null;
  const out: Goal[] = [];
  for (const item of raw.goals) {
    const g = parseGoal(item);
    if (!g) return null;
    out.push(g);
  }
  return out;
}

export function parseGoalResponse(raw: unknown): Goal | null {
  return isRecord(raw) ? parseGoal(raw.goal) : null;
}

export function formatBahtFromSatang(satang: number): string {
  const baht = Math.round(satang / 100);
  const abs = BAHT_FORMAT.format(Math.abs(baht));
  return baht < 0 ? `-฿${abs}` : `฿${abs}`;
}

export function formatKg(kg: number): string {
  return Number.isInteger(kg) ? `${kg} kg` : `${Math.round(kg * 10) / 10} kg`;
}

export function formatShortDate(iso: string, includeYear = true): string {
  if (!DATE_RE.test(iso)) return iso;
  const y = Number(iso.slice(0, 4));
  const m = Number(iso.slice(5, 7));
  const d = Number(iso.slice(8, 10));
  const mon = MONTHS[m - 1];
  if (!mon) return iso;
  return includeYear ? `${d} ${mon} ${y}` : `${d} ${mon}`;
}

export function paceLabel(pace: GoalPace): string {
  if (pace === 'on_track') return 'On track';
  if (pace === 'behind') return 'Behind';
  if (pace === 'over') return 'Over';
  return 'No data yet';
}

export function goalSummaryLine(goal: Goal): string {
  const { measure, progress, steps } = goal;
  if (measure.kind === 'weight') {
    if (progress.current === null) return `target ${formatKg(measure.targetKg)}`;
    return `${formatKg(progress.current)}, target ${formatKg(measure.targetKg)}`;
  }
  if (measure.kind === 'save') {
    if (progress.current === null) return `target ${formatBahtFromSatang(measure.targetSatang)}`;
    return `${formatBahtFromSatang(progress.current)} of ${formatBahtFromSatang(measure.targetSatang)} saved`;
  }
  if (measure.kind === 'spend') {
    const cur = progress.current ?? 0;
    return `${formatBahtFromSatang(cur)} of ${formatBahtFromSatang(measure.limitSatang)} this month`;
  }
  if (measure.kind === 'habit') {
    if (progress.weekDone === null || progress.perWeek === null) return 'Habit unavailable';
    return `${progress.weekDone} of ${progress.perWeek} this week`;
  }
  if (measure.kind === 'career') return 'Career milestone';
  if (steps.length === 0) return 'No steps yet';
  const done = steps.filter((s) => s.done).length;
  return `${done} of ${steps.length} steps`;
}

export function goalToPutBody(goal: Goal): UpsertGoalBody {
  return {
    title: goal.title,
    note: goal.note,
    areaId: goal.areaId,
    startDate: goal.startDate,
    targetDate: goal.targetDate,
    measure: goal.measure,
    // Omit dueDate so quick toggles always preserve stored step due dates.
    steps: goal.steps.map(({ id, title, done }) => ({ id, title, done })),
  };
}

export const GOAL_MEASURE_OPTIONS: Array<{ value: GoalMeasureKind; label: string }> = [
  { value: 'weight', label: 'Reach a weight' },
  { value: 'save', label: 'Save an amount' },
  { value: 'spend', label: 'Keep spending under' },
  { value: 'habit', label: 'Keep a habit' },
  { value: 'none', label: 'Achieve something' },
];

export interface GoalDraft {
  title: string;
  note: string;
  areaId: string;
  startDate: string;
  targetDate: string;
  measureKind: GoalMeasureKind;
  targetKg: string;
  saveBaht: string;
  spendLimitBaht: string;
  spendSpace: string;
  habitMode: 'existing' | 'new';
  habitId: string;
  newHabit: HabitDraft;
  steps: GoalDraftStep[];
}

export function defaultNewHabitDraft(): HabitDraft {
  return {
    name: '',
    kind: 'nfc' as HabitKind,
    perWeek: 3,
    tagIdsText: '',
    minMinutes: '20',
    minHours: '7',
    bedBefore: '',
    minSteps: '6000',
  };
}

export function draftFromGoal(goal: Goal | null, todayIso: string, habits: readonly Habit[]): GoalDraft {
  if (!goal) {
    return {
      title: '',
      note: '',
      areaId: '',
      startDate: todayIso,
      targetDate: '',
      measureKind: 'weight',
      targetKg: '68',
      saveBaht: '100000',
      spendLimitBaht: '15000',
      spendSpace: 'all',
      habitMode: habits.length > 0 ? 'existing' : 'new',
      habitId: habits[0]?.id ?? '',
      newHabit: defaultNewHabitDraft(),
      steps: [],
    };
  }
  return {
    title: goal.title,
    note: goal.note ?? '',
    areaId: goal.areaId ?? '',
    startDate: goal.startDate,
    targetDate: goal.targetDate ?? '',
    measureKind: goal.measure.kind,
    targetKg: goal.measure.kind === 'weight' ? String(goal.measure.targetKg) : '68',
    saveBaht:
      goal.measure.kind === 'save' ? String(Math.round(goal.measure.targetSatang / 100)) : '100000',
    spendLimitBaht:
      goal.measure.kind === 'spend'
        ? String(Math.round(goal.measure.limitSatang / 100))
        : '15000',
    spendSpace: goal.measure.kind === 'spend' ? goal.measure.space : 'all',
    habitMode: 'existing',
    habitId: goal.measure.kind === 'habit' ? goal.measure.habitId : (habits[0]?.id ?? ''),
    newHabit: defaultNewHabitDraft(),
    steps: goal.steps.map((s) => ({ id: s.id, title: s.title, done: s.done, dueDate: s.dueDate ?? '' })),
  };
}

function parseBahtInput(raw: string): number | null {
  const num = Number(raw.trim().replace(/,/g, ''));
  if (!Number.isFinite(num) || num <= 0) return null;
  const satang = Math.round(num * 100);
  if (!Number.isSafeInteger(satang) || satang <= 0 || satang > MAX_MONEY_SATANG) return null;
  return satang;
}

export type ValidatedGoalDraft =
  | { ok: true; body: UpsertGoalBody; newHabitBody: UpsertHabitBody | null }
  | { ok: false; error: string };

export function validateGoalDraft(
  draft: GoalDraft,
  originalGoal: Goal | null = null,
): ValidatedGoalDraft {
  const title = draft.title.trim();
  if (!title || title.length > 120) {
    return { ok: false, error: 'Enter a goal title (1–120 characters).' };
  }
  const startDate = draft.startDate.trim();
  if (!DATE_RE.test(startDate)) {
    return { ok: false, error: 'Start date must be YYYY-MM-DD.' };
  }
  const targetDateRaw = draft.targetDate.trim();
  if (targetDateRaw && !DATE_RE.test(targetDateRaw)) {
    return { ok: false, error: 'Target date must be YYYY-MM-DD, or leave blank.' };
  }
  if (targetDateRaw && targetDateRaw < startDate) {
    return { ok: false, error: 'Target date must be on or after the start date.' };
  }
  if (draft.steps.length > 50) {
    return { ok: false, error: 'A goal can have at most 50 steps.' };
  }
  const originalDueDates = new Map<string, string>();
  if (originalGoal) {
    for (const s of originalGoal.steps) {
      if (s.dueDate) originalDueDates.set(s.id, s.dueDate);
    }
  }
  const cleanSteps: GoalStepWrite[] = [];
  for (const s of draft.steps) {
    const t = s.title.trim();
    if (!t || t.length > 200) {
      return { ok: false, error: 'Each step needs a title (1–200 characters).' };
    }
    const due = s.dueDate.trim();
    if (due && !DATE_RE.test(due)) {
      return { ok: false, error: 'Step due date must be YYYY-MM-DD, or leave blank.' };
    }
    const prevDue = originalDueDates.get(s.id) ?? null;
    const stepWrite: GoalStepWrite = { id: s.id, title: t, done: s.done };
    if (due) {
      // Omit unchanged dueDate so the server keeps it; include when new or changed.
      if (due !== prevDue) stepWrite.dueDate = due;
    } else if (prevDue !== null) {
      // Explicit null clears a previously saved step due date.
      stepWrite.dueDate = null;
    }
    cleanSteps.push(stepWrite);
  }

  let measure: GoalMeasure;
  let newHabitBody: UpsertHabitBody | null = null;
  if (draft.measureKind === 'none') {
    measure = { kind: 'none' };
  } else if (draft.measureKind === 'weight') {
    const kg = Number(draft.targetKg.trim().replace(',', '.'));
    if (!Number.isFinite(kg) || kg < 20 || kg > 300) {
      return { ok: false, error: 'Target weight must be between 20 and 300 kg.' };
    }
    measure = { kind: 'weight', targetKg: kg };
  } else if (draft.measureKind === 'save') {
    const satang = parseBahtInput(draft.saveBaht);
    if (satang === null) return { ok: false, error: 'Enter a positive savings amount.' };
    measure = { kind: 'save', targetSatang: satang };
  } else if (draft.measureKind === 'spend') {
    const satang = parseBahtInput(draft.spendLimitBaht);
    if (satang === null) return { ok: false, error: 'Enter a positive monthly spending limit.' };
    const space = draft.spendSpace.trim() || 'all';
    measure = { kind: 'spend', limitSatang: satang, space };
  } else if (draft.measureKind === 'career') {
    const existing =
      originalGoal && originalGoal.measure.kind === 'career' ? originalGoal.measure : null;
    measure = existing?.roleId
      ? { kind: 'career', roleId: existing.roleId }
      : { kind: 'career' };
  } else if (draft.habitMode === 'new') {
    const res = validateHabitDraft(draft.newHabit);
    if (!res.ok) return { ok: false, error: res.error };
    newHabitBody = res.body;
    measure = { kind: 'habit', habitId: '' };
  } else {
    if (!draft.habitId.trim()) {
      return { ok: false, error: 'Pick a habit, or create a new one.' };
    }
    measure = { kind: 'habit', habitId: draft.habitId.trim() };
  }

  return {
    ok: true,
    body: {
      title,
      note: draft.note.trim() || null,
      areaId: draft.areaId.trim() || null,
      startDate,
      targetDate: targetDateRaw || null,
      measure,
      steps: cleanSteps,
    },
    newHabitBody,
  };
}

export function goalsErrorMessage(
  failure: GoalFailure | null,
  action: 'load' | 'save' | 'delete',
): string {
  if (!failure || failure.isNetwork) {
    return action === 'load'
      ? 'Could not reach the server.'
      : `Could not reach the server. Changes may not have been ${action === 'delete' ? 'deleted' : 'saved'}.`;
  }
  if (failure.status === 401) return 'The server rejected this token.';
  if (failure.status === 403) {
    return action === 'load'
      ? 'This token lacks read:health and read:money.'
      : 'This token lacks write:plan.';
  }
  if (failure.status === 400) return 'Check the goal details and try again.';
  return action === 'load'
    ? 'Could not load goals right now.'
    : `Could not ${action === 'delete' ? 'delete' : 'save'} this goal right now.`;
}
