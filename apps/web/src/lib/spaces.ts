import type { ParaItem, Task } from '@everything/api-contract';
import {
  DAY_MS,
  addDays,
  dayBoundsBkkMs,
  formatTimeRange,
  parseBkkIsoMs,
} from './bkk';
import { eventRequestDayMinutes, visibleEventRequests } from './events';
import { compareSpans, isSpanEvent, toSpanEvent } from './spans';
import type {
  CalendarEventRequest,
  DaySchedule,
  DayTimelineItem,
  DeviceCalendar,
  DeviceCalendarEvent,
  PlanBlockOccurrence,
  ProjectTimeStrip,
  SpaceSelection,
  SpanEvent,
} from './types';

export const PERSONAL_SPACE_KEY = '__personal__';
export const ALL_SPACE_KEY = '__all__';

export const DEFAULT_EVENT_COLOR = '#c2410c';

export interface RawProjectInterval {
  projectId: string;
  projectName: string;
  startMs: number;
  endMs: number;
}

export function isActiveProject(item: ParaItem): boolean {
  return item.type === 'project' && item.status === 'active';
}

export function activeProjectsOf(paraItems: readonly ParaItem[]): ParaItem[] {
  return paraItems.filter(isActiveProject);
}

export function activeAreasOf(paraItems: readonly ParaItem[]): ParaItem[] {
  return paraItems.filter((item) => item.type === 'area' && item.status === 'active');
}

export function spaceStorageKey(space: SpaceSelection): string {
  switch (space.kind) {
    case 'personal':
      return PERSONAL_SPACE_KEY;
    case 'all':
      return ALL_SPACE_KEY;
    case 'project':
      return space.projectId;
  }
}

export function decodeStoredSpace(
  raw: string | null | undefined,
  paraItems: readonly ParaItem[] = [],
): SpaceSelection {
  const trimmed = raw?.trim();
  if (!trimmed || trimmed === PERSONAL_SPACE_KEY) return { kind: 'personal' };
  if (trimmed === ALL_SPACE_KEY) return { kind: 'all' };
  if (paraItems.length > 0) {
    const match = paraItems.find((item) => item.id === trimmed);
    if (!match || !isActiveProject(match)) return { kind: 'personal' };
  }
  return { kind: 'project', projectId: trimmed };
}

export function isTaskGitHubSynced(task: Task): boolean {
  return task.externalSource?.toLowerCase() === 'github';
}

export function isTaskOpen(task: Task): boolean {
  return task.status === 'inbox' || task.status === 'todo' || task.status === 'doing';
}

/**
 * Personal holds tasks with no PARA item or an area (or one unknown locally), a project space
 * holds that project's tasks, and All holds everything. GitHub issues appear only in their own
 * project space.
 */
export function filterTasksForSpace(
  tasks: readonly Task[],
  space: SpaceSelection,
  paraItems: readonly ParaItem[],
): Task[] {
  const paraById = new Map(paraItems.map((item) => [item.id, item]));
  return tasks.filter((task) => {
    const paraId = task.paraItemId?.trim() || null;
    const isGh = isTaskGitHubSynced(task);
    if (space.kind === 'personal') {
      if (isGh) return false;
      if (!paraId) return true;
      const item = paraById.get(paraId);
      return item === undefined || item.type === 'area';
    }
    if (space.kind === 'project') {
      return paraId === space.projectId;
    }
    return !isGh;
  });
}

export function filterOpenTasksForSpace(
  tasks: readonly Task[],
  space: SpaceSelection,
  paraItems: readonly ParaItem[],
): Task[] {
  return filterTasksForSpace(tasks.filter(isTaskOpen), space, paraItems);
}

export function resolveBlockSpace(
  block: PlanBlockOccurrence,
  activeProjectIds: ReadonlySet<string>,
): SpaceSelection {
  const pid = block.paraItemId?.trim();
  if (!pid || !activeProjectIds.has(pid)) return { kind: 'personal' };
  return { kind: 'project', projectId: pid };
}

