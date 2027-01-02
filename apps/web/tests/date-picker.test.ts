import { describe, expect, test } from 'bun:test';
import {
  buildSteppedOptions,
  clampPopoverPosition,
  formatDisplayDate,
  hourOptions24,
  lengthHourOptions,
  lengthMinuteOptions,
  minuteOptions24,
} from '../src/lib/date-picker';

describe('formatDisplayDate', () => {
  test('formats ISO dates as day short-month year', () => {
    expect(formatDisplayDate('2027-03-31')).toBe('31 Mar 2027');
    expect(formatDisplayDate('2027-01-02')).toBe('2 Jan 2027');
    expect(formatDisplayDate('2026-12-25T10:30:00+07:00')).toBe('25 Dec 2026');
  });

  test('handles empty and invalid inputs cleanly', () => {
    expect(formatDisplayDate('')).toBe('');
    expect(formatDisplayDate('   ')).toBe('');
    expect(formatDisplayDate('not-a-date')).toBe('not-a-date');
  });
});

describe('clampPopoverPosition', () => {
  test('opens below trigger when there is room', () => {
    const pos = clampPopoverPosition(
      { left: 100, top: 80, right: 240, bottom: 112 },
      268,
      300,
      1280,
      800,
    );
    expect(pos).toEqual({ left: 100, top: 116 });
  });

  test('flips above trigger when near bottom edge', () => {
    const pos = clampPopoverPosition(
      { left: 100, top: 600, right: 240, bottom: 632 },
      268,
      300,
      1280,
      700,
    );
    expect(pos).toEqual({ left: 100, top: 296 });
  });

  test('clamps horizontally inside right and left edges', () => {
    const rightEdge = clampPopoverPosition(
      { left: 1180, top: 100, right: 1270, bottom: 132 },
      268,
      300,
      1280,
      800,
    );
    expect(rightEdge.left).toBe(1280 - 268 - 8);

    const leftEdge = clampPopoverPosition(
      { left: -40, top: 100, right: 80, bottom: 132 },
      268,
      300,
      1280,
      800,
    );
    expect(leftEdge.left).toBe(8);
  });

  test('never places popover outside tiny viewports', () => {
    const pos = clampPopoverPosition(
      { left: 20, top: 150, right: 160, bottom: 182 },
      268,
      300,
      320,
      340,
    );
    expect(pos.left).toBeGreaterThanOrEqual(8);
    expect(pos.left + 268).toBeLessThanOrEqual(320 - 8);
    expect(pos.top).toBeGreaterThanOrEqual(8);
    expect(pos.top + 300).toBeLessThanOrEqual(340 - 8);
  });
});

describe('time and length dropdown options', () => {
  test('builds 24-hour options 00..23', () => {
    const hours = hourOptions24();
    expect(hours.length).toBe(24);
    expect(hours[0]).toEqual({ value: 0, label: '00' });
    expect(hours[23]).toEqual({ value: 23, label: '23' });
  });

  test('builds 5-minute steps and keeps off-step minutes without rounding', () => {
    const stepped = minuteOptions24(15, 5);
    expect(stepped.length).toBe(12);
    expect(stepped.map((o) => o.label)).toEqual([
      '00', '05', '10', '15', '20', '25', '30', '35', '40', '45', '50', '55',
    ]);

    const offStep = minuteOptions24(17, 5);
    expect(offStep.length).toBe(13);
    expect(offStep.find((o) => o.value === 17)).toEqual({ value: 17, label: '17' });
    expect(offStep[3]).toEqual({ value: 15, label: '15' });
    expect(offStep[4]).toEqual({ value: 17, label: '17' });
    expect(offStep[5]).toEqual({ value: 20, label: '20' });
  });

  test('builds length hour and minute options preserving unusual values', () => {
    expect(lengthHourOptions(2, 24)).toEqual(Array.from({ length: 25 }, (_, i) => i));
    expect(lengthHourOptions(26, 24).includes(26)).toBe(true);
    expect(lengthMinuteOptions(7, 5).map((o) => o.value)).toEqual([
      0, 5, 7, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55,
    ]);
    expect(buildSteppedOptions(0, 55, 5, null).length).toBe(12);
  });
});
