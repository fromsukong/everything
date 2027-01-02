import { describe, expect, test } from 'bun:test';
import { buildBlockSaveMutations } from '../src/lib/layout';
import {
  computeBlockLengthMinutes,
  computeEndFromStartAndLength,
  formatClock24,
  lengthFromStartEndStrings,
  normalizeClock24,
  parseClock24,
  parseLengthFields,
  splitLengthMinutes,
  stepClock24,
  stepLengthMinutes,
} from '../src/lib/time';
import type { PlanBlockOccurrence } from '../src/lib/types';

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

describe('parseClock24 and normalizeClock24', () => {
  test('accepts shorthand and full 24-hour formats', () => {
    expect(parseClock24('930')).toBe(570);
    expect(normalizeClock24('930')).toBe('09:30');
    expect(parseClock24('9:30')).toBe(570);
    expect(normalizeClock24('9:30')).toBe('09:30');
    expect(parseClock24('0930')).toBe(570);
    expect(normalizeClock24('0930')).toBe('09:30');
    expect(parseClock24('14')).toBe(840);
    expect(normalizeClock24('14')).toBe('14:00');
    expect(normalizeClock24('9')).toBe('09:00');
    expect(normalizeClock24('0')).toBe('00:00');
    expect(normalizeClock24('00:05')).toBe('00:05');
    expect(normalizeClock24('2359')).toBe('23:59');
    expect(normalizeClock24(' 08:15 ')).toBe('08:15');
  });

  test('rejects invalid times and AM/PM text', () => {
    const bad = [
      '',
      '   ',
      '24:00',
      '24',
      '2400',
      '25:00',
      '9:60',
      '960',
      '1260',
      '9:5',
      '9:30 am',
      '9:30 PM',
      '14:00pm',
      '-1:00',
      '9.30',
      '12345',
      'noon',
    ];
    for (const input of bad) {
      expect(parseClock24(input)).toBeNull();
      expect(normalizeClock24(input)).toBeNull();
    }
  });

  test('formatClock24 wraps across midnight', () => {
    expect(formatClock24(0)).toBe('00:00');
    expect(formatClock24(1439)).toBe('23:59');
    expect(formatClock24(1440)).toBe('00:00');
    expect(formatClock24(-15)).toBe('23:45');
  });

  test('stepClock24 snaps to 15-minute marks and wraps midnight', () => {
    expect(formatClock24(stepClock24(540, 1))).toBe('09:15');
    expect(formatClock24(stepClock24(540, -1))).toBe('08:45');
    expect(formatClock24(stepClock24(547, 1))).toBe('09:15');
    expect(formatClock24(stepClock24(547, -1))).toBe('09:00');
    expect(formatClock24(stepClock24(0, -1))).toBe('23:45');
    expect(formatClock24(stepClock24(1425, 1))).toBe('00:00');
    expect(formatClock24(stepClock24(1439, 1))).toBe('00:00');
  });
});

describe('length stepping and parsing', () => {
  test('splits and steps length clamped to 15 min .. 24 h', () => {
    expect(splitLengthMinutes(15)).toEqual({ hours: 0, minutes: 15 });
    expect(splitLengthMinutes(90)).toEqual({ hours: 1, minutes: 30 });
    expect(splitLengthMinutes(1440)).toEqual({ hours: 24, minutes: 0 });

    expect(stepLengthMinutes(60, 1)).toBe(75);
    expect(stepLengthMinutes(60, -1)).toBe(45);
    expect(stepLengthMinutes(50, 1)).toBe(60);
    expect(stepLengthMinutes(50, -1)).toBe(45);
    expect(stepLengthMinutes(15, -1)).toBe(15);
    expect(stepLengthMinutes(1440, 1)).toBe(1440);
    expect(stepLengthMinutes(1430, 1)).toBe(1440);
  });

  test('validates hours and minutes fields and allows unchanged legacy length', () => {
    expect(parseLengthFields('1', '30')).toEqual({ ok: true, minutes: 90 });
    expect(parseLengthFields('24', '0')).toEqual({ ok: true, minutes: 1440 });
    expect(parseLengthFields('0', '15')).toEqual({ ok: true, minutes: 15 });
    expect(parseLengthFields('', '45')).toEqual({ ok: true, minutes: 45 });
    expect(parseLengthFields('0', '50')).toEqual({ ok: true, minutes: 50 });

    expect(parseLengthFields('0', '10').ok).toBe(false);
    expect(parseLengthFields('24', '15').ok).toBe(false);
    expect(parseLengthFields('0', '60').ok).toBe(false);
    expect(parseLengthFields('-1', '0').ok).toBe(false);
    expect(parseLengthFields('1.5', '0').ok).toBe(false);

    expect(parseLengthFields('0', '10', 10)).toEqual({ ok: true, minutes: 10 });
    expect(parseLengthFields('0', '12', 10).ok).toBe(false);
  });

  test('computes real duration from ISO timestamps and HH:mm strings', () => {
    expect(
      computeBlockLengthMinutes('2027-01-06T09:00:00+07:00', '2027-01-06T10:30:00+07:00'),
    ).toBe(90);
    expect(
      computeBlockLengthMinutes('2027-01-06T23:00:00+07:00', '2027-01-07T01:30:00+07:00'),
    ).toBe(150);
    expect(
      computeBlockLengthMinutes('2027-01-06T09:00:00+07:00', '2027-01-07T09:00:00+07:00'),
    ).toBe(1440);
    expect(
      computeBlockLengthMinutes('2027-01-06T10:00:00+07:00', '2027-01-06T09:00:00+07:00'),
    ).toBeNull();

    expect(lengthFromStartEndStrings('09:00', '10:30')).toBe(90);
    expect(lengthFromStartEndStrings('22:00', '24:00')).toBe(120);
    expect(lengthFromStartEndStrings('bad', '10:00')).toBe(60);
  });
});

