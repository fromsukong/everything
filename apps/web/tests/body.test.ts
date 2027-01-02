import { afterEach, describe, expect, test } from 'bun:test';
import { ApiError, createApiClient } from '../src/lib/api';
import {
  type WeightEntry,
  formatDuration,
  formatNapBadge,
  formatWeightDay,
  formatWeightDelta,
  formatWeightKg,
  parseBodySummary,
  parseWeightKg,
  sleepRows,
  weightRows,
} from '../src/lib/body';
import {
  bodyErrorMessage,
  isWeightSaved,
  keepsWeightEntry,
  planWeightEntry,
} from '../src/lib/body-actions';
import { NAV_ITEMS } from '../src/lib/nav';
// Captured from `GET /v1/health/summary` on a local everything-server seeded with invented data.
import fixture from './fixtures/health-summary.json';

function summary() {
  const parsed = parseBodySummary(fixture);
  if (!parsed) throw new Error('fixture did not parse');
  return parsed;
}

function weight(patch: Partial<WeightEntry> = {}): WeightEntry {
  return {
    id: 'w1',
    deviceId: 'desktop',
    valueNum: 62.4,
    measuredAt: '2027-01-01T23:50:00.000Z',
    ...patch,
  };
}

describe('navigation', () => {
  test('lists Body after Tasks, Habits after Body, and Goals after Habits', () => {
    expect(NAV_ITEMS.map((item) => item.label)).toEqual([
      'Calendar',
      'Tasks',
      'Body',
      'Habits',
      'Goals',
      'Wealth',
      'Projects',
    ]);
  });
});

describe('parseBodySummary', () => {
  test('reads a server reply, newest first', () => {
    const parsed = summary();
    expect(parsed.targetSleepMinutes).toBe(480);
    expect(parsed.sleepNights).toHaveLength(14);
    expect(parsed.sleepNights[0]?.sleepDate).toBe('2027-01-02');
    expect(parsed.weightHistory).toHaveLength(16);
    expect(parsed.weightHistory[0]?.valueNum).toBe(62.4);
  });

  test('accepts an empty server', () => {
    expect(
      parseBodySummary({ targetSleepMinutes: 480, sleepNights: [], weightHistory: [] }),
    ).toEqual({ targetSleepMinutes: 480, sleepNights: [], weightHistory: [] });
  });

  test('rejects the whole reply when any row or field is wrong', () => {
    const [night] = fixture.sleepNights;
    const [entry] = fixture.weightHistory;
    expect(parseBodySummary(null)).toBeNull();
    expect(parseBodySummary({ error: 'missing scope: read:health' })).toBeNull();
    expect(parseBodySummary({ ...fixture, targetSleepMinutes: '480' })).toBeNull();
    expect(parseBodySummary({ ...fixture, sleepNights: undefined })).toBeNull();
    expect(
      parseBodySummary({ ...fixture, sleepNights: [{ ...night, durationMinutes: 1.5 }] }),
    ).toBeNull();
    expect(
      parseBodySummary({ ...fixture, weightHistory: [entry, { ...entry, valueNum: '62' }] }),
    ).toBeNull();
    expect(
      parseBodySummary({ ...fixture, weightHistory: [{ ...entry, measuredAt: 1 }] }),
    ).toBeNull();
  });
});

describe('sleep display', () => {
  test('formats durations and naps like the phone', () => {
    expect(formatDuration(0)).toBe('0m');
    expect(formatDuration(45)).toBe('45m');
    expect(formatDuration(480)).toBe('8h');
    expect(formatDuration(432)).toBe('7h 12m');
    expect(formatDuration(-5)).toBe('0m');
    expect(formatNapBadge(0)).toBeNull();
    expect(formatNapBadge(25)).toBe('+25m nap');
    expect(formatNapBadge(70)).toBe('+1h 10m nap');
  });

  test('builds at most 14 rows with a bar against the target', () => {
    const nights = Array.from({ length: 20 }, (_, index) => ({
      sleepDate: `2026-12-${String(31 - index).padStart(2, '0')}`,
      durationMinutes: index === 0 ? 600 : 240,
      napMinutes: 0,
    }));
    const rows = sleepRows(nights, 480);
    expect(rows).toHaveLength(14);
    expect(rows[0]).toEqual({
      date: '2026-12-31',
      duration: '10h',
      nap: null,
      estimated: false,
      fraction: 1,
      reachedTarget: true,
    });
    expect(rows[1]?.fraction).toBe(0.5);
    expect(rows[1]?.reachedTarget).toBe(false);
  });

  test('marks phone-estimated nights as estimated', () => {
    const [phone, recorded] = sleepRows(
      [
        { sleepDate: '2027-01-02', durationMinutes: 450, napMinutes: 0, source: 'phone' },
        { sleepDate: '2027-01-01', durationMinutes: 480, napMinutes: 0, source: 'health_connect' },
      ],
      480,
    );
    expect(phone?.estimated).toBe(true);
    expect(recorded?.estimated).toBe(false);
  });

  test('falls back to eight hours and a dash', () => {
    const [row] = sleepRows([{ sleepDate: ' ', durationMinutes: 240, napMinutes: 0 }], 0);
    expect(row?.date).toBe('—');
    expect(row?.fraction).toBe(0.5);
  });
});

