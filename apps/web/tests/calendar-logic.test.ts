import { describe, expect, test } from 'bun:test';
import type { ParaItem, Task } from '@everything/api-contract';
import {
  addDays,
  buildMonthGrid,
  diffDays,
  formatBkkIso,
  formatBkkIsoFromDateAndTime,
  msFromBkkDateMinutes,
  startOfWeekMonday,
  visibleRangeForView,
} from '../src/lib/bkk';
import {
  buildBlockRemoveMutations,
  buildBlockSaveMutations,
  computeDragCreate,
  computeDragMove,
  computeDragResize,
  layoutOverlappingItems,
  snapMinutesTo15,
} from '../src/lib/layout';
import {
  buildDaySchedule,
  collapseDuplicateEvents,
  filterOpenTasksForSpace,
  mergeProjectStripsForDay,
} from '../src/lib/spaces';
import type { DeviceCalendar, DeviceCalendarEvent, PlanBlockOccurrence } from '../src/lib/types';

function makePara(overrides: Partial<ParaItem> & { id: string; title: string }): ParaItem {
  return {
    slug: overrides.id,
    type: 'project',
    status: 'active',
    parentId: null,
    role: null,
    driveFolderId: null,
    githubRepos: [],
    obsidianPath: null,
    reviewCadenceDays: 14,
    lastActivityAt: null,
    updatedAt: '2027-01-01T00:00:00+07:00',
    ...overrides,
  };
}

function makeTask(overrides: Partial<Task> & { id: string; title: string }): Task {
  return {
    notes: null,
    status: 'todo',
    priority: 3,
    estimateMinutes: null,
    paraItemId: null,
    dueDate: null,
    rev: 1,
    updatedAt: '2027-01-01T00:00:00+07:00',
    ...overrides,
  };
}

function makeBlock(
  overrides: Partial<PlanBlockOccurrence> & { id: string; title: string },
): PlanBlockOccurrence {
  return {
    taskId: null,
    paraItemId: null,
    startIso: '2027-01-06T09:00:00+07:00',
    endIso: '2027-01-06T10:00:00+07:00',
    repeat: null,
    date: '2027-01-06',
    rev: 1,
    seriesStartIso: '2027-01-06T09:00:00+07:00',
    ...overrides,
  };
}

describe('bkk timezone helpers', () => {
  test('formats timestamps with +07:00 regardless of host zone', () => {
    const utcMs = Date.UTC(2027, 0, 2, 2, 30, 0);
    expect(formatBkkIso(utcMs)).toBe('2027-01-02T09:30:00+07:00');
    expect(formatBkkIsoFromDateAndTime('2027-01-02', '07:15')).toBe('2027-01-02T07:15:00+07:00');
  });

  test('starts weeks on Monday and keeps visible ranges within 62 days', () => {
    // 2027-01-02 is Saturday
    expect(startOfWeekMonday('2027-01-02')).toBe('2026-12-28');
    // 2027-01-03 is Sunday
    expect(startOfWeekMonday('2027-01-03')).toBe('2026-12-28');
    // 2027-01-04 is Monday
    expect(startOfWeekMonday('2027-01-04')).toBe('2027-01-04');

    const monthRange = visibleRangeForView('month', '2027-01-15');
    expect(diffDays(monthRange.from, monthRange.to) + 1).toBeLessThanOrEqual(42);
    expect(buildMonthGrid('2027-01-15')[0]?.[0]).toBe('2026-12-28');
    expect(addDays('2027-01-31', 1)).toBe('2027-02-01');
  });
});

