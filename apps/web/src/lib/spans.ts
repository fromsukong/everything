/**
 * Events drawn as one bar across days: every all-day event, and timed events lasting a day or
 * more. This module decides which row each bar takes and what is hidden when there is no room.
 */
import {
  DAY_MS,
  addDays,
  diffDays,
  formatIsoClockHHMM,
  formatIsoDateKey,
  formatShortDateLabel,
  msFromBkkDateMinutes,
  parseBkkIsoMs,
} from './bkk';
import type { DeviceCalendarEvent, SpanEvent } from './types';

/** Bar rows the day and week views show before "+N more". */
export const ALL_DAY_MAX_ROWS = 4;

/** One bar within a run of consecutive days (a week, or a single day). */
export interface SpanSegment {
  span: SpanEvent;
  row: number;
  startCol: number;
  /** Inclusive. */
  endCol: number;
  continuesBefore: boolean;
  continuesAfter: boolean;
}

export interface MonthColumn {
  /** The line each shown timed chip takes, in the chips' order. */
  chipRows: number[];
  /** Bars and chips of this day that are not shown. */
  more: number;
}

export function isSpanEvent(ev: DeviceCalendarEvent): boolean {
  if (ev.allDay) return true;
  const startMs = parseBkkIsoMs(ev.startIso);
  const endMs = parseBkkIsoMs(ev.endIso);
  return startMs !== null && endMs !== null && endMs - startMs >= DAY_MS;
}

export function toSpanEvent(
  ev: DeviceCalendarEvent,
  color: string,
  calendarName: string,
): SpanEvent | null {
  let firstDay: string;
  let lastDay: string;
  let startMs: number;
  if (ev.allDay && ev.startDate && ev.endDate) {
    firstDay = ev.startDate;
    lastDay = addDays(ev.endDate, -1);
    startMs = msFromBkkDateMinutes(firstDay, 0);
  } else {
    const from = parseBkkIsoMs(ev.startIso);
    const to = parseBkkIsoMs(ev.endIso);
    if (from === null || to === null || to <= from) return null;
    startMs = from;
    firstDay = formatIsoDateKey(ev.startIso);
    // An event ending at midnight does not reach into that day.
    lastDay = formatIsoDateKey(new Date(to - 1).toISOString());
  }
  if (lastDay < firstDay) return null;
  const id = `span:${ev.calendarKey}:${ev.eventId}:${ev.startIso}:${ev.endIso}`;
  return { id, event: ev, color, calendarName, firstDay, lastDay, startMs };
}

/** Earlier first day first, then longer, then earlier start time. */
export function compareSpans(a: SpanEvent, b: SpanEvent): number {
  return (
    a.firstDay.localeCompare(b.firstDay) ||
    b.lastDay.localeCompare(a.lastDay) ||
    a.startMs - b.startMs ||
    a.event.title.localeCompare(b.event.title) ||
    a.id.localeCompare(b.id)
  );
}

function covers(segment: SpanSegment, col: number): boolean {
  return segment.startCol <= col && col <= segment.endCol;
}

/**
 * Packs spans into rows over consecutive `days`, by what is visible: the bar starting first in
 * these days goes first, then the longer one. Bars carried over from earlier all start in the
 * first column, so a long one does not end up below short ones and out of sight. The same span
 * may be passed once per day it covers; it comes back as one segment.
 */
