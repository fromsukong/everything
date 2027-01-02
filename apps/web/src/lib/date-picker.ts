import { parseDateKey } from './bkk';

const MONTH_SHORT = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
] as const;

export const DEFAULT_TIME_STEP_MINUTES = 5;

function pad2(n: number): string {
  return String(Math.floor(Math.abs(n))).padStart(2, '0');
}

/**
 * Formats an ISO date key (`YYYY-MM-DD`) as `"31 Mar 2027"`.
 * Returns `''` for empty strings and passes unparseable non-empty strings through unchanged.
 */
export function formatDisplayDate(dateKey: string): string {
  const trimmed = dateKey.trim();
  if (!trimmed) return '';
  const parts = parseDateKey(trimmed.slice(0, 10));
  if (!parts) return trimmed;
  const month = MONTH_SHORT[parts.month - 1];
  if (!month) return trimmed;
  return `${parts.day} ${month} ${parts.year}`;
}

export interface RectLike {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

/**
 * Computes fixed coordinates for a date-picker popover so it never renders outside the viewport.
 * Prefers opening below the trigger, flips above when there is not enough room below,
 * and clamps both axes to `[margin, viewport - size - margin]`.
 */
export function clampPopoverPosition(
  trigger: RectLike,
  popWidth: number,
  popHeight: number,
  viewportWidth: number,
  viewportHeight: number,
  margin = 8,
  gap = 4,
): { left: number; top: number } {
  const maxLeft = Math.max(margin, viewportWidth - popWidth - margin);
  const left = Math.max(margin, Math.min(maxLeft, trigger.left));

  const spaceBelow = viewportHeight - trigger.bottom - gap - margin;
  const spaceAbove = trigger.top - gap - margin;
  let top: number;
  if (spaceBelow >= popHeight) {
    top = trigger.bottom + gap;
  } else if (spaceAbove >= popHeight) {
    top = trigger.top - gap - popHeight;
  } else if (spaceBelow >= spaceAbove) {
    top = viewportHeight - popHeight - margin;
  } else {
    top = margin;
  }
  const maxTop = Math.max(margin, viewportHeight - popHeight - margin);
  return {
    left: Math.round(left),
    top: Math.round(Math.max(margin, Math.min(maxTop, top))),
  };
}

/** Builds sorted integer options from `min` to `max` (inclusive) with `step`, keeping `current` if off-step. */
export function buildSteppedOptions(
  min: number,
  max: number,
  step: number,
  current?: number | null,
): number[] {
  const values = new Set<number>();
  for (let v = min; v <= max; v += step) {
    values.add(v);
  }
  if (
    current !== undefined &&
    current !== null &&
    Number.isInteger(current) &&
    current >= 0
  ) {
    values.add(current);
  }
  return Array.from(values).sort((a, b) => a - b);
}

/** Returns 24-hour options (`0..23`), formatted as `"00"`..`"23"`. */
export function hourOptions24(): Array<{ value: number; label: string }> {
  const out: Array<{ value: number; label: string }> = [];
  for (let h = 0; h <= 23; h += 1) {
    out.push({ value: h, label: pad2(h) });
  }
  return out;
}

/** Returns minute options (`00..55` by `step`), preserving any off-step `current` in `0..59`. */
export function minuteOptions24(
  currentMinute?: number | null,
  step = DEFAULT_TIME_STEP_MINUTES,
): Array<{ value: number; label: string }> {
  const safeCurrent =
    currentMinute !== undefined &&
    currentMinute !== null &&
    Number.isInteger(currentMinute) &&
    currentMinute >= 0 &&
    currentMinute <= 59
      ? currentMinute
      : null;
  return buildSteppedOptions(0, 55, step, safeCurrent).map((m) => ({
    value: m,
    label: pad2(m),
  }));
}

/** Returns duration hour options (`0..maxHours`), keeping an existing `currentHour` if higher. */
export function lengthHourOptions(
  currentHour?: number | null,
  maxHours = 24,
): number[] {
  const safeCurrent =
    currentHour !== undefined &&
    currentHour !== null &&
    Number.isInteger(currentHour) &&
    currentHour >= 0
      ? currentHour
      : null;
  return buildSteppedOptions(0, maxHours, 1, safeCurrent);
}

/** Returns duration minute options (`00..55` by `step`), keeping any off-step `currentMinute` in `0..59`. */
export function lengthMinuteOptions(
  currentMinute?: number | null,
  step = DEFAULT_TIME_STEP_MINUTES,
): Array<{ value: number; label: string }> {
  return minuteOptions24(currentMinute, step);
}

/** Formats a two-digit number for dropdown labels. */
export function formatTwoDigits(n: number): string {
  return pad2(n);
}