describe('weight display', () => {
  test('rounds halves up like the phone', () => {
    expect(formatWeightKg(62)).toBe('62.0 kg');
    expect(formatWeightKg(71.85)).toBe('71.9 kg');
    expect(formatWeightKg(70.05)).toBe('70.1 kg');
    expect(formatWeightKg(62.84)).toBe('62.8 kg');
  });

  test('signs only a gain', () => {
    expect(formatWeightDelta(0.3)).toBe('+0.3');
    expect(formatWeightDelta(-0.25)).toBe('-0.3');
    expect(formatWeightDelta(0)).toBe('0.0');
  });

  test('names the Asia/Bangkok day, not the UTC one', () => {
    expect(formatWeightDay('2027-01-01T16:59:59.999Z')).toBe('Fri 1 Jan');
    expect(formatWeightDay('2027-01-01T17:00:00.000Z')).toBe('Sat 2 Jan');
    expect(formatWeightDay('2026-09-05T05:00:00Z')).toBe('Sat 5 Sep');
    expect(formatWeightDay('2027-01-02T00:30:00+07:00')).toBe('Sat 2 Jan');
    expect(formatWeightDay('not a timestamp')).toBe('not a time');
  });

  test('shows 14 entries, each against the next older one shown', () => {
    const rows = weightRows(summary().weightHistory);
    expect(rows).toHaveLength(14);
    expect(rows[0]).toMatchObject({ day: 'Sat 2 Jan', weight: '62.4 kg', delta: '-0.3' });
    // Measured at 17:30Z on 30 Dec, which is 31 Dec in Bangkok.
    expect(rows[2]).toMatchObject({ day: 'Thu 31 Dec', weight: '62.9 kg', delta: '+0.3' });
    // Like the phone, the 14th entry has no change even though the server sent older ones.
    expect(rows[13]?.delta).toBe('');
    expect(rows[12]?.delta).not.toBe('');
  });
});

describe('typed weight', () => {
  test('accepts what the server accepts, with a dot or a comma', () => {
    expect(parseWeightKg('71.8')).toBe(71.8);
    expect(parseWeightKg(' 71,8 ')).toBe(71.8);
    expect(parseWeightKg('72')).toBe(72);
    expect(parseWeightKg('72.')).toBe(72);
    expect(parseWeightKg('20')).toBe(20);
    expect(parseWeightKg('400')).toBe(400);
  });

  test('refuses anything else', () => {
    for (const raw of ['', ' ', '19.9', '400.1', '-70', '7e1', '0x47', 'NaN', '71.8kg', '7,1,8']) {
      expect(parseWeightKg(raw)).toBeNull();
    }
  });
});

