import { describe, expect, test } from 'bun:test';
import { type Task, TaskSchema } from '@everything/api-contract';
import {
  filterSuggestions,
  groupOpenTasks,
  issueBadge,
  parseChecklistDraft,
  parseQuickAdd,
  relativeDateLabel,
  sortDoneTasks,
  splitItemLines,
  taskMetaLine,
} from '../src/lib/tasks/rules';

// 2027-01-02 is a Saturday.
const TODAY = '2027-01-02';

function task(id: string, overrides: Partial<Task> = {}): Task {
  return TaskSchema.parse({
    id,
    title: id,
    notes: null,
    status: 'todo',
    priority: 3,
    estimateMinutes: null,
    paraItemId: null,
    dueDate: null,
    rev: 0,
    updatedAt: '2027-01-01T00:00:00+00:00',
    ...overrides,
  });
}

describe('grouping', () => {
  test('groups by plan date, falling back to the deadline, and drops empty groups', () => {
    const groups = groupOpenTasks(
      [
        task('later', { plannedDate: '2027-01-09' }),
        task('none'),
        task('deadline-only', { dueDate: TODAY }),
        task('late', { plannedDate: '2027-01-01' }),
        task('planned-wins', { plannedDate: '2027-01-03', dueDate: '2026-12-30' }),
      ],
      TODAY,
    );
    expect(groups.map((g) => [g.key, g.tasks.map((t) => t.id)])).toEqual([
      ['overdue', ['late']],
      ['today', ['deadline-only']],
      ['upcoming', ['planned-wins', 'later']],
      ['undated', ['none']],
    ]);
    expect(groupOpenTasks([task('a')], TODAY).map((g) => g.key)).toEqual(['undated']);
  });

  test('orders by date, then time, priority and newest', () => {
    const [group] = groupOpenTasks(
      [
        task('old', { createdAt: '2027-01-01T01:00:00Z' }),
        task('new', { createdAt: '2027-01-01T02:00:00Z' }),
        task('urgent', { priority: 1 }),
        task('timed', { plannedTime: '08:00' }),
      ],
      TODAY,
    );
    expect(group?.tasks.map((t) => t.id)).toEqual(['timed', 'urgent', 'new', 'old']);
  });

  test('lists the latest completion first', () => {
    const done = sortDoneTasks([
      task('first', { status: 'done', completedAt: '2027-01-01T01:00:00+00:00' }),
      task('second', { status: 'done', completedAt: '2027-01-02T01:00:00+00:00' }),
    ]);
    expect(done.map((t) => t.id)).toEqual(['second', 'first']);
  });
});

describe('row text', () => {
  test('labels dates relative to the Bangkok day', () => {
    expect(relativeDateLabel('2027-01-01', TODAY)).toBe('yesterday');
    expect(relativeDateLabel('2027-01-03', TODAY)).toBe('tomorrow');
    expect(relativeDateLabel('2027-01-05', TODAY)).toBe('Tue');
    expect(relativeDateLabel('2027-02-03', TODAY)).toBe('3 Feb');
    expect(relativeDateLabel('2026-12-20', TODAY)).toBe('20 Dec 2026');
  });

  test('summarises deadline, time, checklist and repeat, warning when late', () => {
    const line = taskMetaLine(
      task('a', {
        plannedDate: TODAY,
        dueDate: '2027-01-01',
        plannedTime: '14:00',
        repeat: 'weekly',
        items: [
          { id: '1', title: 'x', position: 0, done: true },
          { id: '2', title: 'y', position: 1, done: false },
        ],
      }),
      TODAY,
    );
    expect(line).toEqual({
      text: 'deadline yesterday · 14:00 · 1 of 2 · repeats weekly',
      warn: true,
    });
    expect(taskMetaLine(task('b'), TODAY)).toBeNull();
  });

  test('reads the completion day in Bangkok', () => {
    // 18:00 UTC on 1 Jan is 01:00 on 2 Jan in Bangkok.
    const done = task('a', { status: 'done', completedAt: '2027-01-01T18:00:00+00:00' });
    expect(taskMetaLine(done, TODAY)).toEqual({ text: 'done today', warn: false });
  });

  test('badges GitHub issues only', () => {
    expect(issueBadge(task('a', { externalSource: 'github', externalId: 'o/r#12' }))).toBe('#12');
    expect(issueBadge(task('b'))).toBeNull();
  });
});

describe('quick add', () => {
  test('splits a checklist without eating times or URLs', () => {
    expect(parseChecklistDraft('groceries: milk, eggs')).toEqual({
      title: 'groceries',
      items: ['milk', 'eggs'],
    });
    expect(parseChecklistDraft('call at 10: 00, then go')).toBeNull();
    expect(parseChecklistDraft('read https://example.com, later')).toBeNull();
    expect(parseChecklistDraft('note: single thing')).toBeNull();
    expect(splitItemLines('- milk\n\n• eggs \r\nbread')).toEqual(['milk', 'eggs', 'bread']);
  });

  test('takes a day word out of the title', () => {
    expect(parseQuickAdd('pay rent tomorrow', TODAY)).toEqual({
      title: 'pay rent',
      plannedDate: '2027-01-03',
      items: [],
    });
    // Saturday typed on a Saturday means next week.
    expect(parseQuickAdd('saturday run', TODAY)?.plannedDate).toBe('2027-01-09');
    expect(parseQuickAdd('ซื้อของ พรุ่งนี้', TODAY)).toMatchObject({
      title: 'ซื้อของ',
      plannedDate: '2027-01-03',
    });
    expect(parseQuickAdd('monitor the build', TODAY)?.plannedDate).toBeNull();
    expect(parseQuickAdd('ship fri', TODAY, '2027-03-01')?.plannedDate).toBe('2027-03-01');
    expect(parseQuickAdd('   ', TODAY)).toBeNull();
  });

  test('suggests only items not yet on the list', () => {
    const items = [{ id: '1', title: 'Milk', position: 0, done: false }];
    expect(
      filterSuggestions([{ title: 'milk' }, { title: 'Eggs' }, { title: 'eggs ' }], items),
    ).toEqual(['Eggs']);
  });
});