describe('layoutOverlappingItems', () => {
  test('does not split touching intervals', () => {
    const items = [
      { id: 'a', start: 540, end: 600 },
      { id: 'b', start: 600, end: 660 },
    ];
    const laid = layoutOverlappingItems(items, (i) => i.start, (i) => i.end);
    expect(laid).toHaveLength(2);
    expect(laid.map((x) => [x.item.id, x.column, x.totalColumns])).toEqual([
      ['a', 0, 1],
      ['b', 0, 1],
    ]);
  });

  test('packs overlapping cluster side by side and reuses freed columns', () => {
    const items = [
      { id: 'a', start: 540, end: 660 },
      { id: 'b', start: 570, end: 600 },
      { id: 'c', start: 600, end: 690 },
      { id: 'd', start: 720, end: 780 },
    ];
    const laid = layoutOverlappingItems(items, (i) => i.start, (i) => i.end);
    const byId = new Map(laid.map((x) => [x.item.id, x]));
    expect(byId.get('a')).toMatchObject({ column: 0, totalColumns: 2 });
    expect(byId.get('b')).toMatchObject({ column: 1, totalColumns: 2 });
    expect(byId.get('c')).toMatchObject({ column: 1, totalColumns: 2 });
    expect(byId.get('d')).toMatchObject({ column: 0, totalColumns: 1 });
  });
});

describe('drag snapping', () => {
  test('snaps to 15-minute increments', () => {
    expect(snapMinutesTo15(547, 'round')).toBe(540);
    expect(snapMinutesTo15(548, 'round')).toBe(555);
    expect(snapMinutesTo15(554, 'floor')).toBe(540);
  });

  test('click alone creates a 1-hour block; drag creates snapped span', () => {
    expect(computeDragCreate(542, 545)).toEqual({ startMin: 540, endMin: 600 });
    expect(computeDragCreate(542, 628)).toEqual({ startMin: 540, endMin: 630 });
    expect(computeDragCreate(1410, 1412)).toEqual({ startMin: 1380, endMin: 1440 });
  });

  test('move snaps, crosses days, and clamps within 0..1440', () => {
    expect(computeDragMove(540, 60, 22, '2027-01-02', 2)).toEqual({
      dateKey: '2027-01-04',
      startMin: 555,
      endMin: 615,
    });
    expect(computeDragMove(1400, 60, 90, '2027-01-02', 0)).toEqual({
      dateKey: '2027-01-02',
      startMin: 1380,
      endMin: 1440,
    });
  });

  test('resize enforces 15-min minimum and midnight cap', () => {
    expect(computeDragResize(540, 600, -100)).toBe(555);
    expect(computeDragResize(540, 600, 23)).toBe(630);
    expect(computeDragResize(1380, 1410, 120)).toBe(1440);
  });
});

