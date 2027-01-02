import type {
  BlockDraft,
  BlockEditScope,
  BlockMutation,
  PlanBlockOccurrence,
} from './types';
import {
  addDays,
  formatBkkIso,
  formatBkkIsoFromDateAndTime,
  formatIsoDateKey,
  parseBkkIsoMs,
  parseTimeHHMM,
  minutesToHHMM,
} from './bkk';

export const QUARTER_MIN = 15;
export const DAY_MINUTES = 1440;

export interface PositionedItem<T> {
  item: T;
  startMin: number;
  endMin: number;
  column: number;
  totalColumns: number;
}

export function snapMinutesTo15(minutes: number, mode: 'round' | 'floor' = 'round'): number {
  const fn = mode === 'floor' ? Math.floor : Math.round;
  return fn(minutes / QUARTER_MIN) * QUARTER_MIN;
}

export function clampStartEnd(
  startMin: number,
  endMin: number,
  minDuration = QUARTER_MIN,
): { startMin: number; endMin: number } {
  const safeStart = Math.max(0, Math.min(DAY_MINUTES - minDuration, startMin));
  const safeEnd = Math.max(safeStart + minDuration, Math.min(DAY_MINUTES, endMin));
  return { startMin: safeStart, endMin: safeEnd };
}

/**
 * Computes the snapped 15-minute range for a click-drag create gesture.
 * A click without dragging (same 15-min bucket) defaults to 60 minutes.
 */
export function computeDragCreate(
  anchorMin: number,
  currentMin: number,
): { startMin: number; endMin: number } {
  const a = Math.max(0, Math.min(DAY_MINUTES - QUARTER_MIN, snapMinutesTo15(anchorMin, 'floor')));
  const b = Math.max(0, Math.min(DAY_MINUTES, snapMinutesTo15(currentMin, 'round')));
  if (Math.abs(currentMin - anchorMin) < 8 || a === b) {
    const startMin = Math.max(0, Math.min(DAY_MINUTES - 60, a));
    return { startMin, endMin: startMin + 60 };
  }
  if (currentMin < anchorMin) {
    const low = Math.max(0, snapMinutesTo15(currentMin, 'floor'));
    const high = Math.min(DAY_MINUTES, Math.max(low + QUARTER_MIN, snapMinutesTo15(anchorMin, 'floor') + QUARTER_MIN));
    return clampStartEnd(low, high, QUARTER_MIN);
  }
  const low = a;
  const high = Math.max(a + QUARTER_MIN, b);
  return clampStartEnd(low, high, QUARTER_MIN);
}

/**
 * Computes the target date and snapped 15-minute range while dragging a block to move it.
 */
export function computeDragMove(
  origStartMin: number,
  origDurationMin: number,
  deltaMin: number,
  origDateKey: string,
  dayOffset: number,
): { dateKey: string; startMin: number; endMin: number } {
  const duration = Math.max(QUARTER_MIN, Math.min(DAY_MINUTES, origDurationMin));
  const snappedStart = snapMinutesTo15(origStartMin + deltaMin, 'round');
  const clampedStart = Math.max(0, Math.min(DAY_MINUTES - duration, snappedStart));
  return {
    dateKey: addDays(origDateKey, dayOffset),
    startMin: clampedStart,
    endMin: clampedStart + duration,
  };
}

/**
 * Computes the snapped 15-minute end time while dragging a block's bottom resize handle.
 */
export function computeDragResize(
  startMin: number,
  origEndMin: number,
  deltaMin: number,
): number {
  const snappedEnd = snapMinutesTo15(origEndMin + deltaMin, 'round');
  return Math.max(startMin + QUARTER_MIN, Math.min(DAY_MINUTES, snappedEnd));
}

/**
 * Splits overlapping timeline items into side-by-side columns using greedy interval packing
 * within each connected overlap cluster. Touching items (`next.start === prev.end`) do not overlap.
 */
