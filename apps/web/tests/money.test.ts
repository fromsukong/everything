import { afterEach, describe, expect, test } from 'bun:test';
import { ApiError, createApiClient } from '../src/lib/api';
import {
  type MoneyTx,
  currentMonthKey,
  formatBaht,
  formatMonthKeyShort,
  formatMonthKeyTitle,
  formatTxDay,
  historyBarFraction,
  moneySpaceParam,
  parseMoneyMonth,
  shiftMonthKey,
} from '../src/lib/money';
import {
  isGenericPayee,
  moneyErrorMessage,
  parseBahtToSatang,
  planTransactionWrites,
  satangToBahtInput,
} from '../src/lib/money-actions';
// Captured from `GET /v1/money/month` on a local everything-server seeded with invented data.
import noBudgetFixture from './fixtures/money-month-no-budget.json';
import monthFixture from './fixtures/money-month.json';

function withTx(patch: Record<string, unknown>): unknown {
  const [first, ...rest] = monthFixture.transactions;
  return { ...monthFixture, transactions: [{ ...first, ...patch }, ...rest] };
}

describe('parseMoneyMonth', () => {
  test('reads a month with a budget and estimated alerts', () => {
    const view = parseMoneyMonth(monthFixture);
    expect(view).not.toBeNull();
    expect(view?.month).toBe('2027-01');
    expect(view?.space).toBe('personal');
    expect(view?.budgetSatang).toBe(3_500_000);
    expect(view?.spentSatang).toBe(287_950);
    expect(view?.leftSatang).toBe(3_212_050);
    expect(view?.provisionalSatang).toBe(287_950);
    expect(view?.statementThrough).toBe('2026-12-31');
    expect(view?.history).toHaveLength(6);
    expect(view?.transactions).toHaveLength(5);
    expect(view?.transactions.filter((tx) => tx.treatment === 'income')).toHaveLength(1);
    expect(view?.transactions.every((tx) => tx.provisional && tx.id.startsWith('notif:'))).toBe(
      true,
    );
  });

  test('keeps an absent budget as null rather than zero', () => {
    const view = parseMoneyMonth(noBudgetFixture);
    expect(view?.budgetSatang).toBeNull();
    expect(view?.leftSatang).toBeNull();
    expect(view?.transactions.every((tx) => tx.note === null && !tx.provisional)).toBe(true);
  });

  test('rejects the whole reply when any amount or field is wrong', () => {
    expect(parseMoneyMonth(null)).toBeNull();
    expect(parseMoneyMonth({ error: 'missing scope: read:money' })).toBeNull();
    expect(parseMoneyMonth({ ...monthFixture, spentSatang: 10.5 })).toBeNull();
    expect(parseMoneyMonth({ ...monthFixture, spentSatang: '100' })).toBeNull();
    expect(parseMoneyMonth({ ...monthFixture, budgetSatang: 2 ** 60 })).toBeNull();
    expect(parseMoneyMonth({ ...monthFixture, history: undefined })).toBeNull();
    expect(parseMoneyMonth(withTx({ amountSatang: 1.5 }))).toBeNull();
    expect(parseMoneyMonth(withTx({ treatment: 'gift' }))).toBeNull();
    expect(parseMoneyMonth(withTx({ id: undefined }))).toBeNull();
  });
});

