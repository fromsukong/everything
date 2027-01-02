import { describe, expect, test } from 'bun:test';
import { addDays } from '../src/lib/bkk';
import { buildDaySchedule } from '../src/lib/spaces';
import {
  collapseSpanRows,
  isSpanEvent,
  layoutMonthWeek,
  layoutSpanRows,
  spanTooltip,
  toSpanEvent,
} from '../src/lib/spans';
import type { DeviceCalendarEvent, SpanEvent } from '../src/lib/types';

const week = Array.from({ length: 7 }, (_, i) => addDays('2027-01-04', i));
let nextId = 0;

function allDay(title: string, startDate: string, lastDate: string): DeviceCalendarEvent {
  const endDate = addDays(lastDate, 1);
  nextId += 1;
  return {
    calendarKey: 'cal',
    eventId: nextId,
    title,
    startIso: `${startDate}T00:00:00+07:00`,
    endIso: `${endDate}T00:00:00+07:00`,
    allDay: true,
    startDate,
    endDate,
  };
}

function timed(title: string, startIso: string, endIso: string): DeviceCalendarEvent {
  nextId += 1;
  return {
    calendarKey: 'cal',
    eventId: nextId,
    title,
    startIso: `${startIso}:00+07:00`,
    endIso: `${endIso}:00+07:00`,
    allDay: false,
  };
}

function span(ev: DeviceCalendarEvent): SpanEvent {
  const out = toSpanEvent(ev, '#1a73e8', 'Main');
  if (!out) throw new Error('expected a span');
  return out;
}

const bar = (title: string, from: string, to: string): SpanEvent => span(allDay(title, from, to));

function layout(spans: SpanEvent[], days = week) {
  return layoutSpanRows(spans, days).map((s) => ({
    title: s.span.event.title,
    row: s.row,
    cols: [s.startCol, s.endCol],
    before: s.continuesBefore,
    after: s.continuesAfter,
  }));
}

describe('which events are bars', () => {
  test('all-day events and timed events of 24 hours or more', () => {
    expect(isSpanEvent(allDay('a', '2027-01-04', '2027-01-04'))).toBe(true);
    expect(isSpanEvent(timed('b', '2027-01-04T15:00', '2027-01-05T15:00'))).toBe(true);
    expect(isSpanEvent(timed('c', '2027-01-04T15:00', '2027-01-05T14:59'))).toBe(false);
    expect(isSpanEvent(timed('night', '2027-01-04T22:00', '2027-01-05T06:00'))).toBe(false);
  });

  test('covers the days it touches, not the one it ends on at midnight', () => {
    const toMidnight = span(timed('t', '2027-01-04T15:00', '2027-01-07T00:00'));
    expect([toMidnight.firstDay, toMidnight.lastDay]).toEqual(['2027-01-04', '2027-01-06']);
    const intoDay = span(timed('u', '2027-01-04T15:00', '2027-01-07T00:15'));
    expect(intoDay.lastDay).toBe('2027-01-07');
  });
});

describe('layoutSpanRows', () => {
  test('one bar per event, even when passed once for every day it covers', () => {
    const trip = bar('ทริปเชียงใหม่', '2027-01-05', '2027-01-07');
    expect(layout([trip, trip, trip])).toEqual([
      { title: 'ทริปเชียงใหม่', row: 0, cols: [1, 3], before: false, after: false },
    ]);
  });

  test('earlier start first, longer first, then fills the first free row', () => {
    const out = layout([
      bar('late', '2027-01-09', '2027-01-10'),
      bar('short', '2027-01-04', '2027-01-04'),
      bar('long', '2027-01-04', '2027-01-07'),
      bar('middle', '2027-01-05', '2027-01-05'),
    ]);
    expect(out.map((s) => [s.title, s.row])).toEqual([
      ['long', 0],
      ['short', 1],
      ['middle', 1],
      ['late', 0],
    ]);
  });

  test('bars carried over from earlier are ordered by how much of them shows', () => {
    const out = layout([
      bar('ended long ago, almost over', '2026-12-20', '2027-01-04'),
      bar('whole week', '2027-01-02', '2027-01-12'),
    ]);
    expect(out.map((s) => [s.title, s.row])).toEqual([
      ['whole week', 0],
      ['ended long ago, almost over', 1],
    ]);
  });

  test('clips to the shown days and marks what carries on', () => {
    const out = layout([
      bar('from last week', '2026-12-30', '2027-01-05'),
      bar('into next week', '2027-01-09', '2027-01-14'),
      bar('over the week', '2027-01-01', '2027-01-20'),
      bar('elsewhere', '2027-01-11', '2027-01-12'),
    ]);
    expect(out).toEqual([
      { title: 'over the week', row: 0, cols: [0, 6], before: true, after: true },
      { title: 'from last week', row: 1, cols: [0, 1], before: true, after: false },
      { title: 'into next week', row: 1, cols: [5, 6], before: false, after: true },
    ]);
    // The day view is the same layout over one day.
    expect(layout([bar('x', '2027-01-04', '2027-01-06')], ['2027-01-05'])).toEqual([
      { title: 'x', row: 0, cols: [0, 0], before: true, after: true },
    ]);
  });
});