export function layoutOverlappingItems<T>(
  items: readonly T[],
  startOf: (item: T) => number,
  endOf: (item: T) => number,
): PositionedItem<T>[] {
  if (items.length === 0) return [];

  const valid = items
    .map((item) => ({ item, start: startOf(item), end: endOf(item) }))
    .filter((e) => e.end > e.start)
    .sort((a, b) => a.start - b.start || (b.end - b.start) - (a.end - a.start));

  if (valid.length === 0) return [];

  const results: PositionedItem<T>[] = [];
  let cluster: typeof valid = [];
  let clusterEnd = -Infinity;

  const flush = (): void => {
    if (cluster.length === 0) return;
    const columnEnds: number[] = [];
    const assignments: Array<{ entry: (typeof valid)[number]; col: number }> = [];
    for (const entry of cluster) {
      const freeCol = columnEnds.findIndex((end) => end <= entry.start);
      let col: number;
      if (freeCol >= 0) {
        columnEnds[freeCol] = entry.end;
        col = freeCol;
      } else {
        col = columnEnds.length;
        columnEnds.push(entry.end);
      }
      assignments.push({ entry, col });
    }
    const totalColumns = Math.max(1, columnEnds.length);
    for (const { entry, col } of assignments) {
      results.push({
        item: entry.item,
        startMin: entry.start,
        endMin: entry.end,
        column: col,
        totalColumns,
      });
    }
    cluster = [];
    clusterEnd = -Infinity;
  };

  for (const entry of valid) {
    if (cluster.length > 0 && entry.start >= clusterEnd) {
      flush();
    }
    cluster.push(entry);
    if (entry.end > clusterEnd) {
      clusterEnd = entry.end;
    }
  }
  flush();
  return results;
}

