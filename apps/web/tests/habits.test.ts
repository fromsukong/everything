import { afterEach, describe, expect, test } from 'bun:test';
import { createApiClient } from '../src/lib/api';
import {
  type Habit,
  draftFromHabit,
  formatStreak,
  groupIntoWeeks,
  habitRuleText,
  habitsErrorMessage,
  needsNfcTag,
  parseHabitsResponse,
  validateHabitDraft,
} from '../src/lib/habits';

const SAMPLE_HABIT: Habit = {
  id: 'h-1',
  name: 'Sunscreen',
  kind: 'nfc',
  params: { tagIds: ['tag-1'] },
  perWeek: 7,
  today: 'pending',
  weekDone: 3,
  streak: 5,
  streakUnit: 'day',
  days: [
    { date: '2026-12-28', state: 'done' }, // Mon
    { date: '2026-12-29', state: 'done' }, // Tue
    { date: '2026-12-30', state: 'missed' }, // Wed
    { date: '2026-12-31', state: 'done' }, // Thu
    { date: '2027-01-01', state: 'unknown' }, // Fri
    { date: '2027-01-02', state: 'pending' }, // Sat
  ],
};

describe('parseHabitsResponse', () => {
  test('parses valid list and rejects bad payloads', () => {
    expect(parseHabitsResponse({ habits: [SAMPLE_HABIT] })).toEqual([SAMPLE_HABIT]);
    expect(parseHabitsResponse({ habits: [] })).toEqual([]);
    expect(parseHabitsResponse({})).toBeNull();
    expect(parseHabitsResponse({ habits: [{ ...SAMPLE_HABIT, perWeek: 8 }] })).toBeNull();
    expect(
      parseHabitsResponse({
        habits: [{ ...SAMPLE_HABIT, kind: 'sleep', params: { minHours: 7, bedBefore: '25:00' } }],
      }),
    ).toBeNull();
  });
});

describe('habit display helpers', () => {
  test('describes each rule in plain words', () => {
    expect(habitRuleText({ kind: 'nfc', params: { tagIds: [] } })).toBe(
      'Link a tag from your phone',
    );
    expect(needsNfcTag({ kind: 'nfc', params: { tagIds: [] } })).toBe(true);
    expect(habitRuleText({ kind: 'nfc', params: { tagIds: ['a'] } })).toBe('Tap the tag');
    expect(habitRuleText({ kind: 'nfc', params: { tagIds: ['a', 'b'] } })).toBe(
      'Tap one of 2 tags',
    );
    expect(habitRuleText({ kind: 'workout', params: { minMinutes: 20 } })).toBe('20 min workout');
    expect(habitRuleText({ kind: 'sleep', params: { minHours: 7, bedBefore: '00:30' } })).toBe(
      '7 h sleep, in bed by 00:30',
    );
    expect(habitRuleText({ kind: 'sleep', params: { minHours: 7.5, bedBefore: null } })).toBe(
      '7.5 h sleep',
    );
    expect(habitRuleText({ kind: 'steps', params: { minSteps: 6000 } })).toBe('6,000 steps');
  });

  test('formats streaks and groups days into Mon-Sun week columns', () => {
    expect(formatStreak(1, 'day')).toBe('1 day');
    expect(formatStreak(5, 'day')).toBe('5 days');
    expect(formatStreak(1, 'week')).toBe('1 week');
    expect(formatStreak(3, 'week')).toBe('3 weeks');

    const weeks = groupIntoWeeks(SAMPLE_HABIT.days);
    expect(weeks).toHaveLength(1);
    expect(weeks[0]?.[0]?.date).toBe('2026-12-28'); // Monday
    expect(weeks[0]?.[5]?.date).toBe('2027-01-02'); // Saturday
    expect(weeks[0]?.[6]).toBeNull(); // Sunday
  });
});

describe('validateHabitDraft', () => {
  test('validates all habit kinds', () => {
    const nfc = draftFromHabit(null);
    nfc.name = 'Sunscreen';
    expect(validateHabitDraft(nfc)).toEqual({
      ok: true,
      body: { name: 'Sunscreen', kind: 'nfc', params: { tagIds: [] }, perWeek: 7 },
    });

    const sleep = { ...nfc, kind: 'sleep' as const, minHours: '7,5', bedBefore: '00:30' };
    expect(validateHabitDraft(sleep)).toEqual({
      ok: true,
      body: {
        name: 'Sunscreen',
        kind: 'sleep',
        params: { minHours: 7.5, bedBefore: '00:30' },
        perWeek: 7,
      },
    });

    expect(validateHabitDraft({ ...sleep, bedBefore: '9:00' }).ok).toBe(false);
    expect(validateHabitDraft({ ...nfc, kind: 'workout', minMinutes: '0' }).ok).toBe(false);
    expect(validateHabitDraft({ ...nfc, kind: 'steps', minSteps: '6,000' })).toEqual({
      ok: true,
      body: { name: 'Sunscreen', kind: 'steps', params: { minSteps: 6000 }, perWeek: 7 },
    });
  });

  test('error messages never echo private content', () => {
    expect(habitsErrorMessage({ status: 403, isNetwork: false }, 'load')).toContain('read:health');
    expect(habitsErrorMessage({ status: 403, isNetwork: false }, 'save')).toContain('write:health');
  });
});

describe('habits API client', () => {
  const realFetch = globalThis.fetch;
  afterEach(() => {
    globalThis.fetch = realFetch;
  });

  test('calls list, put, and delete endpoints', async () => {
    const calls: Array<{ url: string; method?: string }> = [];
    globalThis.fetch = (async (url: string, init: RequestInit) => {
      calls.push({ url, method: init.method });
      if (init.method === 'DELETE') return new Response(null, { status: 204 });
      if (init.method === 'PUT') {
        return new Response(JSON.stringify({ habit: SAMPLE_HABIT }), { status: 201 });
      }
      return new Response(JSON.stringify({ habits: [SAMPLE_HABIT] }), { status: 200 });
    }) as unknown as typeof fetch;

    const api = createApiClient({ baseUrl: 'http://127.0.0.1:8788', token: 'test-token' });
    const list = await api.listHabits(35);
    expect(list).toHaveLength(1);
    const saved = await api.putHabit('h-1', {
      name: 'Sunscreen',
      kind: 'nfc',
      params: { tagIds: ['tag-1'] },
      perWeek: 7,
    });
    expect(saved.id).toBe('h-1');
    await api.deleteHabit('h-1');
    expect(calls).toEqual([
      { url: 'http://127.0.0.1:8788/v1/habits?days=35', method: 'GET' },
      { url: 'http://127.0.0.1:8788/v1/habits/h-1', method: 'PUT' },
      { url: 'http://127.0.0.1:8788/v1/habits/h-1', method: 'DELETE' },
    ]);
  });
});