describe('money formatting', () => {
  test('formats integer satang', () => {
    expect(formatBaht(0)).toBe('฿0');
    expect(formatBaht(5)).toBe('฿0.05');
    expect(formatBaht(100)).toBe('฿1');
    expect(formatBaht(123_456_789)).toBe('฿1,234,567.89');
    expect(formatBaht(100_000_000)).toBe('฿1,000,000');
    expect(formatBaht(-34_900)).toBe('-฿349');
    expect(formatBaht(-10, true)).toBe('-฿0.10');
    expect(formatBaht(50_000, true)).toBe('+฿500');
    expect(formatBaht(0, true)).toBe('฿0');
    expect(formatBaht(900_719_925_474_099)).toBe('฿9,007,199,254,740.99');
  });

  test('uses Bangkok days and months', () => {
    // 17:30 UTC on 31 December is 00:30 on 1 January in Bangkok.
    expect(formatTxDay('2026-12-31T17:30:00Z')).toBe('1 Jan');
    expect(formatTxDay('2026-12-31T23:59:00+07:00')).toBe('31 Dec');
    expect(currentMonthKey(Date.UTC(2026, 11, 31, 16, 59))).toBe('2026-12');
    expect(currentMonthKey(Date.UTC(2026, 11, 31, 17, 0))).toBe('2027-01');
  });

  test('steps and labels months within the server range', () => {
    expect(shiftMonthKey('2027-01', -1)).toBe('2026-12');
    expect(shiftMonthKey('2026-12', 1)).toBe('2027-01');
    expect(shiftMonthKey('2000-01', -1)).toBe('2000-01');
    expect(shiftMonthKey('2100-12', 1)).toBe('2100-12');
    expect(formatMonthKeyTitle('2027-01')).toBe('January 2027');
    expect(formatMonthKeyShort('2026-08')).toBe('Aug');
  });

  test('maps spaces and bar heights', () => {
    expect(moneySpaceParam({ kind: 'personal' })).toBe('personal');
    expect(moneySpaceParam({ kind: 'all' })).toBe('all');
    expect(moneySpaceParam({ kind: 'project', projectId: 'proj-demo' })).toBe('proj-demo');
    expect(historyBarFraction(0, 100)).toBe(0.04);
    expect(historyBarFraction(-50, 100)).toBe(0.04);
    expect(historyBarFraction(1, 100)).toBe(0.1);
    expect(historyBarFraction(100, 100)).toBe(1);
  });
});

describe('budget input', () => {
  test('parses baht into exact satang', () => {
    expect(parseBahtToSatang('25000')).toBe(2_500_000);
    expect(parseBahtToSatang(' ฿25,000.50 ')).toBe(2_500_050);
    expect(parseBahtToSatang('0.07')).toBe(7);
    expect(parseBahtToSatang('.5')).toBe(50);
    expect(parseBahtToSatang('19.99')).toBe(1_999);
    expect(parseBahtToSatang('0')).toBe(0);
    expect(parseBahtToSatang('10000000000')).toBe(1_000_000_000_000);
  });

  test('rejects anything else', () => {
    for (const raw of ['', ' ', '-1', '1.234', '1.', '.', 'abc', '1e3', '10000000000.01']) {
      expect(parseBahtToSatang(raw)).toBeNull();
    }
  });

  test('round-trips an existing budget', () => {
    for (const satang of [7, 100, 500_050, 3_500_000]) {
      expect(parseBahtToSatang(satangToBahtInput(satang))).toBe(satang);
    }
  });
});

describe('planTransactionWrites', () => {
  const out: MoneyTx = {
    id: 'tx-1',
    occurredAt: '2027-01-02T10:00:00+07:00',
    amountSatang: -8_000,
    myAmountSatang: -8_000,
    name: 'EXAMPLE CAFE',
    note: null,
    treatment: 'spend',
    space: 'personal',
    provisional: false,
    owes: [],
  };
  const income: MoneyTx = { ...out, amountSatang: 50_000, treatment: 'income' };

  test('changes one transaction with an override', () => {
    expect(
      planTransactionWrites(out, { space: 'proj-demo', treatment: 'debt', alwaysForPayee: false }),
    ).toEqual([{ kind: 'override', id: 'tx-1', body: { space: 'proj-demo', treatment: 'debt' } }]);
  });

  test('sends no treatment for money that stays income', () => {
    expect(
      planTransactionWrites(income, {
        space: 'proj-demo',
        treatment: 'income',
        alwaysForPayee: false,
      }),
    ).toEqual([{ kind: 'override', id: 'tx-1', body: { space: 'proj-demo', treatment: null } }]);
  });

  test('saves a rule and drops the override that would outrank it', () => {
    expect(
      planTransactionWrites(out, {
        space: 'personal',
        treatment: 'not_spending',
        alwaysForPayee: true,
      }),
    ).toEqual([
      {
        kind: 'rule',
        body: { payee: 'EXAMPLE CAFE', space: 'personal', treatment: 'not_spending' },
      },
      { kind: 'override', id: 'tx-1', body: { space: null, treatment: null } },
    ]);
  });

  test('treats only the shared fallback names as generic', () => {
    expect(['Deposit', ' WITHDRAWAL ', 'card'].every(isGenericPayee)).toBe(true);
    expect(['EXAMPLE CARD SHOP', 'Deposit Cafe', ''].some(isGenericPayee)).toBe(false);
  });

  test('never saves a payee rule for a name many rows share', () => {
    for (const name of ['Deposit', 'Withdrawal', 'Card']) {
      expect(
        planTransactionWrites(
          { ...out, name },
          { space: 'personal', treatment: 'debt', alwaysForPayee: true },
        ),
      ).toEqual([{ kind: 'override', id: 'tx-1', body: { space: 'personal', treatment: 'debt' } }]);
    }
  });

  test('keeps an override on money in, where a rule treatment can be ignored', () => {
    expect(
      planTransactionWrites(income, {
        space: 'personal',
        treatment: 'not_spending',
        alwaysForPayee: true,
      })[1],
    ).toEqual({
      kind: 'override',
      id: 'tx-1',
      body: { space: 'personal', treatment: 'not_spending' },
    });
    expect(
      planTransactionWrites(income, {
        space: 'proj-demo',
        treatment: 'income',
        alwaysForPayee: true,
      }),
    ).toEqual([
      { kind: 'rule', body: { payee: 'EXAMPLE CAFE', space: 'proj-demo', treatment: 'spend' } },
      { kind: 'override', id: 'tx-1', body: { space: 'proj-demo', treatment: null } },
    ]);
  });
});

