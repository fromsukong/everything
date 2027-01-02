import type { CalendarViewMode } from './types';

export const BKK_OFFSET_MS = 7 * 3600 * 1000;
export const BKK_OFFSET_STR = '+07:00';
export const DAY_MS = 86_400_000;

const DATE_KEY_RE = /^(\d{4})-(\d{2})-(\d{2})$/;
const TIME_HHMM_RE = /^(\d{2}):(\d{2})$/;

const MONTH_NAMES = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
] as const;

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

const WEEKDAY_SHORT_MON0 = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'] as const;
const WEEKDAY_LONG_MON0 = [
  'Monday',
  'Tuesday',
  'Wednesday',
  'Thursday',
  'Friday',
  'Saturday',
  'Sunday',
] as const;

function pad2(n: number): string {
  return String(Math.floor(Math.abs(n))).padStart(2, '0');
}

function pad4(n: number): string {
  return String(n).padStart(4, '0');
}

export interface BkkParts {
  dateKey: string;
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
  minutesOfDay: number;
  /** 0 = Monday .. 6 = Sunday */
  weekday: number;
}

export function parseDateKey(dateKey: string): { year: number; month: number; day: number } | null {
  const m = DATE_KEY_RE.exec(dateKey.trim());
  if (!m) return null;
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return null;
  return { year, month, day };
}

export function makeDateKey(year: number, month: number, day: number): string {
  const d = new Date(Date.UTC(year, month - 1, day));
  return `${pad4(d.getUTCFullYear())}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}`;
}

export function bkkPartsFromMs(epochMs: number): BkkParts {
  const shifted = new Date(epochMs + BKK_OFFSET_MS);
  const year = shifted.getUTCFullYear();
  const month = shifted.getUTCMonth() + 1;
  const day = shifted.getUTCDate();
  const hour = shifted.getUTCHours();
  const minute = shifted.getUTCMinutes();
  const second = shifted.getUTCSeconds();
  const sun0 = shifted.getUTCDay();
  const weekday = (sun0 + 6) % 7;
  return {
    dateKey: `${pad4(year)}-${pad2(month)}-${pad2(day)}`,
    year,
    month,
    day,
    hour,
    minute,
    second,
    minutesOfDay: hour * 60 + minute,
    weekday,
  };
}

export function nowBkkDateKey(nowMs = Date.now()): string {
  return bkkPartsFromMs(nowMs).dateKey;
}

export function nowBkkMinutes(nowMs = Date.now()): number {
  const p = bkkPartsFromMs(nowMs);
  return p.hour * 60 + p.minute;
}

export function parseBkkIsoMs(iso: string): number | null {
  const ms = Date.parse(iso);
  return Number.isNaN(ms) ? null : ms;
}

/**
 * Converts a Bangkok date key and minutes offset from midnight (can exceed 1440 or be negative)
 * into UTC epoch milliseconds. Independent of the host machine timezone.
 */
export function msFromBkkDateMinutes(dateKey: string, minutesOfDay: number): number {
  const p = parseDateKey(dateKey);
  if (!p) return 0;
  return Date.UTC(p.year, p.month - 1, p.day, 0, minutesOfDay, 0) - BKK_OFFSET_MS;
}

export function dayBoundsBkkMs(dateKey: string): { startMs: number; endMs: number } {
  const startMs = msFromBkkDateMinutes(dateKey, 0);
  return { startMs, endMs: startMs + DAY_MS };
}

/** Formats UTC epoch milliseconds as RFC3339 in Asia/Bangkok (`+07:00`). */
export function formatBkkIso(epochMs: number): string {
  const p = bkkPartsFromMs(epochMs);
  return `${p.dateKey}T${pad2(p.hour)}:${pad2(p.minute)}:${pad2(p.second)}${BKK_OFFSET_STR}`;
}

export function parseTimeHHMM(raw: string): number | null {
  const trimmed = raw.trim();
  if (trimmed === '24:00') return 1440;
  const m = TIME_HHMM_RE.exec(trimmed);
  if (!m) return null;
  const h = Number(m[1]);
  const min = Number(m[2]);
  if (h < 0 || h > 23 || min < 0 || min > 59) return null;
  return h * 60 + min;
}

export function minutesToHHMM(totalMinutes: number, allow24 = false): string {
  const clamped = Math.max(0, Math.min(allow24 ? 1440 : 1439, Math.round(totalMinutes)));
  if (allow24 && clamped === 1440) return '24:00';
  const wrapped = clamped % 1440;
  return `${pad2(Math.floor(wrapped / 60))}:${pad2(wrapped % 60)}`;
}

export function formatBkkIsoFromDateAndTime(dateKey: string, timeHHMM: string): string | null {
  if (!parseDateKey(dateKey)) return null;
  const mins = parseTimeHHMM(timeHHMM);
  if (mins === null) return null;
  return formatBkkIso(msFromBkkDateMinutes(dateKey, mins));
}

export function formatTimeRange(startMin: number, endMin: number): string {
  return `${minutesToHHMM(startMin, false)}\u2013${minutesToHHMM(endMin, true)}`;
}

export function addDays(dateKey: string, delta: number): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  return makeDateKey(p.year, p.month, p.day + delta);
}

