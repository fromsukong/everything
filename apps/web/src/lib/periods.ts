// Pure personal-year / quarter helpers, "By when" chooser logic, goal grouping,
// and project period summaries. Never logs birth dates.

import type { ParaItem } from '@everything/api-contract';
import { diffDays } from './bkk';
import { type Goal, formatShortDate } from './goals';

export interface DateSpan {
  start: string;
  end: string;
}

export interface QuarterPeriod {
  number: number;
  start: string;
  end: string;
}

export interface UpcomingQuarter {
  age: number;
  number: number;
  start: string;
  end: string;
}

export interface LifePeriods {
  age: number;
  year: DateSpan;
  current: QuarterPeriod;
  upcoming: UpcomingQuarter[];
}

export interface ProfileView {
  birthDate: string | null;
  periods: LifePeriods | null;
}

const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function isIsoDate(v: unknown): v is string {
  return typeof v === 'string' && DATE_RE.test(v);
}

function parseUpcomingQuarter(raw: unknown): UpcomingQuarter | null {
  if (!isRecord(raw)) return null;
  if (
    typeof raw.age !== 'number' ||
    !Number.isInteger(raw.age) ||
    typeof raw.number !== 'number' ||
    !Number.isInteger(raw.number) ||
    raw.number < 1 ||
    raw.number > 4 ||
    !isIsoDate(raw.start) ||
    !isIsoDate(raw.end)
  ) {
    return null;
  }
  return { age: raw.age, number: raw.number, start: raw.start, end: raw.end };
}

export function parseProfileView(raw: unknown): ProfileView | null {
  if (!isRecord(raw)) return null;
  const { birthDate, periods } = raw;
  if (birthDate !== null && birthDate !== undefined && !isIsoDate(birthDate)) return null;
  if (periods === null || periods === undefined) {
    return {
      birthDate: typeof birthDate === 'string' ? birthDate : null,
      periods: null,
    };
  }
  if (!isRecord(periods)) return null;
  const { age, year, current, upcoming } = periods;
  if (
    typeof age !== 'number' ||
    !Number.isInteger(age) ||
    !isRecord(year) ||
    !isIsoDate(year.start) ||
    !isIsoDate(year.end) ||
    !isRecord(current) ||
    typeof current.number !== 'number' ||
    !Number.isInteger(current.number) ||
    current.number < 1 ||
    current.number > 4 ||
    !isIsoDate(current.start) ||
    !isIsoDate(current.end) ||
    !Array.isArray(upcoming)
  ) {
    return null;
  }
  const parsedUpcoming: UpcomingQuarter[] = [];
  for (const item of upcoming) {
    const q = parseUpcomingQuarter(item);
    if (!q) return null;
    parsedUpcoming.push(q);
  }
  return {
    birthDate: typeof birthDate === 'string' ? birthDate : null,
    periods: {
      age,
      year: { start: year.start, end: year.end },
      current: { number: current.number, start: current.start, end: current.end },
      upcoming: parsedUpcoming,
    },
  };
}

export function quarterTag(age: number, number: number): string {
  return `age ${age} Q${number}`;
}

export function daysLeft(targetIso: string, todayIso: string): number {
  return diffDays(todayIso, targetIso);
}

export function formatDaysLeft(targetIso: string, todayIso: string): string {
  const days = daysLeft(targetIso, todayIso);
  if (days < -1) return `${Math.abs(days)} days overdue`;
  if (days === -1) return '1 day overdue';
  if (days === 0) return 'Due today';
  if (days === 1) return '1 day left';
  return `${days} days left`;
}

export function elapsedPercent(startIso: string, endIso: string, todayIso: string): number {
  if (todayIso <= startIso) return 0;
  if (todayIso >= endIso) return 100;
  const total = diffDays(startIso, endIso);
  if (total <= 0) return 100;
  const elapsed = diffDays(startIso, todayIso);
  return Math.max(0, Math.min(100, Math.round((elapsed / total) * 100)));
}

export function nextQuarterOf(periods: LifePeriods | null): UpcomingQuarter | null {
  if (!periods) return null;
  return periods.upcoming[1] ?? null;
}