export function resolveCalendarSpace(
  calendar: DeviceCalendar | undefined,
  activeProjectIds: ReadonlySet<string>,
): SpaceSelection {
  const pid = calendar?.spaceId?.trim();
  if (!pid || !activeProjectIds.has(pid)) return { kind: 'personal' };
  return { kind: 'project', projectId: pid };
}

export function projectColorIndex(projectId: string, projects: readonly ParaItem[]): number {
  const idx = projects.findIndex((p) => p.id === projectId);
  if (idx >= 0) return idx % 6;
  let hash = 0;
  for (let i = 0; i < projectId.length; i += 1) {
    hash = (hash * 31 + projectId.charCodeAt(i)) | 0;
  }
  return Math.abs(hash) % 6;
}

function prefersDuplicate(
  candidate: DeviceCalendarEvent,
  current: DeviceCalendarEvent,
): boolean {
  if (candidate.calendarKey !== current.calendarKey) {
    return candidate.calendarKey < current.calendarKey;
  }
  return candidate.eventId < current.eventId;
}

/**
 * Collapses duplicate calendar events sharing the same `ownerKey + title + start + end`.
 * Picks the copy with the smallest `calendarKey` (then `eventId`) so the choice is deterministic.
 */
export function collapseDuplicateEvents(
  events: readonly DeviceCalendarEvent[],
  calendarByKey: ReadonlyMap<string, DeviceCalendar>,
): DeviceCalendarEvent[] {
  const bestByKey = new Map<string, { event: DeviceCalendarEvent; index: number }>();
  events.forEach((event, index) => {
    const cal = calendarByKey.get(event.calendarKey);
    const owner = cal?.ownerKey ?? event.calendarKey;
    const startKey = event.allDay ? (event.startDate ?? event.startIso) : event.startIso;
    const endKey = event.allDay ? (event.endDate ?? event.endIso) : event.endIso;
    const dedupeKey = `${owner}\0${event.title}\0${startKey}\0${endKey}`;
    const existing = bestByKey.get(dedupeKey);
    if (!existing || prefersDuplicate(event, existing.event)) {
      bestByKey.set(dedupeKey, { event, index });
    }
  });
  return Array.from(bestByKey.values())
    .sort((a, b) => a.index - b.index)
    .map((entry) => entry.event);
}

export function eventOverlapsDay(ev: DeviceCalendarEvent, dateKey: string): boolean {
  if (ev.allDay) {
    if (ev.startDate && ev.endDate) {
      return dateKey >= ev.startDate && dateKey < ev.endDate;
    }
    const startMs = parseBkkIsoMs(ev.startIso);
    const endMs = parseBkkIsoMs(ev.endIso);
    if (startMs === null || endMs === null || endMs <= startMs) return false;
    const { startMs: dayStart, endMs: dayEnd } = dayBoundsBkkMs(dateKey);
    return startMs < dayEnd && endMs > dayStart;
  }
  const startMs = parseBkkIsoMs(ev.startIso);
  const endMs = parseBkkIsoMs(ev.endIso);
  if (startMs === null || endMs === null || endMs <= startMs) return false;
  const { startMs: dayStart, endMs: dayEnd } = dayBoundsBkkMs(dateKey);
  return startMs < dayEnd && endMs > dayStart;
}

/**
 * Merges overlapping or touching timed intervals per active project, clamped to `[00:00, 24:00)`.
 * Source block and event titles are never carried into the returned strips.
 */
