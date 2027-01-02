import {
  bkkPartsFromMs,
  diffDays,
  formatBkkIso,
  formatShortDateLabel,
  msFromBkkDateMinutes,
  parseBkkIsoMs,
  parseDateKey,
} from './bkk';

export const MIN_BLOCK_MINUTES = 15;
export const MAX_BLOCK_MINUTES = 1440;
export const TIME_STEP_MINUTES = 15;

export const LENGTH_PRESETS = [
  { minutes: 15, label: '15 min' },
  { minutes: 30, label: '30 min' },
  { minutes: 60, label: '1 h' },
  { minutes: 120, label: '2 h' },
] as const;

const COLON_TIME_RE = /^(\d{1,2}):(\d{2})$/;
const DIGITS_ONLY_RE = /^\d{1,4}$/;
const INT_RE = /^\d+$/;

function pad2(n: number): string {
  return String(Math.floor(Math.abs(n))).padStart(2, '0');
}

/**
 * Parses a typed 24-hour clock string into minutes of day (`0..1439`).
 * Accepts `H:mm`, `HH:mm`, `H`, `HH`, `Hmm`, and `HHmm` (e.g. `"930"`, `"9:30"`, `"0930"`, `"14"`).
 * Rejects `24:00`, AM/PM text, negative values, and out-of-range hours/minutes.
 */
export function parseClock24(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;

  const colon = COLON_TIME_RE.exec(trimmed);
  if (colon) {
    const h = Number(colon[1]);
    const m = Number(colon[2]);
    if (h < 0 || h > 23 || m < 0 || m > 59) return null;
    return h * 60 + m;
  }

  if (!DIGITS_ONLY_RE.test(trimmed)) return null;
  if (trimmed.length <= 2) {
    const h = Number(trimmed);
    if (h < 0 || h > 23) return null;
    return h * 60;
  }
  const splitAt = trimmed.length === 3 ? 1 : 2;
  const h = Number(trimmed.slice(0, splitAt));
  const m = Number(trimmed.slice(splitAt));
  if (h < 0 || h > 23 || m < 0 || m > 59) return null;
  return h * 60 + m;
}

/** Formats minutes of day as 24-hour `HH:mm` (`00:00`..`23:59`), wrapping across midnight. */
export function formatClock24(minutesOfDay: number): string {
  const wrapped = ((Math.round(minutesOfDay) % 1440) + 1440) % 1440;
  return `${pad2(Math.floor(wrapped / 60))}:${pad2(wrapped % 60)}`;
}

/** Normalises a valid 24-hour clock input to `HH:mm`, or returns `null` if invalid. */
export function normalizeClock24(raw: string): string | null {
  const mins = parseClock24(raw);
  return mins === null ? null : formatClock24(mins);
}

/**
 * Steps a clock time (`0..1439`) to the next/previous multiple of `step` minutes,
 * wrapping cleanly across midnight.
 */
export function stepClock24(
  minutesOfDay: number,
  dir: 1 | -1,
  step = TIME_STEP_MINUTES,
): number {
  const wrapped = ((Math.round(minutesOfDay) % 1440) + 1440) % 1440;
  if (dir === 1) {
    return ((Math.floor(wrapped / step) + 1) * step) % 1440;
  }
  return (((Math.ceil(wrapped / step) - 1) * step) % 1440 + 1440) % 1440;
}

export function splitLengthMinutes(totalMinutes: number): { hours: number; minutes: number } {
  const safe = Math.max(0, Math.round(totalMinutes));
  return { hours: Math.floor(safe / 60), minutes: safe % 60 };
}

/**
 * Steps a block length to the next/previous multiple of `step` minutes,
 * clamped to `[MIN_BLOCK_MINUTES, MAX_BLOCK_MINUTES]`.
 */
