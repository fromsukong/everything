// Planning for weight writes and error wording.
// Messages are fixed text: they never include a weight or a server string.

import type { WeightEntry } from './body';

/** The device name the server records for weights logged here. */
export const DESKTOP_DEVICE_ID = 'desktop';

export interface WeightLogBody {
  deviceId: string;
  /** Client-generated; the server updates the same entry when it is sent again. */
  externalId: string;
  valueNum: number;
  unit: 'kg';
  /** Fixed when first sent, so a retry records the time the weight was entered. */
  measuredAt: string;
  source: 'manual';
}

/**
 * The request for a typed weight. While it is unknown whether `pending` reached the server,
 * the same weight is sent again unchanged, so it cannot be saved twice.
 */
export function planWeightEntry(
  pending: WeightLogBody | null,
  valueKg: number,
  nowMs: number,
  newId: () => string,
): WeightLogBody {
  if (pending && pending.valueNum === valueKg) return pending;
  return {
    deviceId: DESKTOP_DEVICE_ID,
    externalId: `manual:${newId()}`,
    valueNum: valueKg,
    unit: 'kg',
    measuredAt: new Date(nowMs).toISOString(),
    source: 'manual',
  };
}

/** Whether the server already lists this entry, for a save whose reply was lost. */
export function isWeightSaved(entry: WeightLogBody, history: readonly WeightEntry[]): boolean {
  const measuredMs = Date.parse(entry.measuredAt);
  return history.some(
    (row) =>
      row.deviceId === entry.deviceId &&
      row.valueNum === entry.valueNum &&
      Date.parse(row.measuredAt) === measuredMs,
  );
}

/** False when the server refused the entry itself, so the next try needs a new id and time. */
export function keepsWeightEntry(status: number): boolean {
  return status !== 400 && status !== 409;
}

export interface BodyFailure {
  status: number;
  isNetwork: boolean;
  /** Only inspected to pick a message, never shown. */
  message: string;
}

export function bodyErrorMessage(failure: BodyFailure | null, action: 'load' | 'save'): string {
  const saving = action === 'save';
  if (!failure) return 'Something went wrong. Please try again.';
  if (failure.isNetwork) {
    return saving
      ? "Couldn't reach the server, so the weight may not have been saved. Press Log to try again."
      : "Couldn't reach the server. Check your connection and try again.";
  }
  switch (failure.status) {
    case 200:
      return 'The server sent a reply this app could not read.';
    case 400:
      return "The server did not accept that weight. Check this computer's clock and try again.";
    case 401:
      return 'The server rejected this token. Check the server settings.';
    case 403:
      if (!saving) {
        return 'This token lacks read:health, so sleep and weight cannot be shown. On the server run everything-server grant-scope <token-name> read:health.';
      }
      return failure.message.includes('device binding')
        ? 'This token is bound to another device, so nothing was saved.'
        : 'This token lacks write:health, so nothing was saved. On the server run everything-server grant-scope <token-name> write:health.';
    case 404:
      return 'This server has no health API. Update everything-server.';
    default:
      if (failure.status >= 500) {
        return saving
          ? 'The server had a problem, so the weight may not have been saved. Try again in a moment.'
          : 'The server had a problem. Try again in a moment.';
      }
      return failure.status > 0
        ? `Request failed (HTTP ${failure.status}).`
        : 'Server URL is not allowed. Check the server settings.';
  }
}
