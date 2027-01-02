// Contacts and owe types, strict parsing, exact satang math and fixed error wording.
// Nothing here ever logs names, notes, or amounts.

import { formatIsoClockHHMM, formatIsoDateKey } from './bkk';
import { formatBaht, formatDayMonth } from './money';
import type { MoneyFailure } from './money-actions';

export type OweKind = 'they_owe' | 'i_owe' | 'they_paid' | 'i_paid';

export interface Contact {
  id: string;
  name: string;
  note: string | null;
  balanceSatang: number;
}

export interface MoneyOwe {
  id: string;
  contactId: string;
  kind: OweKind;
  amountSatang: number;
  txId: string | null;
  occurredOn: string;
  note: string | null;
  space: string | null;
}

export interface TxOwe {
  id: string;
  contactId: string;
  contactName: string;
  kind: OweKind;
  amountSatang: number;
}

export interface PutContactBody {
  name: string;
  note?: string | null;
}

export interface PutOweBody {
  contactId: string;
  kind: OweKind;
  amountSatang: number;
  txId?: string | null;
  occurredOn: string;
  note?: string | null;
  space?: string | null;
}

const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isSatang(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value);
}

function isOptionalString(value: unknown): value is string | null | undefined {
  return value === null || value === undefined || typeof value === 'string';
}

export function isOweKind(value: unknown): value is OweKind {
  return value === 'they_owe' || value === 'i_owe' || value === 'they_paid' || value === 'i_paid';
}

export function parseContact(raw: unknown): Contact | null {
  if (!isRecord(raw)) return null;
  const { id, name, note, balanceSatang } = raw;
  if (
    typeof id !== 'string' ||
    typeof name !== 'string' ||
    !isOptionalString(note) ||
    !isSatang(balanceSatang)
  ) {
    return null;
  }
  return {
    id,
    name,
    note: note?.trim() ? note.trim() : null,
    balanceSatang,
  };
}

export function parseContactsResponse(raw: unknown): Contact[] | null {
  if (!isRecord(raw) || !Array.isArray(raw.contacts)) return null;
  const out: Contact[] = [];
  for (const item of raw.contacts) {
    const parsed = parseContact(item);
    if (!parsed) return null;
    out.push(parsed);
  }
  return out;
}

export function parseOwe(raw: unknown): MoneyOwe | null {
  if (!isRecord(raw)) return null;
  const { id, contactId, kind, amountSatang, txId, occurredOn, note, space } = raw;
  if (
    typeof id !== 'string' ||
    typeof contactId !== 'string' ||
    !isOweKind(kind) ||
    !isSatang(amountSatang) ||
    amountSatang <= 0 ||
    !isOptionalString(txId) ||
    typeof occurredOn !== 'string' ||
    !DATE_RE.test(occurredOn) ||
    !isOptionalString(note) ||
    !isOptionalString(space)
  ) {
    return null;
  }
  return {
    id,
    contactId,
    kind,
    amountSatang,
    txId: txId ?? null,
    occurredOn,
    note: note?.trim() ? note.trim() : null,
    space: space ?? null,
  };
}

export function parseOwesResponse(raw: unknown): MoneyOwe[] | null {
  if (!isRecord(raw) || !Array.isArray(raw.owes)) return null;
  const out: MoneyOwe[] = [];
  for (const item of raw.owes) {
    const parsed = parseOwe(item);
    if (!parsed) return null;
    out.push(parsed);
  }
  return out;
}

export function parseTxOwe(raw: unknown): TxOwe | null {
  if (!isRecord(raw)) return null;
  const { id, contactId, contactName, kind, amountSatang } = raw;
  if (
    typeof id !== 'string' ||
    typeof contactId !== 'string' ||
    typeof contactName !== 'string' ||
    !isOweKind(kind) ||
    !isSatang(amountSatang) ||
    amountSatang <= 0
  ) {
    return null;
  }
  return { id, contactId, contactName, kind, amountSatang };
}

export function contactBalanceLabel(balanceSatang: number): string {
  if (balanceSatang > 0) return `owes you ${formatBaht(balanceSatang)}`;
  if (balanceSatang < 0) return `you owe ${formatBaht(Math.abs(balanceSatang))}`;
  return 'Settled';
}

export function oweKindLabel(kind: OweKind): string {
  switch (kind) {
    case 'they_owe':
      return 'They owe';
    case 'i_owe':
      return 'They paid for me';
    case 'they_paid':
      return 'They paid back';
    case 'i_paid':
      return 'I paid back';
  }
}

/** Integer satang share for Half (2) or Third (3). Never uses floating point amounts. */
export function splitShareSatang(absTxSatang: number, divisor: 2 | 3): number {
  if (absTxSatang <= 0) return 0;
  return Math.floor(absTxSatang / divisor);
}

/** Default repayment on incoming money: min(transaction, what they owe). */
export function defaultRepaymentSatang(txAmountSatang: number, contactBalanceSatang: number): number {
  if (txAmountSatang <= 0) return 0;
  return contactBalanceSatang > 0 ? Math.min(txAmountSatang, contactBalanceSatang) : txAmountSatang;
}

/** `5 Jan, 14:30` in Asia/Bangkok 24-hour style. */
export function formatTxDayTime(occurredAt: string): string {
  const day = formatDayMonth(formatIsoDateKey(occurredAt));
  return `${day}, ${formatIsoClockHHMM(occurredAt)}`;
}

export function oweErrorMessage(
  failure: MoneyFailure | null,
  action: 'load' | 'save' | 'delete',
): string {
  if (!failure) return 'Something went wrong. Please try again.';
  if (failure.isNetwork) {
    return action === 'load'
      ? "Couldn't reach the server. Check your connection and try again."
      : "Couldn't reach the server, so the change may not have been saved.";
  }
  switch (failure.status) {
    case 200:
      return 'The server sent a reply this app could not read.';
    case 400:
      return 'The server did not accept that entry. Check the amount and try again.';
    case 401:
      return 'The server rejected this token. Check Settings.';
    case 403:
      return action === 'load'
        ? 'This token lacks read:money, so contacts cannot be shown.'
        : 'This token lacks write:money, so nothing was changed.';
    case 404:
      return action === 'load'
        ? 'This server has no contacts API. Update everything-server.'
        : 'That record is no longer on the server.';
    case 409:
      return 'Settle this contact balance to ฿0 before removing them.';
    default:
      if (failure.status >= 500) return 'The server had a problem. Try again in a moment.';
      return failure.status > 0
        ? `Request failed (HTTP ${failure.status}).`
        : 'Server URL is not allowed. Check Settings.';
  }
}
