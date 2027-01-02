// Sleep and weight: strict response parsing, display rules and input parsing.
// The rules mirror the Android Body screen (ui/screens/BodyScreen.kt) and the server's
// `HealthSummary` (crates/domain/src/health.rs). Nothing here ever logs.

import { bkkPartsFromMs, parseBkkIsoMs } from './bkk';

export const DEFAULT_TARGET_SLEEP_MINUTES = 480;
/** The phone shows this many nights and this many weights. */
export const BODY_ROW_LIMIT = 14;
/** Matches the server's `MIN_WEIGHT_KG` and `MAX_WEIGHT_KG`. */
export const MIN_WEIGHT_KG = 20;
export const MAX_WEIGHT_KG = 400;
export const INVALID_WEIGHT_MESSAGE = `Enter weight between ${MIN_WEIGHT_KG} and ${MAX_WEIGHT_KG} kg`;

export interface SleepNight {
  sleepDate: string;
  durationMinutes: number;
  napMinutes: number;
  source?: string;
}

export interface WeightEntry {
  id: string;
  deviceId: string;
  valueNum: number;
  measuredAt: string;
}

export interface BodySummary {
  targetSleepMinutes: number;
  /** Newest first. */
  sleepNights: SleepNight[];
  /** Newest first. */
  weightHistory: WeightEntry[];
}

export interface SleepRow {
  date: string;
  duration: string;
  nap: string | null;
  estimated: boolean;
  /** Share of the target, 0..1, for the bar. */
  fraction: number;
  reachedTarget: boolean;
}

export interface WeightRow {
  id: string;
  day: string;
  weight: string;
  /** Change since the next older entry shown; empty on the oldest. */
  delta: string;
}

const WEEKDAY_SHORT_MON0 = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] as const;
const MONTH_SHORT = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
] as const;

// Rounds halves up like the phone's `%.1f`; `toFixed` would show 71.85 as 71.8.
const ONE_DECIMAL = new Intl.NumberFormat('en-US', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
  useGrouping: false,
});

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value);
}

/** Returns null if any entry is invalid, so a change is never computed across a gap. */
function parseList<T>(raw: unknown, parse: (item: unknown) => T | null): T[] | null {
  if (!Array.isArray(raw)) return null;
  const out: T[] = [];
  for (const item of raw) {
    const parsed = parse(item);
    if (parsed === null) return null;
    out.push(parsed);
  }
  return out;
}

function parseNight(raw: unknown): SleepNight | null {
  if (!isRecord(raw)) return null;
  const { sleepDate, durationMinutes, napMinutes, source } = raw;
  if (typeof sleepDate !== 'string' || !isInteger(durationMinutes) || !isInteger(napMinutes)) {
    return null;
  }
  return typeof source === 'string'
    ? { sleepDate, durationMinutes, napMinutes, source }
    : { sleepDate, durationMinutes, napMinutes };
}

function parseWeight(raw: unknown): WeightEntry | null {
  if (!isRecord(raw)) return null;
  const { id, deviceId, valueNum, measuredAt } = raw;
  if (
    typeof id !== 'string' ||
    typeof deviceId !== 'string' ||
    typeof valueNum !== 'number' ||
    !Number.isFinite(valueNum) ||
    typeof measuredAt !== 'string'
  ) {
    return null;
  }
  return { id, deviceId, valueNum, measuredAt };
}

/** Parses `GET /v1/health/summary`. Returns null when the payload is not the expected shape. */
export function parseBodySummary(raw: unknown): BodySummary | null {
  if (!isRecord(raw)) return null;
  const { targetSleepMinutes } = raw;
  const sleepNights = parseList(raw.sleepNights, parseNight);
  const weightHistory = parseList(raw.weightHistory, parseWeight);
  if (!isInteger(targetSleepMinutes) || sleepNights === null || weightHistory === null) {
    return null;
  }
  return { targetSleepMinutes, sleepNights, weightHistory };
}

/** `7h 5m`, `8h` or `45m`. */
export function formatDuration(minutes: number): string {
  const safe = Math.max(0, minutes);
  const hours = Math.floor(safe / 60);
  const rest = safe % 60;
  if (hours > 0 && rest > 0) return `${hours}h ${rest}m`;
  return hours > 0 ? `${hours}h` : `${rest}m`;
}

export function formatNapBadge(napMinutes: number): string | null {
  return napMinutes > 0 ? `+${formatDuration(napMinutes)} nap` : null;
}

export function sleepRows(nights: readonly SleepNight[], targetMinutes: number): SleepRow[] {
  const target = targetMinutes > 0 ? targetMinutes : DEFAULT_TARGET_SLEEP_MINUTES;
  return nights.slice(0, BODY_ROW_LIMIT).map((night) => ({
    date: night.sleepDate.trim() || '—',
    duration: formatDuration(night.durationMinutes),
    nap: formatNapBadge(night.napMinutes),
    estimated: night.source === 'phone',
    fraction: Math.min(1, Math.max(0, night.durationMinutes / target)),
    reachedTarget: night.durationMinutes >= target,
  }));
}

export function formatWeightKg(valueKg: number): string {
  return `${ONE_DECIMAL.format(valueKg)} kg`;
}

export function formatWeightDelta(deltaKg: number): string {
  return `${deltaKg > 0 ? '+' : ''}${ONE_DECIMAL.format(deltaKg)}`;
}

/** The Asia/Bangkok day a weight was measured, as `Sat 2 Jan`. */
export function formatWeightDay(measuredAt: string): string {
  const ms = parseBkkIsoMs(measuredAt);
  if (ms === null) return measuredAt.slice(0, 10);
  const parts = bkkPartsFromMs(ms);
  const weekday = WEEKDAY_SHORT_MON0[parts.weekday] ?? '';
  return `${weekday} ${parts.day} ${MONTH_SHORT[parts.month - 1] ?? ''}`;
}

export function weightRows(history: readonly WeightEntry[]): WeightRow[] {
  const shown = history.slice(0, BODY_ROW_LIMIT);
  return shown.map((entry, index) => {
    const older = shown[index + 1];
    return {
      id: entry.id,
      day: formatWeightDay(entry.measuredAt),
      weight: formatWeightKg(entry.valueNum),
      delta: older ? formatWeightDelta(entry.valueNum - older.valueNum) : '',
    };
  });
}

/** The typed weight in kg, or null unless it is a plain number the server accepts. */
export function parseWeightKg(raw: string): number | null {
  const cleaned = raw.trim().replace(',', '.');
  if (!/^(\d+(\.\d*)?|\.\d+)$/.test(cleaned)) return null;
  const value = Number(cleaned);
  return value >= MIN_WEIGHT_KG && value <= MAX_WEIGHT_KG ? value : null;
}
