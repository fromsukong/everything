// Habits: strict response parsing, display formatting, week grid grouping, and form validation.
// Nothing here ever logs habit names, NFC tag IDs, or server messages.

export type HabitKind = 'nfc' | 'workout' | 'sleep' | 'steps';
export type DayState = 'done' | 'missed' | 'pending' | 'unknown' | 'before';
export type StreakUnit = 'day' | 'week';

export interface NfcParams {
  tagIds: string[];
}

export interface WorkoutParams {
  minMinutes: number;
}

export interface SleepParams {
  minHours: number;
  bedBefore: string | null;
}

export interface StepsParams {
  minSteps: number;
}

export type HabitParams = NfcParams | WorkoutParams | SleepParams | StepsParams;

export interface HabitDay {
  date: string;
  state: DayState;
}

export interface Habit {
  id: string;
  name: string;
  kind: HabitKind;
  params: HabitParams;
  perWeek: number;
  today: DayState;
  weekDone: number;
  streak: number;
  streakUnit: StreakUnit;
  days: HabitDay[];
}

export interface UpsertHabitBody {
  name: string;
  kind: HabitKind;
  params: HabitParams;
  perWeek: number;
}

export interface HabitFailure {
  status: number;
  isNetwork: boolean;
}

export const HABITS_DAYS = 35;

const KINDS = new Set<string>(['nfc', 'workout', 'sleep', 'steps']);
const STATES = new Set<string>(['done', 'missed', 'pending', 'unknown', 'before']);
const UNITS = new Set<string>(['day', 'week']);
const HHMM_RE = /^([01]\d|2[0-3]):[0-5]\d$/;
const INT_FORMAT = new Intl.NumberFormat('en-US', { maximumFractionDigits: 0 });

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isInt(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value);
}

function parseParams(kind: HabitKind, raw: unknown): HabitParams | null {
  if (!isRecord(raw)) return null;
  if (kind === 'nfc') {
    if (!Array.isArray(raw.tagIds) || !raw.tagIds.every((t) => typeof t === 'string')) return null;
    return { tagIds: [...raw.tagIds] };
  }
  if (kind === 'workout') {
    return isInt(raw.minMinutes) && raw.minMinutes > 0 ? { minMinutes: raw.minMinutes } : null;
  }
  if (kind === 'sleep') {
    if (typeof raw.minHours !== 'number' || !Number.isFinite(raw.minHours) || raw.minHours <= 0) {
      return null;
    }
    const bed = raw.bedBefore;
    if (bed !== undefined && bed !== null && (typeof bed !== 'string' || !HHMM_RE.test(bed))) {
      return null;
    }
    return { minHours: raw.minHours, bedBefore: typeof bed === 'string' ? bed : null };
  }
  return isInt(raw.minSteps) && raw.minSteps > 0 ? { minSteps: raw.minSteps } : null;
}

export function parseHabit(raw: unknown): Habit | null {
  if (!isRecord(raw)) return null;
  const { id, name, kind, params, perWeek, today, weekDone, streak, streakUnit, days } = raw;
  if (
    typeof id !== 'string' ||
    typeof name !== 'string' ||
    typeof kind !== 'string' ||
    !KINDS.has(kind) ||
    !isInt(perWeek) ||
    perWeek < 1 ||
    perWeek > 7 ||
    typeof today !== 'string' ||
    !STATES.has(today) ||
    !isInt(weekDone) ||
    !isInt(streak) ||
    typeof streakUnit !== 'string' ||
    !UNITS.has(streakUnit) ||
    !Array.isArray(days)
  ) {
    return null;
  }
  const parsedParams = parseParams(kind as HabitKind, params);
  if (!parsedParams) return null;
  const parsedDays: HabitDay[] = [];
  for (const item of days) {
    if (
      !isRecord(item) ||
      typeof item.date !== 'string' ||
      typeof item.state !== 'string' ||
      !STATES.has(item.state)
    ) {
      return null;
    }
    parsedDays.push({ date: item.date, state: item.state as DayState });
  }
  return {
    id,
    name,
    kind: kind as HabitKind,
    params: parsedParams,
    perWeek,
    today: today as DayState,
    weekDone,
    streak,
    streakUnit: streakUnit as StreakUnit,
    days: parsedDays,
  };
}

