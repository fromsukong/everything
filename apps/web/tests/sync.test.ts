import { describe, expect, test } from 'bun:test';
import { createLatestGate, formatSentAt } from '../src/lib/sync';

describe('createLatestGate', () => {
  test('a reply older than what is on screen is dropped', () => {
    const gate = createLatestGate<'events' | 'tasks'>();
    const first = gate.begin();
    const second = gate.begin();
    expect(gate.accept('events', second)).toBe(true);
    expect(gate.accept('events', first)).toBe(false);
    // Each piece of data is ordered on its own.
    expect(gate.accept('tasks', first)).toBe(true);
    expect(gate.accept('tasks', second)).toBe(true);
  });

  test('replies that arrive in order are all used', () => {
    const gate = createLatestGate<'events'>();
    const first = gate.begin();
    const second = gate.begin();
    expect(gate.accept('events', first)).toBe(true);
    expect(gate.accept('events', second)).toBe(true);
  });

  test('invalidate drops everything already sent but not later requests', () => {
    const gate = createLatestGate<'blocks'>();
    const sent = gate.begin();
    gate.invalidate('blocks');
    expect(gate.accept('blocks', sent)).toBe(false);
    expect(gate.accept('blocks', gate.begin())).toBe(true);
  });
});

describe('formatSentAt', () => {
  test('the time alone for today, with the date otherwise', () => {
    expect(formatSentAt('2027-01-02T14:52:10+07:00', '2027-01-02')).toBe('14:52');
    expect(formatSentAt('2027-01-01T23:05:00+07:00', '2027-01-02')).toBe('Jan 1, 23:05');
    expect(formatSentAt('2026-12-31T08:00:00+07:00', '2027-01-02')).toBe('Dec 31, 2026, 08:00');
    // The date is Bangkok's, whatever offset the string carries.
    expect(formatSentAt('2027-01-01T20:00:00Z', '2027-01-02')).toBe('03:00');
  });

  test('nothing when unknown', () => {
    expect(formatSentAt(null, '2027-01-02')).toBeNull();
    expect(formatSentAt('soon', '2027-01-02')).toBeNull();
  });
});