describe('weight writes', () => {
  const NOW = Date.parse('2027-01-02T07:00:00.000Z');
  let next = 0;
  const newId = (): string => `id-${++next}`;

  test('builds a kg entry stamped now under a new client id', () => {
    next = 0;
    expect(planWeightEntry(null, 62.4, NOW, newId)).toEqual({
      deviceId: 'desktop',
      externalId: 'manual:id-1',
      valueNum: 62.4,
      unit: 'kg',
      measuredAt: '2027-01-02T07:00:00.000Z',
      source: 'manual',
    });
  });

  test('a retry of the same weight keeps its id and time', () => {
    next = 0;
    const first = planWeightEntry(null, 62.4, NOW, newId);
    expect(planWeightEntry(first, 62.4, NOW + 60_000, newId)).toBe(first);
    const changed = planWeightEntry(first, 62.5, NOW + 60_000, newId);
    expect(changed.externalId).toBe('manual:id-2');
    expect(changed.measuredAt).toBe('2027-01-02T07:01:00.000Z');
  });

  test('finds an entry the server already has', () => {
    const entry = planWeightEntry(null, 62.4, NOW, newId);
    const row = weight({ measuredAt: '2027-01-02T07:00:00.000Z' });
    expect(isWeightSaved(entry, [row])).toBe(true);
    expect(isWeightSaved(entry, [weight()])).toBe(false);
    expect(isWeightSaved(entry, [{ ...row, deviceId: 'seed' }])).toBe(false);
    expect(isWeightSaved(entry, [{ ...row, valueNum: 62.5 }])).toBe(false);
  });

  test('drops an entry only when the server refused it', () => {
    expect([400, 409].some(keepsWeightEntry)).toBe(false);
    expect([0, 200, 401, 403, 500, 503].every(keepsWeightEntry)).toBe(true);
  });
});

describe('error wording', () => {
  const failure = (status: number, isNetwork = false, message = '') => ({
    status,
    isNetwork,
    message,
  });

  test('names the missing scope', () => {
    expect(bodyErrorMessage(failure(403), 'load')).toStartWith('This token lacks read:health');
    expect(bodyErrorMessage(failure(403), 'save')).toStartWith('This token lacks write:health');
    expect(
      bodyErrorMessage(failure(403, false, 'missing scope: device binding mismatch'), 'save'),
    ).toBe('This token is bound to another device, so nothing was saved.');
  });

  test('says when a weight may or may not be saved', () => {
    expect(bodyErrorMessage(failure(0, true), 'save')).toContain('may not have been saved');
    expect(bodyErrorMessage(failure(502), 'save')).toContain('may not have been saved');
    expect(bodyErrorMessage(failure(0, true), 'load')).not.toContain('saved');
  });

  test('never repeats the server text', () => {
    for (const status of [0, 200, 400, 401, 403, 404, 418, 500]) {
      expect(bodyErrorMessage(failure(status, false, '62.4'), 'save')).not.toContain('62.4');
    }
  });
});

describe('health API client', () => {
  const realFetch = globalThis.fetch;
  afterEach(() => {
    globalThis.fetch = realFetch;
  });

  const client = () => createApiClient({ baseUrl: 'http://127.0.0.1:8788', token: 'test-token' });

  function stubFetch(status: number, body: unknown): Array<{ url: string; init: RequestInit }> {
    const calls: Array<{ url: string; init: RequestInit }> = [];
    globalThis.fetch = (async (url: string, init: RequestInit) => {
      calls.push({ url, init });
      return new Response(JSON.stringify(body), { status });
    }) as unknown as typeof fetch;
    return calls;
  }

  test('reads the summary', async () => {
    const calls = stubFetch(200, fixture);
    const result = await client().getHealthSummary();
    expect(result.weightHistory).toHaveLength(16);
    expect(calls[0]?.url).toBe('http://127.0.0.1:8788/v1/health/summary');
    expect(calls[0]?.init.method).toBe('GET');
  });

  test('posts the planned entry unchanged', async () => {
    const calls = stubFetch(201, { metric: {} });
    const entry = planWeightEntry(null, 62.4, 0, () => 'abc');
    await client().logWeight(entry);
    expect(calls[0]?.url).toBe('http://127.0.0.1:8788/v1/health/weight');
    expect(calls[0]?.init.method).toBe('POST');
    expect(JSON.parse(String(calls[0]?.init.body))).toEqual(entry);
  });

  test('does not treat an unreadable reply as a save', async () => {
    stubFetch(200, '<html>sign in</html>');
    const entry = planWeightEntry(null, 62.4, 0, () => 'abc');
    await expect(client().logWeight(entry)).rejects.toMatchObject({ status: 200 });
    await expect(client().getHealthSummary()).rejects.toMatchObject({ status: 200 });
  });

  test('surfaces a 403 with its status', async () => {
    stubFetch(403, { error: 'missing scope: read:health' });
    const error = await client()
      .getHealthSummary()
      .catch((caught: unknown) => caught);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(403);
  });
});