describe('repeat edit and delete request shapes', () => {
  const repeating = makeBlock({
    id: 'series-1',
    title: 'Deep work',
    repeat: 'weekdays',
    date: '2027-01-08',
    startIso: '2027-01-08T09:00:00+07:00',
    endIso: '2027-01-08T10:30:00+07:00',
    seriesStartIso: '2027-01-04T09:00:00+07:00',
  });

  test('creating a new block produces a single create mutation with +07:00', () => {
    const muts = buildBlockSaveMutations(
      null,
      'this',
      {
        title: 'Write notes',
        taskId: 'task-1',
        paraItemId: null,
        date: '2027-01-06',
        startTime: '14:00',
        endTime: '15:15',
        repeat: 'daily',
      },
      () => 'new-id-1',
    );
    expect(muts).toEqual([
      {
        kind: 'create',
        body: {
          id: 'new-id-1',
          title: 'Write notes',
          taskId: 'task-1',
          paraItemId: null,
          startIso: '2027-01-06T14:00:00+07:00',
          endIso: '2027-01-06T15:15:00+07:00',
          repeat: 'daily',
        },
      },
    ]);
  });

  test('editing this occurrence creates a one-off copy then skips the date', () => {
    const muts = buildBlockSaveMutations(
      repeating,
      'this',
      {
        title: 'Deep work (shifted)',
        taskId: null,
        paraItemId: null,
        date: '2027-01-08',
        startTime: '11:00',
        endTime: '12:30',
        repeat: 'weekdays',
      },
      () => 'copy-123',
    );
    expect(muts).toEqual([
      {
        kind: 'create',
        body: {
          id: 'copy-123',
          title: 'Deep work (shifted)',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-08T11:00:00+07:00',
          endIso: '2027-01-08T12:30:00+07:00',
          repeat: null,
        },
      },
      { kind: 'skip', id: 'series-1', date: '2027-01-08' },
    ]);
  });

  test('editing all events anchors to seriesStartIso date unless repeat rule changes', () => {
    const sameRule = buildBlockSaveMutations(repeating, 'all', {
      title: 'Deep work',
      taskId: null,
      paraItemId: null,
      date: '2027-01-08',
      startTime: '08:30',
      endTime: '10:00',
      repeat: 'weekdays',
    });
    expect(sameRule).toEqual([
      {
        kind: 'patch',
        id: 'series-1',
        body: {
          title: 'Deep work',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-04T08:30:00+07:00',
          endIso: '2027-01-04T10:00:00+07:00',
          repeat: 'weekdays',
        },
      },
    ]);

    const changedRule = buildBlockSaveMutations(repeating, 'all', {
      title: 'Deep work',
      taskId: null,
      paraItemId: null,
      date: '2027-01-08',
      startTime: '08:30',
      endTime: '10:00',
      repeat: 'weekly',
    });
    expect(changedRule).toEqual([
      {
        kind: 'patch',
        id: 'series-1',
        body: {
          title: 'Deep work',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-08T08:30:00+07:00',
          endIso: '2027-01-08T10:00:00+07:00',
          repeat: 'weekly',
        },
      },
    ]);
  });

  test('deleting repeating block skips for this event and removes for all events', () => {
    expect(buildBlockRemoveMutations(repeating, 'this')).toEqual([
      { kind: 'skip', id: 'series-1', date: '2027-01-08' },
    ]);
    expect(buildBlockRemoveMutations(repeating, 'all')).toEqual([
      { kind: 'remove', id: 'series-1' },
    ]);
    const single = makeBlock({ id: 'one-off', title: 'Call', repeat: null });
    expect(buildBlockRemoveMutations(single, 'this')).toEqual([
      { kind: 'remove', id: 'one-off' },
    ]);
  });
});