export function mergeProjectStripsForDay(
  rawIntervals: readonly RawProjectInterval[],
  dateKey: string,
  projects: readonly ParaItem[] = [],
): ProjectTimeStrip[] {
  if (rawIntervals.length === 0) return [];
  const { startMs: dayStart, endMs: dayEnd } = dayBoundsBkkMs(dateKey);
  const clampedByProject = new Map<string, RawProjectInterval[]>();

  for (const interval of rawIntervals) {
    const startMs = Math.max(interval.startMs, dayStart);
    const endMs = Math.min(interval.endMs, dayEnd);
    if (endMs <= startMs) continue;
    const list = clampedByProject.get(interval.projectId) ?? [];
    list.push({ ...interval, startMs, endMs });
    clampedByProject.set(interval.projectId, list);
  }

  const strips: ProjectTimeStrip[] = [];
  for (const [projectId, list] of clampedByProject) {
    list.sort((a, b) => a.startMs - b.startMs || a.endMs - b.endMs);
    const first = list[0];
    if (!first) continue;
    let curStart = first.startMs;
    let curEnd = first.endMs;
    const colorIndex = projectColorIndex(projectId, projects);
    for (let i = 1; i < list.length; i += 1) {
      const next = list[i];
      if (!next) continue;
      if (next.startMs <= curEnd) {
        curEnd = Math.max(curEnd, next.endMs);
      } else {
        const startMin = Math.round((curStart - dayStart) / 60_000);
        const endMin = Math.round((curEnd - dayStart) / 60_000);
        strips.push({
          projectId,
          projectName: first.projectName,
          startMin,
          endMin,
          label: `${first.projectName} \u00B7 ${formatTimeRange(startMin, endMin)}`,
          colorIndex,
        });
        curStart = next.startMs;
        curEnd = next.endMs;
      }
    }
    const startMin = Math.round((curStart - dayStart) / 60_000);
    const endMin = Math.round((curEnd - dayStart) / 60_000);
    strips.push({
      projectId,
      projectName: first.projectName,
      startMin,
      endMin,
      label: `${first.projectName} \u00B7 ${formatTimeRange(startMin, endMin)}`,
      colorIndex,
    });
  }

  return strips.sort(
    (a, b) =>
      a.startMin - b.startMin ||
      a.projectName.toLowerCase().localeCompare(b.projectName.toLowerCase()) ||
      a.endMin - b.endMin,
  );
}

export interface BuildDayScheduleInput {
  dateKey: string;
  blocks: readonly PlanBlockOccurrence[];
  calendars: readonly DeviceCalendar[];
  events: readonly DeviceCalendarEvent[];
  eventRequests?: readonly CalendarEventRequest[];
  paraItems: readonly ParaItem[];
  space: SpaceSelection;
}