function generateId(): string {
  if (typeof globalThis.crypto !== 'undefined' && typeof globalThis.crypto.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  return `blk-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

function buildEndIso(dateKey: string, startMin: number, endMin: number): string | null {
  const effectiveEnd = endMin > startMin ? endMin : startMin + 60;
  if (effectiveEnd >= DAY_MINUTES) {
    const nextDate = addDays(dateKey, Math.floor(effectiveEnd / DAY_MINUTES));
    return formatBkkIsoFromDateAndTime(nextDate, minutesToHHMM(effectiveEnd % DAY_MINUTES));
  }
  return formatBkkIsoFromDateAndTime(dateKey, minutesToHHMM(effectiveEnd));
}

function resolveExactBounds(
  existing: PlanBlockOccurrence,
  anchor: 'occurrence' | 'series',
): { startIso: string; endIso: string } | null {
  if (anchor === 'occurrence') {
    return { startIso: existing.startIso, endIso: existing.endIso };
  }
  const occStartMs = parseBkkIsoMs(existing.startIso);
  const occEndMs = parseBkkIsoMs(existing.endIso);
  const seriesStartMs = existing.seriesStartIso ? parseBkkIsoMs(existing.seriesStartIso) : occStartMs;
  if (occStartMs === null || occEndMs === null || seriesStartMs === null || occEndMs <= occStartMs) {
    return null;
  }
  const durationMs = occEndMs - occStartMs;
  return {
    startIso: existing.seriesStartIso || existing.startIso,
    endIso: formatBkkIso(seriesStartMs + durationMs),
  };
}

/**
 * Builds the exact ordered API mutations for creating or editing a block:
 * - New block -> [create]
 * - Non-repeating edit -> [patch]
 * - Repeating + 'this' -> [create one-off with new id, skip that date]
 * - Repeating + 'all' -> [patch with start = seriesStartIso date (or clicked date when repeat rule changes) + chosen time]
 */
export function buildBlockSaveMutations(
  existing: PlanBlockOccurrence | null,
  scope: BlockEditScope,
  draft: BlockDraft,
  newId: () => string = generateId,
): BlockMutation[] {
  const title = draft.title.trim().slice(0, 200);
  if (!title) return [];

  const startMin = parseTimeHHMM(draft.startTime);
  const hasDuration =
    draft.durationMinutes !== undefined &&
    Number.isFinite(draft.durationMinutes) &&
    draft.durationMinutes > 0;
  const rawEndMin = hasDuration ? null : parseTimeHHMM(draft.endTime);
  if (startMin === null || (!hasDuration && rawEndMin === null)) return [];
  const endMin = hasDuration
    ? startMin + Math.round(draft.durationMinutes ?? 60)
    : rawEndMin !== null && rawEndMin > startMin
      ? rawEndMin
      : startMin + QUARTER_MIN;

  const taskId = draft.taskId && draft.taskId.trim().length > 0 ? draft.taskId.trim() : null;
  const paraItemId =
    draft.paraItemId && draft.paraItemId.trim().length > 0 ? draft.paraItemId.trim() : null;
  const repeat = draft.repeat ?? null;

  const buildBounds = (anchorDate: string): { startIso: string; endIso: string } | null => {
    const startIso = formatBkkIsoFromDateAndTime(anchorDate, minutesToHHMM(startMin));
    const endIso = buildEndIso(anchorDate, startMin, endMin);
    if (!startIso || !endIso) return null;
    return { startIso, endIso };
  };

  if (!existing) {
    const bounds = buildBounds(draft.date);
    if (!bounds) return [];
    return [
      {
        kind: 'create',
        body: {
          id: newId(),
          title,
          taskId,
          paraItemId,
          startIso: bounds.startIso,
          endIso: bounds.endIso,
          repeat,
        },
      },
    ];
  }

  const isRepeating = existing.repeat !== null;
  if (!isRepeating) {
    const bounds =
      (draft.preserveExactBounds ? resolveExactBounds(existing, 'occurrence') : null) ??
      buildBounds(draft.date);
    if (!bounds) return [];
    return [
      {
        kind: 'patch',
        id: existing.id,
        body: {
          title,
          taskId,
          paraItemId,
          startIso: bounds.startIso,
          endIso: bounds.endIso,
          repeat,
        },
      },
    ];
  }

  if (scope === 'this') {
    const bounds =
      (draft.preserveExactBounds ? resolveExactBounds(existing, 'occurrence') : null) ??
      buildBounds(draft.date);
    if (!bounds) return [];
    const occDate = existing.date.slice(0, 10);
    return [
      {
        kind: 'create',
        body: {
          id: newId(),
          title,
          taskId,
          paraItemId,
          startIso: bounds.startIso,
          endIso: bounds.endIso,
          repeat: null,
        },
      },
      { kind: 'skip', id: existing.id, date: occDate },
    ];
  }

  const ruleChanged = repeat !== existing.repeat;
  const anchorDate = ruleChanged
    ? existing.date.slice(0, 10)
    : existing.seriesStartIso
      ? formatIsoDateKey(existing.seriesStartIso)
      : existing.date.slice(0, 10);
  const bounds =
    (draft.preserveExactBounds
      ? resolveExactBounds(existing, ruleChanged ? 'occurrence' : 'series')
      : null) ?? buildBounds(anchorDate);
  if (!bounds) return [];

  return [
    {
      kind: 'patch',
      id: existing.id,
      body: {
        title,
        taskId,
        paraItemId,
        startIso: bounds.startIso,
        endIso: bounds.endIso,
        repeat,
      },
    },
  ];
}

export function buildBlockRemoveMutations(
  existing: PlanBlockOccurrence,
  scope: BlockEditScope,
): BlockMutation[] {
  if (existing.repeat !== null && scope === 'this') {
    return [{ kind: 'skip', id: existing.id, date: existing.date.slice(0, 10) }];
  }
  return [{ kind: 'remove', id: existing.id }];
}