describe('project strips and spaces', () => {
  const projA = makePara({ id: 'proj-a', title: 'Project A', type: 'project', status: 'active' });
  const projB = makePara({ id: 'proj-b', title: 'Project B', type: 'project', status: 'active' });
  const area = makePara({ id: 'area-health', title: 'Health', type: 'area', status: 'active' });
  const paraItems = [projA, projB, area];

  test('merges overlapping and touching project intervals and never exposes titles', () => {
    const dateKey = '2027-01-06';
    const strips = mergeProjectStripsForDay(
      [
        {
          projectId: 'proj-a',
          projectName: 'Project A',
          startMs: msFromBkkDateMinutes(dateKey, 540),
          endMs: msFromBkkDateMinutes(dateKey, 600),
        },
        {
          projectId: 'proj-a',
          projectName: 'Project A',
          startMs: msFromBkkDateMinutes(dateKey, 600),
          endMs: msFromBkkDateMinutes(dateKey, 660),
        },
        {
          projectId: 'proj-a',
          projectName: 'Project A',
          startMs: msFromBkkDateMinutes(dateKey, 630),
          endMs: msFromBkkDateMinutes(dateKey, 720),
        },
        {
          projectId: 'proj-b',
          projectName: 'Project B',
          startMs: msFromBkkDateMinutes(dateKey, 600),
          endMs: msFromBkkDateMinutes(dateKey, 690),
        },
      ],
      dateKey,
      [projA, projB],
    );
    expect(strips.map((s) => s.label)).toEqual([
      'Project A · 09:00–12:00',
      'Project B · 10:00–11:30',
    ]);
  });

  test('Personal collapses project blocks and events into strips without titles', () => {
    const calendars: DeviceCalendar[] = [
      { key: 'cal-a', name: 'Work A', color: '#0f9d58', spaceId: 'proj-a', ownerKey: 'o1' },
      { key: 'cal-p', name: 'Personal', color: '#1a73e8', spaceId: null, ownerKey: 'o1' },
      { key: 'cal-s', name: 'Shared', color: '#fbbc04', spaceId: null, ownerKey: 'o2' },
    ];
    const events: DeviceCalendarEvent[] = [
      {
        calendarKey: 'cal-a',
        eventId: 11,
        title: 'Secret Launch Sync',
        startIso: '2027-01-06T09:30:00+07:00',
        endIso: '2027-01-06T10:30:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'cal-a',
        eventId: 12,
        title: 'Hidden All Day',
        startIso: '2027-01-06T00:00:00+07:00',
        endIso: '2027-01-07T00:00:00+07:00',
        allDay: true,
        startDate: '2027-01-06',
        endDate: '2027-01-07',
      },
      {
        calendarKey: 'cal-p',
        eventId: 13,
        title: 'Dentist',
        startIso: '2027-01-06T14:00:00+07:00',
        endIso: '2027-01-06T15:00:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'cal-s',
        eventId: 14,
        title: 'Dinner',
        startIso: '2027-01-06T19:00:00+07:00',
        endIso: '2027-01-06T20:00:00+07:00',
        allDay: false,
      },
    ];
    const blocks: PlanBlockOccurrence[] = [
      makeBlock({
        id: 'b1',
        title: 'Secret Design Spec',
        paraItemId: 'proj-a',
        startIso: '2027-01-06T09:00:00+07:00',
        endIso: '2027-01-06T09:45:00+07:00',
      }),
      makeBlock({
        id: 'b2',
        title: 'Run',
        paraItemId: 'area-health',
        startIso: '2027-01-06T07:00:00+07:00',
        endIso: '2027-01-06T08:00:00+07:00',
      }),
    ];

    const personal = buildDaySchedule({
      dateKey: '2027-01-06',
      blocks,
      calendars,
      events,
      paraItems,
      space: { kind: 'personal' },
    });
    expect(personal.spanEvents).toHaveLength(0);
    expect(personal.timedItems.map((i) => (i.kind === 'block' ? i.block.title : i.event.title))).toEqual([
      'Run',
      'Dentist',
      'Dinner',
    ]);
    expect(personal.projectStrips.map((s) => s.label)).toEqual(['Project A · 09:00–10:30']);
    const serialized = JSON.stringify(personal);
    expect(serialized).not.toContain('Secret Launch Sync');
    expect(serialized).not.toContain('Secret Design Spec');
    expect(serialized).not.toContain('Hidden All Day');

    const allView = buildDaySchedule({
      dateKey: '2027-01-06',
      blocks,
      calendars,
      events,
      paraItems,
      space: { kind: 'all' },
    });
    expect(allView.spanEvents.map((e) => e.event.title)).toEqual(['Hidden All Day']);
    expect(allView.timedItems.map((i) => (i.kind === 'block' ? i.block.title : i.event.title))).toEqual([
      'Run',
      'Secret Design Spec',
      'Secret Launch Sync',
      'Dentist',
      'Dinner',
    ]);

    const projView = buildDaySchedule({
      dateKey: '2027-01-06',
      blocks,
      calendars,
      events,
      paraItems,
      space: { kind: 'project', projectId: 'proj-a' },
    });
    expect(projView.projectStrips).toHaveLength(0);
    expect(projView.spanEvents.map((e) => e.event.title)).toEqual(['Hidden All Day']);
    expect(projView.timedItems.map((i) => (i.kind === 'block' ? i.block.title : i.event.title))).toEqual([
      'Secret Design Spec',
      'Secret Launch Sync',
    ]);
  });

  test('filters open tasks for spaces and keeps GitHub issues in their project space', () => {
    const tasks: Task[] = [
      makeTask({ id: 't1', title: 'Buy milk', paraItemId: null }),
      makeTask({ id: 't2', title: 'Stretch', paraItemId: 'area-health' }),
      makeTask({ id: 't3', title: 'Plan A', paraItemId: 'proj-a' }),
      makeTask({
        id: 't4',
        title: 'GH Issue',
        paraItemId: 'proj-a',
        externalSource: 'github',
      }),
      makeTask({ id: 't5', title: 'Done task', status: 'done', paraItemId: null }),
    ];
    expect(filterOpenTasksForSpace(tasks, { kind: 'personal' }, paraItems).map((t) => t.id)).toEqual([
      't1',
      't2',
    ]);
    expect(
      filterOpenTasksForSpace(tasks, { kind: 'project', projectId: 'proj-a' }, paraItems).map(
        (t) => t.id,
      ),
    ).toEqual(['t3', 't4']);
    expect(filterOpenTasksForSpace(tasks, { kind: 'all' }, paraItems).map((t) => t.id)).toEqual([
      't1',
      't2',
      't3',
    ]);
  });
});

