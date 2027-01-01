import type { ParaItem, TaskStatus } from '@everything/api-contract';

const BKK_TIMEZONE = 'Asia/Bangkok';

export function formatMinutes(totalMinutes: number): string {
  const safe = Math.max(0, Math.round(totalMinutes));
  const hours = Math.floor(safe / 60);
  const mins = safe % 60;
  if (hours === 0) {
    return `${mins}m`;
  }
  return mins === 0 ? `${hours}h` : `${hours}h ${mins}m`;
}

export function formatSavedTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return '--:--';
  }
  return new Intl.DateTimeFormat('en-GB', {
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(date);
}

export function formatShortDate(isoOrDate: string): string {
  const normalized = /^\d{4}-\d{2}-\d{2}$/.test(isoOrDate)
    ? `${isoOrDate}T00:00:00+07:00`
    : isoOrDate;
  const date = new Date(normalized);
  if (Number.isNaN(date.getTime())) {
    return isoOrDate;
  }
  return new Intl.DateTimeFormat('en-US', {
    timeZone: BKK_TIMEZONE,
    month: 'short',
    day: 'numeric',
  }).format(date);
}

export function formatDayHeading(dayKey: string): string {
  const date = new Date(`${dayKey}T00:00:00+07:00`);
  if (Number.isNaN(date.getTime())) {
    return dayKey;
  }
  return new Intl.DateTimeFormat('en-US', {
    timeZone: BKK_TIMEZONE,
    weekday: 'short',
    month: 'short',
    day: 'numeric',
  }).format(date);
}

export function formatLocalDayKey(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso.slice(0, 10);
  }
  const formatter = new Intl.DateTimeFormat('en-CA', {
    timeZone: BKK_TIMEZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  });
  return formatter.format(date);
}

export function formatClockBkk(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return new Intl.DateTimeFormat('en-GB', {
    timeZone: BKK_TIMEZONE,
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(date);
}

export function formatTimeRange(startIso: string, endIso: string, allDay: boolean): string {
  if (allDay) {
    return 'All day';
  }
  return `${formatClockBkk(startIso)}–${formatClockBkk(endIso)}`;
}

export function formatWeight(kg: number): string {
  return kg.toFixed(1);
}

export function toDatetimeLocalValue(date: Date): string {
  const pad = (value: number): string => String(value).padStart(2, '0');
  const year = date.getFullYear();
  const month = pad(date.getMonth() + 1);
  const day = pad(date.getDate());
  const hour = pad(date.getHours());
  const minute = pad(date.getMinutes());
  return `${year}-${month}-${day}T${hour}:${minute}`;
}

/**
 * Converts a `<input type="datetime-local">` value (`YYYY-MM-DDTHH:mm`) to an
 * RFC3339 timestamp with the browser's local timezone offset.
 */
export function toRfc3339Local(datetimeLocal: string): string | null {
  const trimmed = datetimeLocal.trim();
  const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(trimmed);
  if (!match) {
    return null;
  }
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = match[6] ? Number(match[6]) : 0;
  const localDate = new Date(year, month - 1, day, hour, minute, second);
  if (Number.isNaN(localDate.getTime())) {
    return null;
  }
  const offsetMinutes = -localDate.getTimezoneOffset();
  const sign = offsetMinutes >= 0 ? '+' : '-';
  const absOffset = Math.abs(offsetMinutes);
  const pad = (value: number): string => String(value).padStart(2, '0');
  const offsetHour = pad(Math.floor(absOffset / 60));
  const offsetMin = pad(absOffset % 60);
  return `${pad(year)}-${pad(month)}-${pad(day)}T${pad(hour)}:${pad(minute)}:${pad(second)}${sign}${offsetHour}:${offsetMin}`;
}

export function daysSince(iso: string | null | undefined, nowMs = Date.now()): number | null {
  if (!iso) {
    return null;
  }
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) {
    return null;
  }
  return Math.max(0, Math.floor((nowMs - ts) / 86_400_000));
}

export function isParaStale(item: ParaItem, nowMs = Date.now()): boolean {
  if (item.type === 'archive' || item.status === 'archived' || item.status === 'done') {
    return false;
  }
  const anchor = item.lastReviewedAt ?? item.createdAt ?? item.updatedAt;
  const age = daysSince(anchor, nowMs);
  if (age === null) {
    return false;
  }
  return age >= item.reviewCadenceDays;
}

export function safeExternalHref(raw: string | null | undefined): string | null {
  if (!raw) {
    return null;
  }
  try {
    const url = new URL(raw);
    if (url.protocol === 'https:' || url.protocol === 'http:') {
      return url.toString();
    }
    return null;
  } catch {
    return null;
  }
}

export function priorityLabel(priority: number): string {
  switch (priority) {
    case 1:
      return 'P1';
    case 2:
      return 'P2';
    case 3:
      return 'P3';
    default:
      return 'P4';
  }
}

export function taskStatusLabel(status: TaskStatus): string {
  switch (status) {
    case 'inbox':
      return 'Inbox';
    case 'todo':
      return 'Todo';
    case 'doing':
      return 'Doing';
    case 'done':
      return 'Done';
    case 'archived':
      return 'Archived';
  }
}

export function slugify(input: string): string {
  return input
    .toLowerCase()
    .trim()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 100);
}

export function shortDayLabel(sleepDate: string): string {
  const date = new Date(`${sleepDate}T00:00:00+07:00`);
  if (Number.isNaN(date.getTime())) {
    return sleepDate.slice(-2);
  }
  return new Intl.DateTimeFormat('en-US', {
    timeZone: BKK_TIMEZONE,
    weekday: 'short',
  })
    .format(date)
    .slice(0, 2);
}