describe('money errors', () => {
  test('names the missing scope on 403', () => {
    const forbidden = new ApiError(403, 'missing scope: read:money');
    expect(moneyErrorMessage(forbidden, 'load')).toContain('read:money');
    expect(moneyErrorMessage(forbidden, 'save')).toContain('write:money');
  });

  test('never repeats the server or browser text', () => {
    for (const status of [0, 200, 400, 401, 403, 404, 409, 500]) {
      const error = new ApiError(status, 'SECRET PAYEE ฿999', status === 0);
      for (const action of ['load', 'save'] as const) {
        expect(moneyErrorMessage(error, action)).not.toContain('SECRET');
      }
    }
    expect(moneyErrorMessage(null, 'save')).toBe('Something went wrong. Please try again.');
  });
});

describe('money API calls', () => {
  const realFetch = globalThis.fetch;
  afterEach(() => {
    globalThis.fetch = realFetch;
  });

  const client = () => createApiClient({ baseUrl: 'http://127.0.0.1:8788', token: 'test-token' });

  function stubFetch(status: number, body: unknown): Array<{ url: string; init: RequestInit }> {
    const calls: Array<{ url: string; init: RequestInit }> = [];
    globalThis.fetch = (async (url: string, init: RequestInit) => {
      calls.push({ url, init });
      return new Response(JSON.stringify(body), { status });
    }) as unknown as typeof fetch;
    return calls;
  }

  test('requests one month of one space', async () => {
    const calls = stubFetch(200, monthFixture);
    const view = await client().getMoneyMonth('2027-01', 'personal');
    expect(view.transactions).toHaveLength(5);
    expect(calls[0]?.url).toBe(
      'http://127.0.0.1:8788/v1/money/month?month=2027-01&space=personal',
    );
    expect(calls[0]?.init.headers).toEqual({ Authorization: 'Bearer test-token' });
  });

  test('sends writes with the server body shapes and encoded ids', async () => {
    const calls = stubFetch(200, {});
    await client().setMoneyBudget('personal', 2_500_000);
    await client().setMoneyRule({ payee: 'EXAMPLE CAFE', space: 'personal', treatment: 'spend' });
    await client().setMoneyTransaction('notif:abc', { space: null, treatment: null });
    expect(calls.map((c) => [c.init.method, c.url.slice(21), c.init.body])).toEqual([
      ['PUT', '/v1/money/budgets/personal', '{"amountSatang":2500000}'],
      ['PUT', '/v1/money/rules', '{"payee":"EXAMPLE CAFE","space":"personal","treatment":"spend"}'],
      ['PUT', '/v1/money/transactions/notif%3Aabc', '{"space":null,"treatment":null}'],
    ]);
  });

  test('surfaces 403 and an unreadable reply as ApiError', async () => {
    stubFetch(403, { error: 'missing scope: read:money' });
    const forbidden = await client()
      .getMoneyMonth('2027-01', 'all')
      .catch((error: unknown) => error);
    expect(forbidden).toBeInstanceOf(ApiError);
    expect((forbidden as ApiError).isForbidden).toBe(true);

    stubFetch(200, { month: '2027-01' });
    const unreadable = await client()
      .getMoneyMonth('2027-01', 'all')
      .catch((error: unknown) => error);
    expect((unreadable as ApiError).status).toBe(200);
  });
});