describe('collapseDuplicateEvents', () => {
  test('collapses duplicates by ownerKey + title + start + end with a deterministic choice', () => {
    const calMap = new Map<string, DeviceCalendar>([
      ['c-b', { key: 'c-b', name: 'Copy', color: '#888888', spaceId: null, ownerKey: 'acct-1' }],
      ['c-a', { key: 'c-a', name: 'Main', color: '#1a73e8', spaceId: null, ownerKey: 'acct-1' }],
      ['c-other', { key: 'c-other', name: 'Other', color: '#ea4335', spaceId: null, ownerKey: 'acct-2' }],
    ]);
    const events: DeviceCalendarEvent[] = [
      {
        calendarKey: 'c-b',
        eventId: 1,
        title: 'Standup',
        startIso: '2027-01-06T09:00:00+07:00',
        endIso: '2027-01-06T09:30:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'c-a',
        eventId: 2,
        title: 'Standup',
        startIso: '2027-01-06T09:00:00+07:00',
        endIso: '2027-01-06T09:30:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'c-other',
        eventId: 3,
        title: 'Standup',
        startIso: '2027-01-06T09:00:00+07:00',
        endIso: '2027-01-06T09:30:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'c-b',
        eventId: 4,
        title: 'Holiday',
        startIso: '2027-01-06T00:00:00+07:00',
        endIso: '2027-01-07T00:00:00+07:00',
        allDay: true,
        startDate: '2027-01-06',
        endDate: '2027-01-07',
      },
      {
        calendarKey: 'c-a',
        eventId: 5,
        title: 'Holiday',
        startIso: '2027-01-05T17:00:00Z',
        endIso: '2027-01-06T17:00:00Z',
        allDay: true,
        startDate: '2027-01-06',
        endDate: '2027-01-07',
      },
      {
        calendarKey: 'c-a',
        eventId: 9,
        title: 'Sync',
        startIso: '2027-01-06T11:00:00+07:00',
        endIso: '2027-01-06T11:30:00+07:00',
        allDay: false,
      },
      {
        calendarKey: 'c-a',
        eventId: 7,
        title: 'Sync',
        startIso: '2027-01-06T11:00:00+07:00',
        endIso: '2027-01-06T11:30:00+07:00',
        allDay: false,
      },
    ];
    expect(collapseDuplicateEvents(events, calMap).map((e) => e.eventId)).toEqual([2, 3, 5, 7]);
    expect(collapseDuplicateEvents([...events].reverse(), calMap).map((e) => e.eventId).sort()).toEqual([
      2, 3, 5, 7,
    ]);
  });
});