describe('computeEndFromStartAndLength', () => {
  test('formats same-day end hint without date', () => {
    expect(computeEndFromStartAndLength('2027-01-06', '14:00', 90)).toEqual({
      dateKey: '2027-01-06',
      time: '15:30',
      endIso: '2027-01-06T15:30:00+07:00',
      dayOffset: 0,
      label: 'Ends 15:30',
    });
  });

  test('includes next day when ending at or after midnight', () => {
    expect(computeEndFromStartAndLength('2027-01-06', '23:00', 60)).toEqual({
      dateKey: '2027-01-07',
      time: '00:00',
      endIso: '2027-01-07T00:00:00+07:00',
      dayOffset: 1,
      label: 'Ends 00:00 (Jan 7)',
    });
    expect(computeEndFromStartAndLength('2027-01-06', '23:00', 150)).toEqual({
      dateKey: '2027-01-07',
      time: '01:30',
      endIso: '2027-01-07T01:30:00+07:00',
      dayOffset: 1,
      label: 'Ends 01:30 (Jan 7)',
    });
    expect(computeEndFromStartAndLength('2027-01-31', '23:30', 90)).toEqual({
      dateKey: '2027-02-01',
      time: '01:00',
      endIso: '2027-02-01T01:00:00+07:00',
      dayOffset: 1,
      label: 'Ends 01:00 (Feb 1)',
    });
    expect(computeEndFromStartAndLength('2027-01-06', '09:00', 1440)).toEqual({
      dateKey: '2027-01-07',
      time: '09:00',
      endIso: '2027-01-07T09:00:00+07:00',
      dayOffset: 1,
      label: 'Ends 09:00 (Jan 7)',
    });
  });

  test('returns null for invalid inputs', () => {
    expect(computeEndFromStartAndLength('2027-01-06', '25:00', 60)).toBeNull();
    expect(computeEndFromStartAndLength('2027-01-06', '09:00', 0)).toBeNull();
    expect(computeEndFromStartAndLength('2027-01-06', '09:00', 1441)).toBeNull();
    expect(computeEndFromStartAndLength('invalid', '09:00', 60)).toBeNull();
  });
});

describe('overnight and unchanged block mutations', () => {
  test('creates overnight and 24-hour blocks using durationMinutes', () => {
    const overnight = buildBlockSaveMutations(
      null,
      'this',
      {
        title: 'Late deploy',
        taskId: null,
        paraItemId: null,
        date: '2027-01-06',
        startTime: '23:00',
        endTime: '',
        durationMinutes: 150,
        repeat: null,
      },
      () => 'ovr-1',
    );
    expect(overnight).toEqual([
      {
        kind: 'create',
        body: {
          id: 'ovr-1',
          title: 'Late deploy',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-06T23:00:00+07:00',
          endIso: '2027-01-07T01:30:00+07:00',
          repeat: null,
        },
      },
    ]);

    const fullDay = buildBlockSaveMutations(
      null,
      'this',
      {
        title: 'Offsite',
        taskId: null,
        paraItemId: null,
        date: '2027-01-06',
        startTime: '09:00',
        endTime: '',
        durationMinutes: 1440,
        repeat: null,
      },
      () => 'day-1',
    );
    expect(fullDay).toEqual([
      {
        kind: 'create',
        body: {
          id: 'day-1',
          title: 'Offsite',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-06T09:00:00+07:00',
          endIso: '2027-01-07T09:00:00+07:00',
          repeat: null,
        },
      },
    ]);
  });

  test('preserves exact startIso and endIso when saving an existing block unchanged', () => {
    const existing = makeBlock({
      id: 'b-sec',
      title: 'Legacy block',
      startIso: '2027-01-06T09:00:30+07:00',
      endIso: '2027-01-06T09:50:45+07:00',
      seriesStartIso: '2027-01-06T09:00:30+07:00',
    });
    const muts = buildBlockSaveMutations(existing, 'this', {
      title: 'Legacy block',
      taskId: null,
      paraItemId: null,
      date: '2027-01-06',
      startTime: '09:00',
      endTime: '',
      durationMinutes: 50,
      preserveExactBounds: true,
      repeat: null,
    });
    expect(muts).toEqual([
      {
        kind: 'patch',
        id: 'b-sec',
        body: {
          title: 'Legacy block',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-06T09:00:30+07:00',
          endIso: '2027-01-06T09:50:45+07:00',
          repeat: null,
        },
      },
    ]);
  });

  test('preserves seriesStartIso and duration when saving a repeating block unchanged', () => {
    const repeating = makeBlock({
      id: 'rep-ovr',
      title: 'Night check',
      repeat: 'daily',
      date: '2027-01-08',
      startIso: '2027-01-08T23:00:15+07:00',
      endIso: '2027-01-09T01:00:15+07:00',
      seriesStartIso: '2027-01-04T23:00:15+07:00',
    });
    const muts = buildBlockSaveMutations(repeating, 'all', {
      title: 'Night check',
      taskId: null,
      paraItemId: null,
      date: '2027-01-08',
      startTime: '23:00',
      endTime: '',
      durationMinutes: 120,
      preserveExactBounds: true,
      repeat: 'daily',
    });
    expect(muts).toEqual([
      {
        kind: 'patch',
        id: 'rep-ovr',
        body: {
          title: 'Night check',
          taskId: null,
          paraItemId: null,
          startIso: '2027-01-04T23:00:15+07:00',
          endIso: '2027-01-05T01:00:15+07:00',
          repeat: 'daily',
        },
      },
    ]);
  });
});
