// Money types, strict response parsing and display formatting.
// Shapes mirror `MoneyMonthView` (crates/domain/src/money_ledger_types.rs).
// All amounts are integer satang; nothing here ever logs.

import { addMonths, formatIsoDateKey, formatMonthTitle, nowBkkDateKey, parseDateKey } from './bkk';
import { type TxOwe, parseTxOwe } from './money-owe';
import type { SpaceSelection } from './types';

export type MoneyTreatment = 'spend' | 'debt' | 'not_spending' | 'income';
/** The treatments the server accepts from a user. `income` is only ever derived. */
export type MoneyUserTreatment = Exclude<MoneyTreatment, 'income'>;

export interface MoneyTx {
  id: string;
  occurredAt: string;
  amountSatang: number;
  myAmountSatang: number;
  name: string;
  note: string | null;
  treatment: MoneyTreatment;
  space: string;
  provisional: boolean;
  owes: TxOwe[];
}

export interface MoneyPayee {
  name: string;
  count: number;
  spentSatang: number;
}

export interface MoneyHistoryPoint {
  month: string;
  spentSatang: number;
}

export interface MoneyMonth {
  month: string;
  space: string;
  budgetSatang: number | null;
  spentSatang: number;
  leftSatang: number | null;
  incomeSatang: number;
  debtPaidSatang: number;
  ownTransferSatang: number;
  provisionalSatang: number;
  owedToMeSatang: number;
  iOweSatang: number;
  statementThrough: string | null;
  history: MoneyHistoryPoint[];
  payees: MoneyPayee[];
  transactions: MoneyTx[];
}

const MONTH_KEY_RE = /^(\d{4})-(0[1-9]|1[0-2])$/;
/** The server accepts years 2000..=2100. */
const FIRST_MONTH = '2000-01';
const LAST_MONTH = '2100-12';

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

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isSatang(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value);
}

function isOptionalSatang(value: unknown): value is number | null | undefined {
  return value === null || value === undefined || isSatang(value);
}

function isOptionalString(value: unknown): value is string | null | undefined {
  return value === null || value === undefined || typeof value === 'string';
}

function isTreatment(value: unknown): value is MoneyTreatment {
  return value === 'spend' || value === 'debt' || value === 'not_spending' || value === 'income';
}

/** Returns null if any entry is invalid, so a total is never shown beside a partial list. */
function parseList<T>(raw: unknown, parse: (item: unknown) => T | null): T[] | null {
  if (!Array.isArray(raw)) return null;
  const out: T[] = [];
  for (const item of raw) {
    const parsed = parse(item);
    if (parsed === null) return null;
    out.push(parsed);
  }
  return out;
}

function parseTx(raw: unknown): MoneyTx | null {
  if (!isRecord(raw)) return null;
  const { id, occurredAt, amountSatang, myAmountSatang, name, note, treatment, space, provisional } =
    raw;
  const owes = raw.owes === undefined ? [] : parseList(raw.owes, parseTxOwe);
  if (
    typeof id !== 'string' ||
    typeof occurredAt !== 'string' ||
    !isSatang(amountSatang) ||
    (myAmountSatang !== undefined && !isSatang(myAmountSatang)) ||
    typeof name !== 'string' ||
    !isOptionalString(note) ||
    !isTreatment(treatment) ||
    typeof space !== 'string' ||
    typeof provisional !== 'boolean' ||
    owes === null
  ) {
    return null;
  }
  return {
    id,
    occurredAt,
    amountSatang,
    myAmountSatang: myAmountSatang ?? amountSatang,
    name,
    note: note?.trim() ? note.trim() : null,
    treatment,
    space,
    provisional,
    owes,
  };
}

function parsePayee(raw: unknown): MoneyPayee | null {
  if (!isRecord(raw)) return null;
  const { name, count, spentSatang } = raw;
  if (typeof name !== 'string' || !isSatang(count) || !isSatang(spentSatang)) return null;
  return { name, count, spentSatang };
}

function parseHistoryPoint(raw: unknown): MoneyHistoryPoint | null {
  if (!isRecord(raw)) return null;
  const { month, spentSatang } = raw;
  if (typeof month !== 'string' || !MONTH_KEY_RE.test(month) || !isSatang(spentSatang)) return null;
  return { month, spentSatang };
}