export function stepLengthMinutes(
  currentMinutes: number,
  dir: 1 | -1,
  step = TIME_STEP_MINUTES,
): number {
  if (dir === 1) {
    return Math.min(MAX_BLOCK_MINUTES, (Math.floor(currentMinutes / step) + 1) * step);
  }
  return Math.max(MIN_BLOCK_MINUTES, (Math.ceil(currentMinutes / step) - 1) * step);
}

/**
 * Parses hours and minutes input strings into a total length in minutes.
 * Returns either `{ ok: true, minutes }` or `{ ok: false, error }`.
 */
export function parseLengthFields(
  hoursRaw: string,
  minutesRaw: string,
  allowOutOfRangeMinutes?: number,
): { ok: true; minutes: number } | { ok: false; error: string } {
  const hStr = hoursRaw.trim() || '0';
  const mStr = minutesRaw.trim() || '0';
  if (!INT_RE.test(hStr) || !INT_RE.test(mStr)) {
    return { ok: false, error: 'Enter whole numbers for hours and minutes.' };
  }
  const h = Number(hStr);
  const m = Number(mStr);
  if (m > 59) {
    return { ok: false, error: 'Minutes must be between 0 and 59.' };
  }
  const total = h * 60 + m;
  if (allowOutOfRangeMinutes !== undefined && total === allowOutOfRangeMinutes && total > 0) {
    return { ok: true, minutes: total };
  }
  if (total < MIN_BLOCK_MINUTES || total > MAX_BLOCK_MINUTES) {
    return { ok: false, error: 'Length must be between 15 min and 24 h.' };
  }
  return { ok: true, minutes: total };
}

/** Computes a block's real duration in whole minutes from its start and end ISO timestamps. */
export function computeBlockLengthMinutes(startIso: string, endIso: string): number | null {
  const startMs = parseBkkIsoMs(startIso);
  const endMs = parseBkkIsoMs(endIso);
  if (startMs === null || endMs === null || endMs <= startMs) return null;
  return Math.round((endMs - startMs) / 60_000);
}

/** Computes a block's duration from `startTime` and `endTime` (`HH:mm`, allowing `24:00` end). */
export function lengthFromStartEndStrings(startTime: string, endTime: string): number {
  const startMin = parseClock24(startTime);
  if (startMin === null) return 60;
  const endMin = endTime.trim() === '24:00' ? 1440 : parseClock24(endTime);
  if (endMin === null) return 60;
  if (endMin > startMin) return Math.min(MAX_BLOCK_MINUTES, endMin - startMin);
  return 60;
}

export interface ComputedEnd {
  dateKey: string;
  time: string;
  endIso: string;
  dayOffset: number;
  label: string;
}

/**
 * Computes the Bangkok end date/time, RFC3339 timestamp, and display hint
 * for a block starting at `dateKey` + `startTime` lasting `lengthMinutes`.
 */
export function computeEndFromStartAndLength(
  dateKey: string,
  startTime: string,
  lengthMinutes: number,
): ComputedEnd | null {
  if (!parseDateKey(dateKey)) return null;
  const startMin = parseClock24(startTime);
  if (startMin === null) return null;
  if (!Number.isFinite(lengthMinutes) || lengthMinutes <= 0 || lengthMinutes > MAX_BLOCK_MINUTES) {
    return null;
  }
  const startMs = msFromBkkDateMinutes(dateKey, startMin);
  const endMs = startMs + Math.round(lengthMinutes) * 60_000;
  const endParts = bkkPartsFromMs(endMs);
  const dayOffset = diffDays(dateKey, endParts.dateKey);
  const time = formatClock24(endParts.minutesOfDay);
  const endIso = formatBkkIso(endMs);
  const label =
    dayOffset === 0 ? `Ends ${time}` : `Ends ${time} (${formatShortDateLabel(endParts.dateKey)})`;
  return {
    dateKey: endParts.dateKey,
    time,
    endIso,
    dayOffset,
    label,
  };
}
