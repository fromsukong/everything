/** The "Actual" lane: what `GET /v1/activity/timeline` says happened on a day. */
import { dayBoundsBkkMs, parseBkkIsoMs } from './bkk';

export const ACTUAL_CATEGORIES = [
  'sleep',
  'social',
  'video',
  'chat',
  'work',
  'browser',
  'maps',
  'other',
  'computer',
  'travel',
  'planned',
  'unknown',
] as const;

export type ActualCategory = (typeof ACTUAL_CATEGORIES)[number];

export const ACTUAL_CATEGORY_NAMES: Record<ActualCategory, string> = {
  sleep: 'Sleep',
  social: 'Social',
  video: 'Video',
  chat: 'Chat',
  work: 'Work apps',
  browser: 'Browsing',
  maps: 'Maps',
  other: 'Phone app',
  computer: 'Computer',
  travel: 'Travel',
  planned: 'From the plan',
  unknown: 'Unknown',
};

export interface ActualBlock {
  startIso: string;
  endIso: string;
  label: string;
  category: ActualCategory;
  /** Rests on the plan and not on something observed. */
  likely: boolean;
  evidence: string[];
}

export interface ActualSpan extends ActualBlock {
  startMin: number;
  endMin: number;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function parseBlock(raw: unknown): ActualBlock | null {
  if (
    !isRecord(raw) ||
    typeof raw.startIso !== 'string' ||
    typeof raw.endIso !== 'string' ||
    typeof raw.label !== 'string'
  ) {
    return null;
  }
  const category = ACTUAL_CATEGORIES.find((c) => c === raw.category) ?? 'unknown';
  return {
    startIso: raw.startIso,
    endIso: raw.endIso,
    label: raw.label,
    category,
    likely: raw.likely === true,
    evidence: Array.isArray(raw.evidence)
      ? raw.evidence.filter((line): line is string => typeof line === 'string')
      : [],
  };
}

/** `null` when the payload is not a timeline at all. */
export function parseTimeline(payload: unknown): ActualBlock[] | null {
  if (!isRecord(payload) || !Array.isArray(payload.blocks)) return null;
  return payload.blocks.map(parseBlock).filter((b): b is ActualBlock => b !== null);
}

/** Places blocks on one Bangkok day as minutes from midnight. */
export function toDaySpans(blocks: readonly ActualBlock[], dateKey: string): ActualSpan[] {
  const { startMs, endMs } = dayBoundsBkkMs(dateKey);
  return blocks.flatMap((block) => {
    const from = parseBkkIsoMs(block.startIso);
    const to = parseBkkIsoMs(block.endIso);
    if (from === null || to === null) return [];
    const startMin = (Math.max(from, startMs) - startMs) / 60_000;
    const endMin = (Math.min(to, endMs) - startMs) / 60_000;
    return endMin > startMin ? [{ ...block, startMin, endMin }] : [];
  });
}

/** Only today and earlier: nothing has actually happened later. */
export function actualDaysToLoad(days: readonly string[], todayKey: string): string[] {
  return days.filter((day) => day <= todayKey);
}

export function actualErrorMessage(status: number, message: string): string {
  if (status === 403) {
    return 'Actual is unavailable: your token lacks read:activity permission.';
  }
  if (status === 404) {
    return 'Actual is unavailable: this server has no timeline yet. Update everything-server.';
  }
  return `Actual could not be loaded. ${message}`;
}
