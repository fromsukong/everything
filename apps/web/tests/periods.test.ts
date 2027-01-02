import { describe, expect, test } from 'bun:test';
import type { Goal } from '../src/lib/goals';
import {
  type LifePeriods,
  applyByWhenChoice,
  byWhenOptions,
  elapsedPercent,
  formatDaysLeft,
  groupActiveGoals,
  inferByWhenChoice,
  onTrackSummary,
  parseProfileView,
  projectPeriodSummary,
} from '../src/lib/periods';

// Invented sample profile (birth date is synthetic test data).
const SAMPLE_PROFILE = {
  birthDate: '1995-06-15',
  periods: {
    age: 31,
    year: { start: '2026-06-15', end: '2027-06-14' },
    current: { number: 3, start: '2026-12-15', end: '2027-03-14' },
    upcoming: [
      { age: 31, number: 3, start: '2026-12-15', end: '2027-03-14' },
      { age: 31, number: 4, start: '2027-03-15', end: '2027-06-14' },
      { age: 32, number: 1, start: '2027-06-15', end: '2027-09-14' },
      { age: 32, number: 2, start: '2027-09-15', end: '2027-12-14' },
      { age: 32, number: 3, start: '2027-12-15', end: '2028-03-14' },
    ],
  },
};

const PERIODS: LifePeriods = SAMPLE_PROFILE.periods;
const TODAY = '2027-01-02';

function goal(id: string, overrides: Partial<Goal> = {}): Goal {
  return {
    id,
    title: `Goal ${id}`,
    note: null,
    areaId: null,
    startDate: '2026-12-15',
    targetDate: null,
    measure: { kind: 'none' },
    steps: [],
    status: 'active',
    progress: {
      percent: 50,
      current: null,
      target: null,
      start: null,
      pace: 'on_track',
      asOf: null,
      weekDone: null,
      perWeek: null,
      streak: null,
      streakUnit: null,
    },
    ...overrides,
  };
}

describe('profile parsing', () => {
  test('parses full profile, null profile, and rejects malformed payloads', () => {
    expect(parseProfileView(SAMPLE_PROFILE)).toEqual(SAMPLE_PROFILE);
    expect(parseProfileView({ birthDate: null, periods: null })).toEqual({
      birthDate: null,
      periods: null,
    });
    expect(parseProfileView({ birthDate: 'not-a-date', periods: null })).toBeNull();
    expect(
      parseProfileView({
        birthDate: '1995-06-15',
        periods: { ...PERIODS, current: { number: 5, start: '2026-12-15', end: '2027-03-14' } },
      }),
    ).toBeNull();
  });
});

describe('By when chooser options and dates', () => {
  test('shows only Pick a date and No date when birth date is absent', () => {
    expect(byWhenOptions(null)).toEqual([
      { kind: 'custom', label: 'Pick a date' },
      { kind: 'none', label: 'No date' },
    ]);
  });

  test('shows personal quarter and year options when birth date is set', () => {
    expect(byWhenOptions(PERIODS)).toEqual([
      { kind: 'this_quarter', label: 'This quarter · 14 Mar 2027' },
      { kind: 'next_quarter', label: 'Next quarter · 14 Jun 2027' },
      { kind: 'this_year', label: 'This year of yours · 14 Jun 2027' },
      { kind: 'custom', label: 'Pick a date' },
      { kind: 'none', label: 'No date' },
    ]);
  });

  test('sets startDate and targetDate for Next quarter and restores base start when switching back', () => {
    const next = applyByWhenChoice(
      'next_quarter',
      { startDate: '2027-01-02', targetDate: '' },
      '2027-01-02',
      PERIODS,
      TODAY,
    );
    expect(next).toEqual({ startDate: '2027-03-15', targetDate: '2027-06-14' });
    expect(inferByWhenChoice(next.startDate, next.targetDate, PERIODS)).toBe('next_quarter');

    const backToThisQuarter = applyByWhenChoice(
      'this_quarter',
      next,
      '2027-01-02',
      PERIODS,
      TODAY,
    );
    expect(backToThisQuarter).toEqual({ startDate: '2027-01-02', targetDate: '2027-03-14' });
    expect(
      inferByWhenChoice(backToThisQuarter.startDate, backToThisQuarter.targetDate, PERIODS),
    ).toBe('this_quarter');

    const thisYear = applyByWhenChoice('this_year', next, '2027-01-02', PERIODS, TODAY);
    expect(thisYear).toEqual({ startDate: '2027-01-02', targetDate: '2027-06-14' });

    const cleared = applyByWhenChoice('none', next, '', PERIODS, '');
    expect(cleared).toEqual({ startDate: '', targetDate: '' });

    // Same end date as next quarter, but different start date -> custom.
    expect(inferByWhenChoice('2027-01-02', '2027-06-14', PERIODS)).toBe('this_year');
    expect(inferByWhenChoice('2027-01-02', '2027-04-20', PERIODS)).toBe('custom');
    expect(inferByWhenChoice('', '', PERIODS)).toBe('none');
  });

  test('falls back to fallbackStartDate when baseStartDate exceeds the chosen end date', () => {
    const res = applyByWhenChoice(
      'this_quarter',
      { startDate: '2027-03-15', targetDate: '2027-06-14' },
      '2027-04-01',
      PERIODS,
      TODAY,
    );
    expect(res).toEqual({ startDate: TODAY, targetDate: '2027-03-14' });
  });
});