export function findMatchingQuarter(
  targetIso: string,
  periods: LifePeriods | null,
): UpcomingQuarter | null {
  if (!periods) return null;
  if (targetIso === periods.current.end) {
    return {
      age: periods.age,
      number: periods.current.number,
      start: periods.current.start,
      end: periods.current.end,
    };
  }
  return periods.upcoming.find((q) => q.end === targetIso) ?? null;
}

export type ByWhenKind = 'this_quarter' | 'next_quarter' | 'this_year' | 'custom' | 'none';

export interface ByWhenOption {
  kind: ByWhenKind;
  label: string;
}

export function byWhenOptions(periods: LifePeriods | null): ByWhenOption[] {
  if (!periods) {
    return [
      { kind: 'custom', label: 'Pick a date' },
      { kind: 'none', label: 'No date' },
    ];
  }
  const options: ByWhenOption[] = [
    {
      kind: 'this_quarter',
      label: `This quarter · ${formatShortDate(periods.current.end, true)}`,
    },
  ];
  const next = nextQuarterOf(periods);
  if (next) {
    options.push({
      kind: 'next_quarter',
      label: `Next quarter · ${formatShortDate(next.end, true)}`,
    });
  }
  options.push(
    {
      kind: 'this_year',
      label: `This year of yours · ${formatShortDate(periods.year.end, true)}`,
    },
    { kind: 'custom', label: 'Pick a date' },
    { kind: 'none', label: 'No date' },
  );
  return options;
}

export function inferByWhenChoice(
  startDate: string,
  targetDate: string,
  periods: LifePeriods | null,
): ByWhenKind {
  const target = targetDate.trim();
  if (!target) return 'none';
  if (!periods) return 'custom';
  if (target === periods.current.end) return 'this_quarter';
  const next = nextQuarterOf(periods);
  if (next && target === next.end && startDate.trim() === next.start) return 'next_quarter';
  if (target === periods.year.end) return 'this_year';
  return 'custom';
}

/**
 * Applies a "By when" choice and returns the resulting `{ startDate, targetDate }`.
 * - `next_quarter` sets both `startDate` and `targetDate` to the next quarter's span.
 * - `this_quarter` / `this_year` restore `baseStartDate` if it fits on or before the target.
 * - `none` clears `targetDate` while preserving `baseStartDate`.
 * - `custom` keeps the current `targetDate` and restores `baseStartDate` if moving off `next_quarter`.
 */
export function applyByWhenChoice(
  kind: ByWhenKind,
  current: { startDate: string; targetDate: string },
  baseStartDate: string,
  periods: LifePeriods | null,
  fallbackStartDate = '',
): { startDate: string; targetDate: string } {
  const restoreStart = (maxEnd: string): string => {
    const candidate = baseStartDate.trim();
    if (!candidate) return '';
    if (maxEnd && candidate > maxEnd) return fallbackStartDate;
    return candidate;
  };

  if (kind === 'none') {
    return { startDate: restoreStart(''), targetDate: '' };
  }
  if (kind === 'this_quarter' && periods) {
    const targetDate = periods.current.end;
    return { startDate: restoreStart(targetDate), targetDate };
  }
  if (kind === 'next_quarter' && periods) {
    const next = nextQuarterOf(periods);
    if (next) return { startDate: next.start, targetDate: next.end };
  }
  if (kind === 'this_year' && periods) {
    const targetDate = periods.year.end;
    return { startDate: restoreStart(targetDate), targetDate };
  }
  // custom: preserve current targetDate, and if it was just on next_quarter keep current startDate
  return {
    startDate: current.startDate.trim(),
    targetDate: current.targetDate.trim(),
  };
}

export type GoalGroupKey = 'past_due' | 'this_quarter' | 'next_quarter' | 'later' | 'no_date';

export interface GoalGroup {
  key: GoalGroupKey;
  title: string;
  meta: string | null;
  goals: Goal[];
}

export function onTrackSummary(activeGoals: readonly Goal[]): string {
  const onTrack = activeGoals.filter((g) => g.progress.pace === 'on_track').length;
  return `${onTrack} of ${activeGoals.length} on track`;
}

function sortByTargetDate(goals: Goal[]): Goal[] {
  return [...goals].sort((a, b) => {
    const ta = a.targetDate ?? '';
    const tb = b.targetDate ?? '';
    if (ta === tb) return 0;
    if (!ta) return 1;
    if (!tb) return -1;
    return ta.localeCompare(tb);
  });
}

