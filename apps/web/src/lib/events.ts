import { DAY_MS, dayBoundsBkkMs, formatBkkIsoFromDateAndTime, parseBkkIsoMs } from './bkk';
import { ApiError } from './api';
import type {
  BlockRepeatRule,
  CalendarEventRequest,
  DeviceCalendar,
  EventPerson,
  EventRequestStatus,
} from './types';

export const WRITABLE_ACCESS_LEVEL = 500;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseRepeat(raw: unknown): BlockRepeatRule | null {
  if (raw === 'daily' || raw === 'weekdays' || raw === 'weekly') return raw;
  return null;
}

function parseStatus(raw: unknown): EventRequestStatus | null {
  if (raw === 'pending' || raw === 'created' || raw === 'failed' || raw === 'cancelled') {
    return raw;
  }
  return null;
}

export function isWritableCalendar(cal: DeviceCalendar): boolean {
  return (cal.accessLevel ?? 0) >= WRITABLE_ACCESS_LEVEL;
}

export function writableCalendars(calendars: readonly DeviceCalendar[]): DeviceCalendar[] {
  return calendars.filter(isWritableCalendar);
}

export function parseEventPerson(raw: unknown): EventPerson | null {
  if (!isRecord(raw) || typeof raw.contactId !== 'string' || typeof raw.name !== 'string') {
    return null;
  }
  return { contactId: raw.contactId, name: raw.name };
}

export function parseEventPeople(raw: unknown): EventPerson[] {
  if (!Array.isArray(raw)) return [];
  return raw.map(parseEventPerson).filter((p): p is EventPerson => p !== null);
}

export function parseEventRequest(raw: unknown): CalendarEventRequest | null {
  if (!isRecord(raw)) return null;
  const status = parseStatus(raw.status);
  if (
    !status ||
    typeof raw.id !== 'string' ||
    typeof raw.calendarKey !== 'string' ||
    typeof raw.title !== 'string' ||
    typeof raw.date !== 'string' ||
    typeof raw.startTime !== 'string' ||
    typeof raw.durationMinutes !== 'number'
  ) {
    return null;
  }
  return {
    id: raw.id,
    calendarKey: raw.calendarKey,
    title: raw.title,
    date: raw.date,
    startTime: raw.startTime,
    durationMinutes: raw.durationMinutes,
    repeat: parseRepeat(raw.repeat),
    contactIds: Array.isArray(raw.contactIds)
      ? raw.contactIds.filter((c): c is string => typeof c === 'string')
      : [],
    status,
    eventId: typeof raw.eventId === 'number' ? raw.eventId : null,
    createdAt: typeof raw.createdAt === 'string' ? raw.createdAt : '',
    updatedAt: typeof raw.updatedAt === 'string' ? raw.updatedAt : '',
  };
}

export function parseEventRequestsResponse(raw: unknown): CalendarEventRequest[] | null {
  if (!isRecord(raw) || !Array.isArray(raw.requests)) return null;
  return raw.requests
    .map(parseEventRequest)
    .filter((r): r is CalendarEventRequest => r !== null);
}

export function visibleEventRequests(
  requests: readonly CalendarEventRequest[],
): CalendarEventRequest[] {
  return requests.filter((r) => r.status === 'pending' || r.status === 'failed');
}

export function eventRequestDayMinutes(
  req: CalendarEventRequest,
  dateKey: string,
): { startMin: number; endMin: number } | null {
  const startIso = formatBkkIsoFromDateAndTime(req.date, req.startTime);
  if (!startIso) return null;
  const startMs = parseBkkIsoMs(startIso);
  if (startMs === null) return null;
  const endMs = startMs + Math.max(15, req.durationMinutes) * 60_000;
  const { startMs: dayStart, endMs: dayEnd } = dayBoundsBkkMs(dateKey);
  if (startMs >= dayEnd || endMs <= dayStart) return null;
  const startMin = Math.max(0, (startMs - dayStart) / 60_000);
  const endMin = Math.min(DAY_MS / 60_000, (endMs - dayStart) / 60_000);
  if (endMin <= startMin) return null;
  return { startMin, endMin };
}

export function eventRequestStatusLabel(status: EventRequestStatus): string {
  switch (status) {
    case 'pending':
      return 'waiting for phone';
    case 'failed':
      return 'failed on phone';
    case 'created':
      return 'added';
    case 'cancelled':
      return 'cancelled';
  }
}

export function eventCreateErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.isForbidden) return "This token can't add events.";
    if (error.isNetwork) return "Couldn't reach the server. Check your connection.";
    return error.message;
  }
  return 'Could not add event.';
}

export function eventPeopleErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.isForbidden) return "This token can't tag people on events.";
    if (error.isNetwork) return "Couldn't reach the server. Check your connection.";
    return error.message;
  }
  return 'Could not save people.';
}

export function contactCreateErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.isForbidden) return "This token can't add contacts (needs write:money).";
    if (error.isNetwork) return "Couldn't reach the server.";
    return error.message;
  }
  return 'Could not add person.';
}

export function newClientId(prefix: string): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return `${prefix}-${globalThis.crypto.randomUUID()}`;
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

export function formatPeopleSummary(people: readonly EventPerson[]): string {
  if (people.length === 0) return '';
  if (people.length <= 2) return people.map((p) => p.name).join(', ');
  return `${people[0]?.name ?? ''} +${people.length - 1}`;
}
