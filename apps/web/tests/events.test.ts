import { describe, expect, test } from 'bun:test';
import { ApiError } from '../src/lib/api';
import {
  eventCreateErrorMessage,
  eventPeopleErrorMessage,
  eventRequestDayMinutes,
  eventRequestStatusLabel,
  formatPeopleSummary,
  parseEventPeople,
  parseEventRequestsResponse,
  visibleEventRequests,
  writableCalendars,
} from '../src/lib/events';
import { buildDaySchedule } from '../src/lib/spaces';
import type { CalendarEventRequest, DeviceCalendar } from '../src/lib/types';

const cals: DeviceCalendar[] = [
  { key: 'px:1', name: 'Work', color: '#3B82E0', accessLevel: 700, spaceId: null, isKey: true, ownerKey: 'a' },
  { key: 'px:2', name: 'Team', color: '#2F9E6A', accessLevel: 500, spaceId: null, isKey: true, ownerKey: 'a' },
  { key: 'px:3', name: 'Holidays', color: '#888888', accessLevel: 200, spaceId: null, isKey: true, ownerKey: 'b' },
];

describe('events helpers', () => {
  test('filters writable calendars at accessLevel >= 500', () => {
    expect(writableCalendars(cals).map((c) => c.key)).toEqual(['px:1', 'px:2']);
  });

  test('parses people and event requests strictly', () => {
    expect(parseEventPeople([{ contactId: 'c1', name: 'Alex' }, { bad: true }])).toEqual([
      { contactId: 'c1', name: 'Alex' },
    ]);
    const parsed = parseEventRequestsResponse({
      requests: [
        {
          id: 'r1',
          calendarKey: 'px:1',
          title: 'Demo',
          date: '2027-01-10',
          startTime: '09:30',
          durationMinutes: 60,
          repeat: 'weekly',
          contactIds: ['c1'],
          status: 'pending',
          eventId: null,
          createdAt: '2027-01-01T00:00:00Z',
          updatedAt: '2027-01-01T00:00:00Z',
        },
        {
          id: 'r2',
          calendarKey: 'px:1',
          title: 'Done',
          date: '2027-01-10',
          startTime: '11:00',
          durationMinutes: 30,
          repeat: null,
          contactIds: [],
          status: 'created',
          eventId: 77,
          createdAt: '2027-01-01T00:00:00Z',
          updatedAt: '2027-01-01T00:00:00Z',
        },
        {
          id: 'r3',
          calendarKey: 'px:1',
          title: 'Oops',
          date: '2027-01-10',
          startTime: '15:00',
          durationMinutes: 45,
          repeat: null,
          contactIds: [],
          status: 'failed',
          eventId: null,
          createdAt: '2027-01-01T00:00:00Z',
          updatedAt: '2027-01-01T00:00:00Z',
        },
      ],
    });
    expect(parsed?.length).toBe(3);
    expect(visibleEventRequests(parsed ?? []).map((r) => r.id)).toEqual(['r1', 'r3']);
  });

  test('formats exact 403 copy and status labels', () => {
    expect(eventCreateErrorMessage(new ApiError(403, 'forbidden'))).toBe(
      "This token can't add events.",
    );
    expect(eventPeopleErrorMessage(new ApiError(403, 'forbidden'))).toBe(
      "This token can't tag people on events.",
    );
    expect(eventRequestStatusLabel('pending')).toBe('waiting for phone');
    expect(eventRequestStatusLabel('failed')).toBe('failed on phone');
    expect(formatPeopleSummary([])).toBe('');
    expect(formatPeopleSummary([{ contactId: '1', name: 'Alex' }])).toBe('Alex');
    expect(
      formatPeopleSummary([
        { contactId: '1', name: 'Alex' },
        { contactId: '2', name: 'Sam' },
        { contactId: '3', name: 'Pat' },
      ]),
    ).toBe('Alex +2');
  });

  test('places pending event requests on the Bangkok day grid including overnight clamp', () => {
    const req: CalendarEventRequest = {
      id: 'r-late',
      calendarKey: 'px:1',
      title: 'Late call',
      date: '2027-01-10',
      startTime: '23:30',
      durationMinutes: 60,
      repeat: null,
      contactIds: [],
      status: 'pending',
      eventId: null,
      createdAt: '',
      updatedAt: '',
    };
    expect(eventRequestDayMinutes(req, '2027-01-10')).toEqual({ startMin: 1410, endMin: 1440 });
    expect(eventRequestDayMinutes(req, '2027-01-11')).toEqual({ startMin: 0, endMin: 30 });
    const schedule = buildDaySchedule({
      dateKey: '2027-01-10',
      blocks: [],
      calendars: cals,
      events: [],
      eventRequests: [req],
      paraItems: [],
      space: { kind: 'personal' },
      showAllCalendars: true,
    });
    expect(schedule.timedItems.length).toBe(1);
    expect(schedule.timedItems[0]?.kind).toBe('request');
  });
});