describe('goal grouping and on-track summary', () => {
  test('formats x of y on track across active goals', () => {
    const active = [
      goal('a', { progress: { ...goal('a').progress, pace: 'on_track' } }),
      goal('b', { progress: { ...goal('b').progress, pace: 'behind' } }),
      goal('c', { progress: { ...goal('c').progress, pace: 'on_track' } }),
      goal('d', { progress: { ...goal('d').progress, pace: 'no_data' } }),
    ];
    expect(onTrackSummary(active)).toBe('2 of 4 on track');
  });

  test('groups into Past due, This quarter, Next quarter, Later, No date and sorts inside dated groups', () => {
    const active = [
      goal('nodate-1'),
      goal('later', { targetDate: '2027-09-01' }),
      goal('q-late', { targetDate: '2027-03-14' }),
      goal('past-b', { targetDate: '2026-12-30' }),
      goal('next-b', { targetDate: '2027-06-14' }),
      goal('q-early', { targetDate: '2027-01-20' }),
      goal('past-a', { targetDate: '2026-12-01' }),
      goal('next-a', { targetDate: '2027-04-01' }),
      goal('nodate-2'),
    ];
    const groups = groupActiveGoals(active, TODAY, PERIODS);
    expect(groups.map((g) => [g.key, g.title, g.goals.map((x) => x.id)])).toEqual([
      ['past_due', 'Past due', ['past-a', 'past-b']],
      ['this_quarter', 'This quarter', ['q-early', 'q-late']],
      ['next_quarter', 'Next quarter', ['next-a', 'next-b']],
      ['later', 'Later', ['later']],
      ['no_date', 'No date', ['nodate-1', 'nodate-2']],
    ]);
    expect(groups[1]?.meta).toBe('age 31 Q3 · 71 days left');
    expect(groups[2]?.meta).toBe('age 31 Q4');
  });

  test('hides empty groups and works without birth date periods', () => {
    const onlyThisQuarter = [goal('q1', { targetDate: '2027-02-01' })];
    const groups = groupActiveGoals(onlyThisQuarter, TODAY, PERIODS);
    expect(groups.map((g) => g.key)).toEqual(['this_quarter']);

    const withoutPeriods = groupActiveGoals(
      [
        goal('past', { targetDate: '2026-12-31' }),
        goal('future', { targetDate: '2027-02-01' }),
        goal('none'),
      ],
      TODAY,
      null,
    );
    expect(withoutPeriods.map((g) => [g.key, g.goals.map((x) => x.id)])).toEqual([
      ['past_due', ['past']],
      ['later', ['future']],
      ['no_date', ['none']],
    ]);
  });
});

describe('project period progress and days left', () => {
  test('computes elapsedPercent and days-left labels', () => {
    expect(elapsedPercent('2027-01-01', '2027-01-11', '2026-12-31')).toBe(0);
    expect(elapsedPercent('2027-01-01', '2027-01-11', '2027-01-01')).toBe(0);
    expect(elapsedPercent('2027-01-01', '2027-01-11', '2027-01-06')).toBe(50);
    expect(elapsedPercent('2027-01-01', '2027-01-11', '2027-01-11')).toBe(100);
    expect(elapsedPercent('2027-01-01', '2027-01-11', '2027-01-20')).toBe(100);

    expect(formatDaysLeft('2027-01-04', TODAY)).toBe('2 days left');
    expect(formatDaysLeft('2027-01-03', TODAY)).toBe('1 day left');
    expect(formatDaysLeft('2027-01-02', TODAY)).toBe('Due today');
    expect(formatDaysLeft('2027-01-01', TODAY)).toBe('1 day overdue');
    expect(formatDaysLeft('2026-12-30', TODAY)).toBe('3 days overdue');
  });

  test('builds project period summary with quarter tag and elapsed bar', () => {
    const empty = projectPeriodSummary(
      { startDate: null, targetDate: null, status: 'active' },
      TODAY,
      PERIODS,
    );
    expect(empty).toBeNull();

    const active = projectPeriodSummary(
      { startDate: '2026-12-15', targetDate: '2027-03-14', status: 'active' },
      TODAY,
      PERIODS,
    );
    expect(active).toEqual({
      rangeText: '15 Dec 2026 – 14 Mar 2027',
      startDate: '2026-12-15',
      targetDate: '2027-03-14',
      quarterLabel: 'age 31 Q3',
      daysLeftText: '71 days left',
      overdue: false,
      elapsedPercent: 20,
    });

    const overdue = projectPeriodSummary(
      { startDate: '2026-11-01', targetDate: '2026-12-31', status: 'active' },
      TODAY,
      PERIODS,
    );
    expect(overdue?.overdue).toBe(true);
    expect(overdue?.daysLeftText).toBe('2 days overdue');
    expect(overdue?.elapsedPercent).toBe(100);

    const targetOnly = projectPeriodSummary(
      {
        startDate: null,
        targetDate: '2027-01-12',
        createdAt: '2026-12-23T00:00:00+00:00',
        status: 'active',
      },
      TODAY,
      null,
    );
    expect(targetOnly?.rangeText).toBe('by 12 Jan 2027');
    expect(targetOnly?.elapsedPercent).toBe(50);

    const done = projectPeriodSummary(
      { startDate: '2026-11-01', targetDate: '2026-12-31', status: 'done' },
      TODAY,
      PERIODS,
    );
    expect(done?.overdue).toBe(false);
    expect(done?.daysLeftText).toBeNull();
  });
});