export function buildDaySchedule(input: BuildDayScheduleInput): DaySchedule {
  const {
    dateKey,
    blocks,
    calendars,
    events,
    eventRequests = [],
    paraItems,
    space,
  } = input;
  const projects = activeProjectsOf(paraItems);
  const activeProjectIds = new Set(projects.map((p) => p.id));
  const projectNames = new Map(projects.map((p) => [p.id, p.title]));
  const paraById = new Map(paraItems.map((p) => [p.id, p]));
  const calendarByKey = new Map(calendars.map((c) => [c.key, c]));
  const { startMs: dayStart, endMs: dayEnd } = dayBoundsBkkMs(dateKey);

  const spanEvents: SpanEvent[] = [];
  const timedItems: DayTimelineItem[] = [];
  const rawProjectIntervals: RawProjectInterval[] = [];

  const dedupedEvents = collapseDuplicateEvents(events, calendarByKey);
  for (const ev of dedupedEvents) {
    if (!eventOverlapsDay(ev, dateKey)) continue;
    const cal = calendarByKey.get(ev.calendarKey);
    const evSpace = resolveCalendarSpace(cal, activeProjectIds);
    const color = cal?.color || DEFAULT_EVENT_COLOR;

    const pushEvent = (): void => {
      if (isSpanEvent(ev)) {
        const span = toSpanEvent(ev, color, cal?.name ?? ev.calendarKey);
        if (span) spanEvents.push(span);
      } else {
        const sMs = parseBkkIsoMs(ev.startIso);
        const eMs = parseBkkIsoMs(ev.endIso);
        if (sMs === null || eMs === null) return;
        const startMin = Math.max(0, (sMs - dayStart) / 60_000);
        const endMin = Math.min(DAY_MS / 60_000, (eMs - dayStart) / 60_000);
        if (endMin <= startMin) return;
        timedItems.push({
          kind: 'event',
          id: `ev:${ev.calendarKey}:${ev.eventId}:${ev.startIso}`,
          event: ev,
          calendar: cal,
          color,
          startMin,
          endMin,
        });
      }
    };

    if (space.kind === 'personal') {
      if (evSpace.kind === 'project') {
        if (!ev.allDay) {
          const sMs = parseBkkIsoMs(ev.startIso);
          const eMs = parseBkkIsoMs(ev.endIso);
          const name = projectNames.get(evSpace.projectId);
          if (sMs !== null && eMs !== null && name) {
            rawProjectIntervals.push({ projectId: evSpace.projectId, projectName: name, startMs: sMs, endMs: eMs });
          }
        }
      } else {
        pushEvent();
      }
    } else if (space.kind === 'project') {
      if (evSpace.kind === 'project' && evSpace.projectId === space.projectId) {
        pushEvent();
      }
    } else {
      pushEvent();
    }
  }

  for (const req of visibleEventRequests(eventRequests)) {
    const mins = eventRequestDayMinutes(req, dateKey);
    if (!mins) continue;
    const cal = calendarByKey.get(req.calendarKey);
    const reqSpace = resolveCalendarSpace(cal, activeProjectIds);
    const visibleInSpace =
      space.kind === 'project'
        ? reqSpace.kind === 'project' && reqSpace.projectId === space.projectId
        : space.kind === 'all' || reqSpace.kind === 'personal';
    if (!visibleInSpace) continue;
    timedItems.push({
      kind: 'request',
      id: `req:${req.id}:${dateKey}`,
      request: req,
      calendar: cal,
      color: cal?.color || DEFAULT_EVENT_COLOR,
      startMin: mins.startMin,
      endMin: mins.endMin,
    });
  }

  for (const block of blocks) {
    const sMs = parseBkkIsoMs(block.startIso);
    const eMs = parseBkkIsoMs(block.endIso);
    if (sMs === null || eMs === null || eMs <= sMs) continue;
    if (sMs >= dayEnd || eMs <= dayStart) continue;
    const bSpace = resolveBlockSpace(block, activeProjectIds);

    const pushBlock = (showLabel: boolean): void => {
      const startMin = Math.max(0, (sMs - dayStart) / 60_000);
      const endMin = Math.min(DAY_MS / 60_000, (eMs - dayStart) / 60_000);
      if (endMin <= startMin) return;
      const para = block.paraItemId ? paraById.get(block.paraItemId) : undefined;
      const isProject = para ? isActiveProject(para) : false;
      timedItems.push({
        kind: 'block',
        id: `blk:${block.id}:${block.date}:${block.startIso}`,
        block,
        startMin,
        endMin,
        paraLabel: showLabel && para ? para.title : null,
        colorIndex: isProject && para ? projectColorIndex(para.id, projects) : null,
        isArea: para?.type === 'area',
      });
    };

    if (space.kind === 'personal') {
      if (bSpace.kind === 'project') {
        const name = projectNames.get(bSpace.projectId);
        if (name) {
          rawProjectIntervals.push({ projectId: bSpace.projectId, projectName: name, startMs: sMs, endMs: eMs });
        }
      } else {
        pushBlock(true);
      }
    } else if (space.kind === 'project') {
      if (bSpace.kind === 'project' && bSpace.projectId === space.projectId) {
        pushBlock(false);
      }
    } else {
      pushBlock(true);
    }
  }

  const projectStrips =
    space.kind === 'personal' ? mergeProjectStripsForDay(rawProjectIntervals, dateKey, projects) : [];

  spanEvents.sort(compareSpans);
  timedItems.sort((a, b) => a.startMin - b.startMin || a.endMin - b.endMin || a.id.localeCompare(b.id));
  return { dateKey, spanEvents, timedItems, projectStrips };
}

/**
 * Computes optimistic day/date range expansion for an all-day event helper.
 */
export function expandAllDayEndExclusive(startDate: string, endDateInclusive?: string | null): string {
  return endDateInclusive ? addDays(endDateInclusive, 1) : addDays(startDate, 1);
}