export function layoutSpanRows(
  spans: readonly SpanEvent[],
  days: readonly string[],
): SpanSegment[] {
  const first = days[0];
  const last = days[days.length - 1];
  if (first === undefined || last === undefined) return [];
  const unique = new Map(spans.map((span) => [span.id, span]));
  const placed = [...unique.values()]
    .filter((span) => span.lastDay >= first && span.firstDay <= last)
    .map((span) => ({
      span,
      startCol: Math.max(0, diffDays(first, span.firstDay)),
      endCol: Math.min(days.length - 1, diffDays(first, span.lastDay)),
    }))
    .sort((a, b) => a.startCol - b.startCol || b.endCol - a.endCol || compareSpans(a.span, b.span));

  const rowEnds: number[] = [];
  return placed.map(({ span, startCol, endCol }) => {
    const free = rowEnds.findIndex((end) => end < startCol);
    const row = free < 0 ? rowEnds.length : free;
    rowEnds[row] = endCol;
    return {
      span,
      row,
      startCol,
      endCol,
      continuesBefore: span.firstDay < first,
      continuesAfter: span.lastDay > last,
    };
  });
}

/** The first `maxRows` rows, and how many bars each day hides below them. */
export function collapseSpanRows(
  segments: readonly SpanSegment[],
  columns: number,
  maxRows = ALL_DAY_MAX_ROWS,
): { visible: SpanSegment[]; more: number[] } {
  const visible = segments.filter((segment) => segment.row < maxRows);
  const more = Array.from(
    { length: columns },
    (_, col) => segments.filter((s) => s.row >= maxRows && covers(s, col)).length,
  );
  return { visible, more };
}

/** Chips go under the day's bars; gaps above them are used only when space runs out. */
function pickChipRows(free: readonly number[], lowestBar: number, count: number): number[] {
  const below = free.filter((row) => row > lowestBar);
  return below.length >= count ? below.slice(0, count) : free.slice(free.length - count);
}

/**
 * Fits one month week into `capacity` lines per cell: bars first, then each day's timed chips in
 * the lines that are left. A day that cannot fit everything gives its last line to "+N more",
 * and a bar on that line is hidden whole so it never breaks apart.
 */
export function layoutMonthWeek(
  segments: readonly SpanSegment[],
  chipCounts: readonly number[],
  capacity: number,
): { bars: SpanSegment[]; columns: MonthColumn[] } {
  const lines = Math.max(1, capacity);
  const lastLine = lines - 1;
  const overflows = chipCounts.map((chips, col) => {
    const covering = segments.filter((s) => covers(s, col));
    const taken = covering.filter((s) => s.row < lines).length;
    return covering.length > taken || chips > lines - taken;
  });
  const bars = segments.filter(
    (s) =>
      s.row < lastLine ||
      (s.row === lastLine && !overflows.some((over, col) => over && covers(s, col))),
  );

  const columns = chipCounts.map((chips, col) => {
    const occupied = bars.filter((s) => covers(s, col)).map((s) => s.row);
    const hidden = segments.filter((s) => covers(s, col)).length - occupied.length;
    let free = Array.from({ length: lines }, (_, row) => row).filter(
      (row) => !occupied.includes(row),
    );
    const fits = hidden === 0 && chips <= free.length;
    if (!fits) free = free.filter((row) => row !== lastLine);
    const shown = Math.min(chips, free.length);
    return {
      chipRows: pickChipRows(free, Math.max(-1, ...occupied), shown),
      more: hidden + chips - shown,
    };
  });
  return { bars, columns };
}

/** Title, the days or date-times it runs, and the calendar. */
export function spanTooltip(span: SpanEvent): string {
  const { event } = span;
  const endKey = event.allDay ? span.lastDay : formatIsoDateKey(event.endIso);
  const withYear = span.firstDay.slice(0, 4) !== endKey.slice(0, 4);
  const day = (key: string): string =>
    withYear ? `${formatShortDateLabel(key)}, ${key.slice(0, 4)}` : formatShortDateLabel(key);

  let when: string;
  if (event.allDay) {
    when = span.firstDay === endKey ? day(endKey) : `${day(span.firstDay)} – ${day(endKey)}`;
  } else {
    const from = `${day(span.firstDay)} ${formatIsoClockHHMM(event.startIso)}`;
    when = `${from} – ${day(endKey)} ${formatIsoClockHHMM(event.endIso)}`;
  }
  return `${event.title} · ${when} (${span.calendarName})`;
}