/**
 * Groups active goals by target date in fixed display order:
 * Past due, This quarter (with "age N Qk" and days left), Next quarter, Later, No date.
 * Empty groups are omitted.
 */
export function groupActiveGoals(
  activeGoals: readonly Goal[],
  todayIso: string,
  periods: LifePeriods | null,
): GoalGroup[] {
  const buckets: Record<GoalGroupKey, Goal[]> = {
    past_due: [],
    this_quarter: [],
    next_quarter: [],
    later: [],
    no_date: [],
  };
  const next = nextQuarterOf(periods);

  for (const goal of activeGoals) {
    const target = goal.targetDate;
    if (!target) {
      buckets.no_date.push(goal);
    } else if (target < todayIso) {
      buckets.past_due.push(goal);
    } else if (periods && target <= periods.current.end) {
      buckets.this_quarter.push(goal);
    } else if (periods && next && target <= next.end) {
      buckets.next_quarter.push(goal);
    } else {
      buckets.later.push(goal);
    }
  }

  const thisQuarterMeta = periods
    ? `${quarterTag(periods.age, periods.current.number)} · ${formatDaysLeft(periods.current.end, todayIso)}`
    : null;

  const ordered: GoalGroup[] = [
    { key: 'past_due', title: 'Past due', meta: null, goals: sortByTargetDate(buckets.past_due) },
    {
      key: 'this_quarter',
      title: 'This quarter',
      meta: thisQuarterMeta,
      goals: sortByTargetDate(buckets.this_quarter),
    },
    {
      key: 'next_quarter',
      title: 'Next quarter',
      meta: next ? quarterTag(next.age, next.number) : null,
      goals: sortByTargetDate(buckets.next_quarter),
    },
    { key: 'later', title: 'Later', meta: null, goals: sortByTargetDate(buckets.later) },
    { key: 'no_date', title: 'No date', meta: null, goals: buckets.no_date },
  ];

  return ordered.filter((group) => group.goals.length > 0);
}

export function formatPeriodRange(startDate: string | null, targetDate: string | null): string {
  if (startDate && targetDate) {
    const sameYear = startDate.slice(0, 4) === targetDate.slice(0, 4);
    return `${formatShortDate(startDate, !sameYear)} – ${formatShortDate(targetDate, true)}`;
  }
  if (targetDate) return `by ${formatShortDate(targetDate, true)}`;
  if (startDate) return `from ${formatShortDate(startDate, true)}`;
  return '';
}

export interface ProjectPeriodSummary {
  rangeText: string;
  startDate: string | null;
  targetDate: string | null;
  quarterLabel: string | null;
  daysLeftText: string | null;
  overdue: boolean;
  elapsedPercent: number | null;
}

export function projectPeriodSummary(
  item: Pick<ParaItem, 'startDate' | 'targetDate' | 'createdAt' | 'status'>,
  todayIso: string,
  periods: LifePeriods | null,
): ProjectPeriodSummary | null {
  const startDate = item.startDate ?? null;
  const targetDate = item.targetDate ?? null;
  if (!startDate && !targetDate) return null;

  const isDone = item.status === 'done' || item.status === 'archived';
  const matched = targetDate ? findMatchingQuarter(targetDate, periods) : null;
  const remaining = targetDate ? daysLeft(targetDate, todayIso) : null;
  const overdue = !isDone && remaining !== null && remaining < 0;

  let barPercent: number | null = null;
  if (startDate && targetDate) {
    barPercent = elapsedPercent(startDate, targetDate, todayIso);
  } else if (targetDate && item.createdAt && DATE_RE.test(item.createdAt.slice(0, 10))) {
    const createdDate = item.createdAt.slice(0, 10);
    if (createdDate <= targetDate) {
      barPercent = elapsedPercent(createdDate, targetDate, todayIso);
    }
  }

  return {
    rangeText: formatPeriodRange(startDate, targetDate),
    startDate,
    targetDate,
    quarterLabel: matched ? quarterTag(matched.age, matched.number) : null,
    daysLeftText: targetDate && !isDone ? formatDaysLeft(targetDate, todayIso) : null,
    overdue,
    elapsedPercent: barPercent,
  };
}