export function parseHabitsResponse(raw: unknown): Habit[] | null {
  if (!isRecord(raw) || !Array.isArray(raw.habits)) return null;
  const out: Habit[] = [];
  for (const item of raw.habits) {
    const parsed = parseHabit(item);
    if (!parsed) return null;
    out.push(parsed);
  }
  return out;
}

export function parseHabitResponse(raw: unknown): Habit | null {
  return isRecord(raw) ? parseHabit(raw.habit) : null;
}

export function formatHours(hours: number): string {
  return Number.isInteger(hours) ? String(hours) : String(Math.round(hours * 10) / 10);
}

/** Human summary of what counts for a habit. */
export function habitRuleText(habit: Pick<Habit, 'kind' | 'params'>): string {
  if (habit.kind === 'nfc') {
    const tagIds = 'tagIds' in habit.params ? habit.params.tagIds : [];
    if (tagIds.length === 0) return 'Link a tag from your phone';
    return tagIds.length === 1 ? 'Tap the tag' : `Tap one of ${tagIds.length} tags`;
  }
  if (habit.kind === 'workout') {
    const min = 'minMinutes' in habit.params ? habit.params.minMinutes : 0;
    return `${min} min workout`;
  }
  if (habit.kind === 'sleep') {
    const hours = 'minHours' in habit.params ? habit.params.minHours : 0;
    const bed = 'bedBefore' in habit.params ? habit.params.bedBefore : null;
    const base = `${formatHours(hours)} h sleep`;
    return bed ? `${base}, in bed by ${bed}` : base;
  }
  const steps = 'minSteps' in habit.params ? habit.params.minSteps : 0;
  return `${INT_FORMAT.format(steps)} steps`;
}

export function needsNfcTag(habit: Pick<Habit, 'kind' | 'params'>): boolean {
  return habit.kind === 'nfc' && 'tagIds' in habit.params && habit.params.tagIds.length === 0;
}

export function formatStreak(streak: number, unit: StreakUnit): string {
  return `${streak} ${streak === 1 ? unit : `${unit}s`}`;
}

export function stateLabel(state: DayState): string {
  if (state === 'done') return 'done';
  if (state === 'missed') return 'missed';
  if (state === 'pending') return 'pending';
  if (state === 'unknown') return 'no phone data';
  return 'before created';
}

/** Groups chronological day entries into ISO week columns (Monday at index 0 .. Sunday at 6). */
export function groupIntoWeeks(days: readonly HabitDay[]): Array<Array<HabitDay | null>> {
  const weeks: Array<Array<HabitDay | null>> = [];
  for (const day of days) {
    const parts = day.date.split('-').map(Number);
    const y = parts[0];
    const m = parts[1];
    const d = parts[2];
    if (y === undefined || m === undefined || d === undefined) continue;
    const jsDay = new Date(Date.UTC(y, m - 1, d)).getUTCDay();
    const monIndex = (jsDay + 6) % 7;
    if (weeks.length === 0 || monIndex === 0) {
      weeks.push([null, null, null, null, null, null, null]);
    }
    const current = weeks[weeks.length - 1];
    if (current) current[monIndex] = day;
  }
  return weeks;
}

export interface HabitDraft {
  name: string;
  kind: HabitKind;
  perWeek: number;
  tagIdsText: string;
  minMinutes: string;
  minHours: string;
  bedBefore: string;
  minSteps: string;
}

