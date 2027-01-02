// Planning for money writes, budget input parsing and error wording.
// Messages are fixed text: they never include a payee, an amount or a server string.

import type { MoneyTreatment, MoneyTx, MoneyUserTreatment } from './money';

/** Matches the server's `MAX_BUDGET_SATANG`. */
export const MAX_BUDGET_SATANG = 1_000_000_000_000;

export interface MoneyRuleBody {
  payee: string;
  space: string;
  treatment: MoneyUserTreatment;
}

/** Both null removes the transaction's own override. */
export interface MoneyOverrideBody {
  space: string | null;
  treatment: MoneyUserTreatment | null;
}

export type MoneyWrite =
  | { kind: 'rule'; body: MoneyRuleBody }
  | { kind: 'override'; id: string; body: MoneyOverrideBody };

export interface MoneyTxChoice {
  space: string;
  /** `income` keeps a money-in transaction as income (no treatment override). */
  treatment: MoneyTreatment;
  alwaysForPayee: boolean;
}

/** Mirrors `is_generic_payee` (crates/domain): names shared by rows with no payee of their own. */
export function isGenericPayee(name: string): boolean {
  return ['deposit', 'withdrawal', 'card'].includes(name.trim().toLowerCase());
}

export function planTransactionWrites(tx: MoneyTx, choice: MoneyTxChoice): MoneyWrite[] {
  const treatment = choice.treatment === 'income' ? null : choice.treatment;
  const own: MoneyWrite = {
    kind: 'override',
    id: tx.id,
    body: { space: choice.space, treatment },
  };
  if (!choice.alwaysForPayee || isGenericPayee(tx.name)) return [own];

  // A rule needs a treatment; the server ignores it for money that defaults to income.
  const rule: MoneyWrite = {
    kind: 'rule',
    body: { payee: tx.name, space: choice.space, treatment: treatment ?? 'spend' },
  };
  // A per-transaction override beats a rule, so money out drops its override and follows
  // the rule. Money in can ignore a rule's treatment, so it keeps an explicit override.
  if (tx.amountSatang < 0) {
    return [rule, { kind: 'override', id: tx.id, body: { space: null, treatment: null } }];
  }
  return [rule, own];
}

/** Parses typed baht (`25,000` or `99.5`) into satang. Returns null when invalid. */
export function parseBahtToSatang(raw: string): number | null {
  const cleaned = raw.replace(/[,\u0E3F\s]/g, '');
  const match = /^(\d*)(?:\.(\d{1,2}))?$/.exec(cleaned);
  if (!match || cleaned === '') return null;
  const satang = Number(match[1] || '0') * 100 + Number((match[2] ?? '').padEnd(2, '0'));
  return Number.isSafeInteger(satang) && satang <= MAX_BUDGET_SATANG ? satang : null;
}

/** The input text for an existing budget, without grouping. */
export function satangToBahtInput(satang: number): string {
  const remainder = satang % 100;
  const baht = (satang - remainder) / 100;
  return remainder === 0 ? String(baht) : `${baht}.${String(remainder).padStart(2, '0')}`;
}

export interface MoneyFailure {
  status: number;
  isNetwork: boolean;
}

export function moneyErrorMessage(failure: MoneyFailure | null, action: 'load' | 'save'): string {
  const saving = action === 'save';
  if (!failure) return 'Something went wrong. Please try again.';
  if (failure.isNetwork) {
    return saving
      ? "Couldn't reach the server, so the change may not have been saved."
      : "Couldn't reach the server. Check your connection and try again.";
  }
  switch (failure.status) {
    case 200:
      return 'The server sent a reply this app could not read.';
    case 400:
      return 'The server did not accept that change. Check the values and try again.';
    case 401:
      return 'The server rejected this token. Check Settings.';
    case 403:
      return saving
        ? 'This token lacks write:money, so nothing was changed.'
        : 'This token lacks read:money, so money data cannot be shown.';
    case 404:
      return saving
        ? 'That transaction is no longer on the server.'
        : 'This server has no money API. Update everything-server.';
    default:
      if (failure.status >= 500) return 'The server had a problem. Try again in a moment.';
      return failure.status > 0
        ? `Request failed (HTTP ${failure.status}).`
        : 'Server URL is not allowed. Check Settings.';
  }
}