/** Parses `GET /v1/money/month`. Returns null when the payload is not the expected shape. */
export function parseMoneyMonth(raw: unknown): MoneyMonth | null {
  if (!isRecord(raw)) return null;
  const {
    month,
    space,
    budgetSatang,
    spentSatang,
    leftSatang,
    incomeSatang,
    debtPaidSatang,
    ownTransferSatang,
    provisionalSatang,
    owedToMeSatang,
    iOweSatang,
    statementThrough,
  } = raw;
  const history = parseList(raw.history, parseHistoryPoint);
  const payees = parseList(raw.payees, parsePayee);
  const transactions = parseList(raw.transactions, parseTx);
  if (
    typeof month !== 'string' ||
    !MONTH_KEY_RE.test(month) ||
    typeof space !== 'string' ||
    !isOptionalSatang(budgetSatang) ||
    !isSatang(spentSatang) ||
    !isOptionalSatang(leftSatang) ||
    !isSatang(incomeSatang) ||
    !isSatang(debtPaidSatang) ||
    !isSatang(ownTransferSatang) ||
    !isSatang(provisionalSatang) ||
    (owedToMeSatang !== undefined && !isSatang(owedToMeSatang)) ||
    (iOweSatang !== undefined && !isSatang(iOweSatang)) ||
    !isOptionalString(statementThrough) ||
    history === null ||
    payees === null ||
    transactions === null
  ) {
    return null;
  }
  return {
    month,
    space,
    budgetSatang: budgetSatang ?? null,
    spentSatang,
    leftSatang: leftSatang ?? null,
    incomeSatang,
    debtPaidSatang,
    ownTransferSatang,
    provisionalSatang,
    owedToMeSatang: owedToMeSatang ?? 0,
    iOweSatang: iOweSatang ?? 0,
    statementThrough: statementThrough ?? null,
    history,
    payees,
    transactions,
  };
}

/** `฿1,234` or `฿1,234.50`, using integer arithmetic only. */
export function formatBaht(satang: number, showPlus = false): string {
  const magnitude = Math.abs(satang);
  const remainder = magnitude % 100;
  const baht = String((magnitude - remainder) / 100).replace(/\B(?=(\d{3})+$)/g, ',');
  const number = remainder === 0 ? baht : `${baht}.${String(remainder).padStart(2, '0')}`;
  const sign = satang < 0 ? '-' : showPlus && satang > 0 ? '+' : '';
  return `${sign}\u0E3F${number}`;
}

export function currentMonthKey(nowMs = Date.now()): string {
  return nowBkkDateKey(nowMs).slice(0, 7);
}

export function shiftMonthKey(monthKey: string, delta: number): string {
  if (!MONTH_KEY_RE.test(monthKey)) return monthKey;
  const next = addMonths(`${monthKey}-01`, delta).slice(0, 7);
  if (next < FIRST_MONTH) return FIRST_MONTH;
  return next > LAST_MONTH ? LAST_MONTH : next;
}

export function formatMonthKeyTitle(monthKey: string): string {
  return formatMonthTitle(`${monthKey}-01`);
}

export function formatMonthKeyShort(monthKey: string): string {
  const match = MONTH_KEY_RE.exec(monthKey);
  return match ? (MONTH_SHORT[Number(match[2]) - 1] ?? monthKey) : monthKey;
}

/** `5 Jan` from a `YYYY-MM-DD` date key. */
export function formatDayMonth(dateKey: string): string {
  const parts = parseDateKey(dateKey.slice(0, 10));
  return parts ? `${parts.day} ${MONTH_SHORT[parts.month - 1] ?? ''}` : dateKey;
}

/** The Asia/Bangkok day of a transaction timestamp, as `5 Jan`. */
export function formatTxDay(occurredAt: string): string {
  return formatDayMonth(formatIsoDateKey(occurredAt));
}

export function treatmentLabel(treatment: MoneyTreatment): string {
  switch (treatment) {
    case 'spend':
      return 'Spending';
    case 'debt':
      return 'Paying off debt';
    case 'not_spending':
      return 'Not spending';
    case 'income':
      return 'Income';
  }
}

export function moneySpaceParam(space: SpaceSelection): string {
  switch (space.kind) {
    case 'personal':
      return 'personal';
    case 'all':
      return 'all';
    case 'project':
      return space.projectId;
  }
}

/** Bar height as a share of the tallest month. For drawing only, never for money. */
export function historyBarFraction(spentSatang: number, maxSatang: number): number {
  if (spentSatang <= 0 || maxSatang <= 0) return 0.04;
  return Math.min(1, Math.max(0.1, spentSatang / maxSatang));
}