export function draftFromHabit(habit?: Habit | null): HabitDraft {
  if (!habit) {
    return {
      name: '',
      kind: 'nfc',
      perWeek: 7,
      tagIdsText: '',
      minMinutes: '20',
      minHours: '7',
      bedBefore: '',
      minSteps: '6000',
    };
  }
  return {
    name: habit.name,
    kind: habit.kind,
    perWeek: habit.perWeek,
    tagIdsText: 'tagIds' in habit.params ? habit.params.tagIds.join(', ') : '',
    minMinutes: 'minMinutes' in habit.params ? String(habit.params.minMinutes) : '20',
    minHours: 'minHours' in habit.params ? formatHours(habit.params.minHours) : '7',
    bedBefore: 'bedBefore' in habit.params && habit.params.bedBefore ? habit.params.bedBefore : '',
    minSteps: 'minSteps' in habit.params ? String(habit.params.minSteps) : '6000',
  };
}

export function validateHabitDraft(
  draft: HabitDraft,
): { ok: true; body: UpsertHabitBody } | { ok: false; error: string } {
  const name = draft.name.trim();
  if (!name || name.length > 100) {
    return { ok: false, error: 'Enter a habit name (1–100 characters).' };
  }
  if (!Number.isInteger(draft.perWeek) || draft.perWeek < 1 || draft.perWeek > 7) {
    return { ok: false, error: 'Days per week must be between 1 and 7.' };
  }
  if (draft.kind === 'nfc') {
    const tagIds = draft.tagIdsText
      .split(',')
      .map((s) => s.trim())
      .filter((s) => s.length > 0);
    return { ok: true, body: { name, kind: 'nfc', params: { tagIds }, perWeek: draft.perWeek } };
  }
  if (draft.kind === 'workout') {
    const n = Number(draft.minMinutes.trim());
    if (!Number.isInteger(n) || n < 1 || n > 1440) {
      return { ok: false, error: 'Workout minutes must be a whole number from 1 to 1440.' };
    }
    return {
      ok: true,
      body: { name, kind: 'workout', params: { minMinutes: n }, perWeek: draft.perWeek },
    };
  }
  if (draft.kind === 'sleep') {
    const hours = Number(draft.minHours.trim().replace(',', '.'));
    if (!Number.isFinite(hours) || hours <= 0 || hours > 24) {
      return { ok: false, error: 'Minimum sleep hours must be between 0.5 and 24.' };
    }
    const bed = draft.bedBefore.trim();
    if (bed.length > 0 && !HHMM_RE.test(bed)) {
      return { ok: false, error: 'In bed by must be HH:MM (24-hour), or leave blank.' };
    }
    return {
      ok: true,
      body: {
        name,
        kind: 'sleep',
        params: { minHours: hours, bedBefore: bed.length > 0 ? bed : null },
        perWeek: draft.perWeek,
      },
    };
  }
  const steps = Number(draft.minSteps.trim().replace(/,/g, ''));
  if (!Number.isInteger(steps) || steps < 1 || steps > 200_000) {
    return { ok: false, error: 'Steps must be a whole number from 1 to 200,000.' };
  }
  return {
    ok: true,
    body: { name, kind: 'steps', params: { minSteps: steps }, perWeek: draft.perWeek },
  };
}

export function habitsErrorMessage(
  failure: HabitFailure | null,
  action: 'load' | 'save' | 'delete',
): string {
  if (!failure || failure.isNetwork) {
    if (action === 'load') return 'Could not reach the server.';
    return `Could not reach the server. Changes may not have been ${action === 'delete' ? 'deleted' : 'saved'}.`;
  }
  if (failure.status === 401) return 'The server rejected this token.';
  if (failure.status === 403) {
    const scope = action === 'load' ? 'read:health' : 'write:health';
    return `This token lacks ${scope}.`;
  }
  if (failure.status === 400) return 'Check the habit details and try again.';
  return action === 'load'
    ? 'Could not load habits right now.'
    : `Could not ${action === 'delete' ? 'delete' : 'save'} this habit right now.`;
}
