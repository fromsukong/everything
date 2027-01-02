import { describe, expect, test } from 'bun:test';
import {
  GOAL_MEASURE_OPTIONS,
  draftFromGoal,
  formatBahtFromSatang,
  formatShortDate,
  goalSummaryLine,
  goalToPutBody,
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

  test('labels the step goal type "Achieve something"', () => {
    expect(GOAL_MEASURE_OPTIONS.find((opt) => opt.value === 'none')?.label).toBe(
      'Achieve something',
    );
  });

  test('parses step dueDate and applies keep/clear/set semantics on write', () => {
    const parsed = parseGoalsResponse({
      goals: [
        {
          id: 'g1',
          title: 'Ship release',
          note: null,
          areaId: null,
          startDate: '2027-01-01',
          targetDate: '2027-03-14',
          measure: { kind: 'none' },
          steps: [
            { id: 'keep-me', title: 'Draft', done: false, dueDate: '2027-01-20' },
            { id: 'clear-me', title: 'Review', done: false, dueDate: '2027-01-25' },
            { id: 'change-me', title: 'Test', done: false, dueDate: '2027-02-01' },
            { id: 'no-date', title: 'Notes', done: true },
          ],
          status: 'active',
          progress: {
            percent: 25,
            current: 1,
            target: 4,
            start: 0,
            pace: 'on_track',
            asOf: null,
            weekDone: null,
            perWeek: null,
            streak: null,
            streakUnit: null,
          },
        },
      ],
    });
    expect(parsed).not.toBeNull();
    const original = parsed![0]!;
    expect(original.steps[0]?.dueDate).toBe('2027-01-20');
    expect(original.steps[3]?.dueDate).toBeUndefined();

    // Invalid step dueDate rejected.
    expect(
      parseGoalsResponse({
        goals: [{ ...original, steps: [{ id: 'bad', title: 'Bad', done: false, dueDate: 'nope' }] }],
      }),
    ).toBeNull();

    // Toggling a step via goalToPutBody omits dueDate so server preserves stored dates.
    const quickToggle = goalToPutBody(original);
    for (const s of quickToggle.steps) {
      expect('dueDate' in s).toBe(false);
    }

    // Edit dialog: keep, clear (explicit null), change (new string), new with/without date.
    const draft = draftFromGoal(original, '2027-01-02', []);
    draft.steps[1]!.dueDate = ''; // clear existing
    draft.steps[2]!.dueDate = '2027-02-15'; // update existing
    draft.steps.push({ id: 'new-dated', title: 'Launch', done: false, dueDate: '2027-03-01' });
    draft.steps.push({ id: 'new-plain', title: 'Retro', done: false, dueDate: '' });

    const validated = validateGoalDraft(draft, original);
    expect(validated.ok).toBe(true);
    if (!validated.ok) return;

    const byId = new Map(validated.body.steps.map((s) => [s.id, s]));
    expect('dueDate' in byId.get('keep-me')!).toBe(false);
    expect('dueDate' in byId.get('clear-me')!).toBe(true);
    expect(byId.get('clear-me')?.dueDate).toBeNull();
    expect(byId.get('change-me')?.dueDate).toBe('2027-02-15');
    expect('dueDate' in byId.get('no-date')!).toBe(false);
    expect(byId.get('new-dated')?.dueDate).toBe('2027-03-01');
    expect('dueDate' in byId.get('new-plain')!).toBe(false);
  });

  test('parses career milestone goals and preserves career measure in drafts', () => {
    const base = {
      id: 'g-career',
      title: 'Career step',
      note: null,
      areaId: null,
      startDate: '2027-01-01',
      targetDate: null,
      steps: [{ id: 's1', title: 'Plan', done: false }],
      status: 'active',
      progress: {
        percent: null,
        current: null,
        target: null,
        start: null,
        pace: 'no_data',
        asOf: null,
        weekDone: null,
        perWeek: null,
        streak: null,
        streakUnit: null,
      },
    };
    const parsed = parseGoalsResponse({
      goals: [
        { ...base, measure: { kind: 'career' } },
        { ...base, id: 'g-role', measure: { kind: 'career', roleId: 'r-1' } },
        { ...base, id: 'g-null-role', measure: { kind: 'career', roleId: null } },
      ],
    });
    expect(parsed).not.toBeNull();
    expect(parsed?.[0]?.measure).toEqual({ kind: 'career' });
    expect(goalSummaryLine(parsed![0]!)).toBe('Career milestone');
    expect(parsed?.[1]?.measure).toEqual({ kind: 'career', roleId: 'r-1' });
    expect(parsed?.[2]?.measure).toEqual({ kind: 'career' });

    expect(
      parseGoalsResponse({ goals: [{ ...base, measure: { kind: 'career', roleId: 42 } }] }),
    ).toBeNull();

    const withRole = parsed![1]!;
    const draft = draftFromGoal(withRole, '2027-01-02', []);
    expect(draft.measureKind).toBe('career');
    const validated = validateGoalDraft(draft, withRole);
    expect(validated.ok).toBe(true);
    if (validated.ok) {
      expect(validated.body.measure).toEqual({ kind: 'career', roleId: 'r-1' });
      expect(validated.body.title).toBe('Career step');
      expect(validated.body.startDate).toBe('2027-01-01');
      expect(validated.body.targetDate).toBeNull();
    }

    const anyDraft = draftFromGoal(parsed![0]!, '2027-01-02', []);
    const anyValidated = validateGoalDraft(anyDraft, parsed![0]!);
    expect(anyValidated.ok).toBe(true);
    if (anyValidated.ok) {
      expect(anyValidated.body.measure).toEqual({ kind: 'career' });
    }
  });
});
