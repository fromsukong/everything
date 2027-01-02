import { describe, expect, test } from 'bun:test';
import {
  draftFromGoal,
  formatBahtFromSatang,
  formatShortDate,
  goalSummaryLine,
  goalsErrorMessage,
  paceLabel,
  parseGoalsResponse,
  validateGoalDraft,
} from '../src/lib/goals';

describe('goals parsing and formatting', () => {
  test('parses valid goals response and rejects malformed payloads', () => {
    const raw = {
      goals: [
        {
          id: 'g1',
          title: 'Target weight',
          note: null,
          areaId: 'area-1',
          startDate: '2027-01-01',
          targetDate: '2027-03-31',
          measure: { kind: 'weight', targetKg: 68.0 },
          steps: [{ id: 's1', title: 'Buy scale', done: true }],
          status: 'active',
          progress: {
            percent: 45,
            current: 72.4,
            target: 68.0,
            start: 76.0,
            pace: 'on_track',
            asOf: null,
            weekDone: null,
            perWeek: null,
            streak: null,
            streakUnit: null,
          },
        },
      ],
    };
    const parsed = parseGoalsResponse(raw);
    expect(parsed).not.toBeNull();
    expect(parsed?.[0]?.title).toBe('Target weight');
    expect(goalSummaryLine(parsed![0]!)).toBe('72.4 kg, target 68 kg');
    expect(paceLabel('on_track')).toBe('On track');
    expect(formatShortDate('2027-03-31', true)).toBe('31 Mar 2027');
    expect(formatShortDate('2026-12-31', false)).toBe('31 Dec');
    expect(formatBahtFromSatang(1_200_000)).toBe('฿12,000');
    expect(formatBahtFromSatang(-50_000)).toBe('-฿500');

    expect(parseGoalsResponse({ goals: [{ id: 'bad' }] })).toBeNull();
  });

  test('formats save, spend, habit, and steps summary lines', () => {
    const base = {
      id: 'g',
      title: 'T',
      note: null,
      areaId: null,
      startDate: '2027-01-01',
      targetDate: null,
      steps: [],
      status: 'active' as const,
      progress: {
        percent: 12,
        current: 1_200_000,
        target: 10_000_000,
        start: 0,
        pace: 'on_track' as const,
        asOf: '2026-12-31',
        weekDone: null,
        perWeek: null,
        streak: null,
        streakUnit: null,
      },
    };
    expect(goalSummaryLine({ ...base, measure: { kind: 'save', targetSatang: 10_000_000 } })).toBe(
      '฿12,000 of ฿100,000 saved',
    );
    expect(
      goalSummaryLine({
        ...base,
        measure: { kind: 'spend', limitSatang: 1_500_000, space: 'all' },
        progress: { ...base.progress, current: 420_000 },
      }),
    ).toBe('฿4,200 of ฿15,000 this month');
    expect(
      goalSummaryLine({
        ...base,
        measure: { kind: 'habit', habitId: 'h1' },
        progress: { ...base.progress, weekDone: 2, perWeek: 3 },
      }),
    ).toBe('2 of 3 this week');
    expect(
      goalSummaryLine({
        ...base,
        measure: { kind: 'none' },
        steps: [
          { id: '1', title: 'A', done: true },
          { id: '2', title: 'B', done: false },
        ],
      }),
    ).toBe('1 of 2 steps');
  });

  test('validates goal draft including inline new habit and error messages', () => {
    const d = draftFromGoal(null, '2027-01-02', []);
    d.title = 'Guitar';
    d.measureKind = 'habit';
    d.habitMode = 'new';
    d.newHabit.name = 'Fingerstyle';
    d.newHabit.kind = 'nfc';
    d.newHabit.perWeek = 4;
    const ok = validateGoalDraft(d);
    expect(ok.ok).toBe(true);
    if (ok.ok) {
      expect(ok.newHabitBody?.name).toBe('Fingerstyle');
      expect(ok.newHabitBody?.perWeek).toBe(4);
    }

    d.targetDate = '2026-12-01';
    expect(validateGoalDraft(d).ok).toBe(false);

    expect(goalsErrorMessage({ status: 403, isNetwork: false }, 'load')).toContain('read:health');
    expect(goalsErrorMessage({ status: 403, isNetwork: false }, 'save')).toContain('write:plan');
  });
});