describe('collapseSpanRows', () => {
  test('shows four rows and counts the rest per day', () => {
    const segments = layoutSpanRows(
      [
        ...['a', 'b', 'c', 'd'].map((t) => bar(t, '2027-01-04', '2027-01-10')),
        bar('e', '2027-01-05', '2027-01-06'),
        bar('f', '2027-01-06', '2027-01-06'),
      ],
      week,
    );
    const { visible, more } = collapseSpanRows(segments, 7);
    expect(visible.map((s) => s.span.event.title)).toEqual(['a', 'b', 'c', 'd']);
    expect(more).toEqual([0, 1, 2, 0, 0, 0, 0]);
  });
});

describe('layoutMonthWeek', () => {
  const chips = (...counts: number[]) => Array.from({ length: 7 }, (_, i) => counts[i] ?? 0);

  test('puts chips under the bars of their day', () => {
    const segments = layoutSpanRows([bar('a', '2027-01-04', '2027-01-05')], week);
    const out = layoutMonthWeek(segments, chips(2, 0, 2), 4);
    expect(out.columns[0]).toEqual({ chipRows: [1, 2], more: 0 });
    expect(out.columns[2]).toEqual({ chipRows: [0, 1], more: 0 });
  });

  test('uses a gap above a bar only when the lines below run out', () => {
    const segments = layoutSpanRows(
      [bar('a', '2027-01-04', '2027-01-05'), bar('b', '2027-01-05', '2027-01-06')],
      week,
    );
    // Day three has only the bar on line 1; line 0 above it is free.
    expect(layoutMonthWeek(segments, chips(0, 0, 1), 3).columns[2]?.chipRows).toEqual([2]);
    expect(layoutMonthWeek(segments, chips(0, 0, 2), 3).columns[2]?.chipRows).toEqual([0, 2]);
  });

  test('gives the last line to "+N more" and counts bars and chips together', () => {
    const segments = layoutSpanRows([bar('a', '2027-01-04', '2027-01-04')], week);
    const out = layoutMonthWeek(segments, chips(5), 3);
    expect(out.bars).toHaveLength(1);
    expect(out.columns[0]).toEqual({ chipRows: [1], more: 4 });
    expect(layoutMonthWeek(segments, chips(2), 3).columns[0]).toEqual({ chipRows: [1, 2], more: 0 });
  });

  test('hides a whole bar on the last line when any of its days overflows', () => {
    const segments = layoutSpanRows(
      [bar('a', '2027-01-04', '2027-01-10'), bar('b', '2027-01-04', '2027-01-06')],
      week,
    );
    const out = layoutMonthWeek(segments, chips(0, 0, 1), 2);
    expect(out.bars.map((s) => s.span.event.title)).toEqual(['a']);
    expect(out.columns.map((c) => c.more)).toEqual([1, 1, 2, 0, 0, 0, 0]);
    expect(out.columns[2]?.chipRows).toEqual([]);
  });

  test('counts bars below the last line', () => {
    const segments = layoutSpanRows(
      ['a', 'b', 'c'].map((t) => bar(t, '2027-01-04', '2027-01-04')),
      week,
    );
    const out = layoutMonthWeek(segments, chips(), 2);
    expect(out.bars.map((s) => s.span.event.title)).toEqual(['a']);
    expect(out.columns[0]?.more).toBe(2);
    expect(layoutMonthWeek(segments, chips(), 1).columns[0]?.more).toBe(3);
  });
});

describe('spanTooltip', () => {
  test('names the days of an all-day event and the date-times of a timed one', () => {
    expect(spanTooltip(bar('Trip', '2027-01-04', '2027-01-06'))).toBe('Trip · Jan 4 – Jan 6 (Main)');
    expect(spanTooltip(bar('Day', '2027-01-04', '2027-01-04'))).toBe('Day · Jan 4 (Main)');
    expect(spanTooltip(span(timed('Camp', '2027-01-04T15:00', '2027-01-06T11:30')))).toBe(
      'Camp · Jan 4 15:00 – Jan 6 11:30 (Main)',
    );
    expect(spanTooltip(bar('NY', '2026-12-31', '2027-01-01'))).toBe(
      'NY · Dec 31, 2026 – Jan 1, 2027 (Main)',
    );
  });
});

describe('buildDaySchedule spans', () => {
  test('long timed events leave the time grid; overnight ones stay', () => {
    const schedule = buildDaySchedule({
      dateKey: '2027-01-05',
      blocks: [],
      calendars: [
        { key: 'cal', name: 'Main', color: '#1a73e8', spaceId: null, isKey: true, ownerKey: 'o' },
      ],
      events: [
        timed('Conference', '2027-01-04T09:00', '2027-01-06T17:00'),
        timed('Night train', '2027-01-04T22:00', '2027-01-05T06:00'),
        allDay('Holiday', '2027-01-05', '2027-01-05'),
      ],
      paraItems: [],
      space: { kind: 'personal' },
      showAllCalendars: false,
    });
    expect(schedule.spanEvents.map((s) => s.event.title)).toEqual(['Conference', 'Holiday']);
    expect(schedule.timedItems.map((i) => (i.kind === 'event' ? i.event.title : ''))).toEqual([
      'Night train',
    ]);
  });
});
