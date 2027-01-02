import { describe, expect, test } from 'bun:test';
import {
  actualDaysToLoad,
  actualErrorMessage,
  parseTimeline,
  toDaySpans,
} from '../src/lib/actual';

const block = {
  startIso: '2027-01-01T23:30:00+07:00',
  endIso: '2027-01-02T06:30:00+07:00',
  label: 'Sleep',
  category: 'sleep',
  likely: false,
  evidence: ['sleep record'],
};

describe('actual timeline', () => {
  test('parses blocks and drops what is not one', () => {
    const parsed = parseTimeline({
      blocks: [block, { label: 'no times' }, { ...block, category: 'new-kind', evidence: [1, 'a'] }],
    });
    expect(parsed).toHaveLength(2);
    expect(parsed?.[0]).toEqual({ ...block, category: 'sleep' });
    expect(parsed?.[1]?.category).toBe('unknown');
    expect(parsed?.[1]?.evidence).toEqual(['a']);
    expect(parseTimeline({ events: [] })).toBeNull();
    expect(parseTimeline(null)).toBeNull();
  });

  test('places blocks on the Bangkok day and clips them to it', () => {
    const parsed = parseTimeline({ blocks: [block] }) ?? [];
    expect(toDaySpans(parsed, '2027-01-02').map((s) => [s.startMin, s.endMin])).toEqual([[0, 390]]);
    expect(toDaySpans(parsed, '2027-01-01').map((s) => [s.startMin, s.endMin])).toEqual([
      [1410, 1440],
    ]);
    expect(toDaySpans(parsed, '2027-01-03')).toEqual([]);
  });

  test('never asks for a day that has not started', () => {
    expect(actualDaysToLoad(['2027-01-01', '2027-01-02', '2027-01-03'], '2027-01-02')).toEqual([
      '2027-01-01',
      '2027-01-02',
    ]);
  });

  test('names the missing permission on 403', () => {
    expect(actualErrorMessage(403, 'missing scope: read:activity')).toContain('lacks read:activity');
    expect(actualErrorMessage(404, '')).toContain('Update everything-server');
    expect(actualErrorMessage(0, 'Unable to reach server.')).toContain('Unable to reach server.');
  });
});