export function diffDays(fromKey: string, toKey: string): number {
  const a = parseDateKey(fromKey);
  const b = parseDateKey(toKey);
  if (!a || !b) return 0;
  const msA = Date.UTC(a.year, a.month - 1, a.day);
  const msB = Date.UTC(b.year, b.month - 1, b.day);
  return Math.round((msB - msA) / DAY_MS);
}

export function weekdayMon0(dateKey: string): number {
  const p = parseDateKey(dateKey);
  if (!p) return 0;
  const sun0 = new Date(Date.UTC(p.year, p.month - 1, p.day)).getUTCDay();
  return (sun0 + 6) % 7;
}

export function startOfWeekMonday(dateKey: string): string {
  return addDays(dateKey, -weekdayMon0(dateKey));
}

export function monthStartKey(dateKey: string): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  return makeDateKey(p.year, p.month, 1);
}

export function monthEndKey(dateKey: string): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  return makeDateKey(p.year, p.month + 1, 0);
}

export function addMonths(dateKey: string, delta: number): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  const target = new Date(Date.UTC(p.year, p.month - 1 + delta, 1));
  const lastDay = new Date(Date.UTC(target.getUTCFullYear(), target.getUTCMonth() + 1, 0)).getUTCDate();
  return makeDateKey(target.getUTCFullYear(), target.getUTCMonth() + 1, Math.min(p.day, lastDay));
}

/** Builds Monday-first week rows covering the month of `dateKey` (5 or 6 rows). */
export function buildMonthGrid(dateKey: string): string[][] {
  const first = monthStartKey(dateKey);
  const last = monthEndKey(dateKey);
  const gridStart = startOfWeekMonday(first);
  const totalDays = diffDays(gridStart, last) + 1;
  const rowsCount = Math.ceil(totalDays / 7);
  const rows: string[][] = [];
  for (let r = 0; r < rowsCount; r += 1) {
    const row: string[] = [];
    for (let c = 0; c < 7; c += 1) {
      row.push(addDays(gridStart, r * 7 + c));
    }
    rows.push(row);
  }
  return rows;
}

export function visibleRangeForView(
  view: CalendarViewMode,
  anchorDate: string,
): { from: string; to: string } {
  if (view === 'day') {
    return { from: anchorDate, to: anchorDate };
  }
  if (view === 'week') {
    const start = startOfWeekMonday(anchorDate);
    return { from: start, to: addDays(start, 6) };
  }
  const rows = buildMonthGrid(anchorDate);
  const from = rows[0]?.[0] ?? monthStartKey(anchorDate);
  const lastRow = rows[rows.length - 1];
  const to = lastRow?.[6] ?? monthEndKey(anchorDate);
  return { from, to };
}

export function formatDayHeaderParts(dateKey: string): { weekday: string; dayNum: string } {
  const p = parseDateKey(dateKey);
  if (!p) return { weekday: '', dayNum: dateKey };
  return {
    weekday: WEEKDAY_SHORT_MON0[weekdayMon0(dateKey)] ?? '',
    dayNum: String(p.day),
  };
}

export function formatMonthTitle(dateKey: string): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  return `${MONTH_NAMES[p.month - 1] ?? ''} ${p.year}`;
}

export function formatShortDateLabel(dateKey: string): string {
  const p = parseDateKey(dateKey);
  if (!p) return dateKey;
  return `${MONTH_SHORT[p.month - 1] ?? ''} ${p.day}`;
}

export function formatPeriodTitle(view: CalendarViewMode, anchorDate: string): string {
  const p = parseDateKey(anchorDate);
  if (!p) return anchorDate;
  if (view === 'day') {
    const wd = WEEKDAY_LONG_MON0[weekdayMon0(anchorDate)] ?? '';
    return `${wd}, ${MONTH_NAMES[p.month - 1] ?? ''} ${p.day}, ${p.year}`;
  }
  if (view === 'month') {
    return formatMonthTitle(anchorDate);
  }
  const startKey = startOfWeekMonday(anchorDate);
  const endKey = addDays(startKey, 6);
  const s = parseDateKey(startKey);
  const e = parseDateKey(endKey);
  if (!s || !e) return anchorDate;
  if (s.year === e.year && s.month === e.month) {
    return `${MONTH_NAMES[s.month - 1] ?? ''} ${s.year}`;
  }
  if (s.year === e.year) {
    return `${MONTH_SHORT[s.month - 1] ?? ''} – ${MONTH_SHORT[e.month - 1] ?? ''} ${s.year}`;
  }
  return `${MONTH_SHORT[s.month - 1] ?? ''} ${s.year} – ${MONTH_SHORT[e.month - 1] ?? ''} ${e.year}`;
}

export function formatHourLabel(hour: number): string {
  if (hour === 0) return '';
  return `${pad2(hour)}:00`;
}

export function formatIsoDateKey(iso: string): string {
  const ms = parseBkkIsoMs(iso);
  if (ms === null) return iso.slice(0, 10);
  return bkkPartsFromMs(ms).dateKey;
}

export function formatIsoClockHHMM(iso: string): string {
  const ms = parseBkkIsoMs(iso);
  if (ms === null) return '00:00';
  const p = bkkPartsFromMs(ms);
  return `${pad2(p.hour)}:${pad2(p.minute)}`;
}
