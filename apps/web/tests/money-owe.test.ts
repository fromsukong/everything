import { afterEach, describe, expect, test } from 'bun:test';
import { ApiError, createApiClient } from '../src/lib/api';
import { parseMoneyMonth } from '../src/lib/money';
import {
  contactBalanceLabel,
  defaultRepaymentSatang,
  formatTxDayTime,
  oweErrorMessage,
  oweKindLabel,
  parseContactsResponse,
  parseOwesResponse,
  splitShareSatang,
} from '../src/lib/money-owe';
import monthFixture from './fixtures/money-month.json';

describe('money-owe helpers', () => {
  test('formats contact balances clearly', () => {
    expect(contactBalanceLabel(6_000)).toBe('owes you ฿60');
    expect(contactBalanceLabel(-4_000)).toBe('you owe ฿40');
    expect(contactBalanceLabel(0)).toBe('Settled');
  });

  test('uses integer satang math for quick splits and repayment defaults', () => {
    expect(splitShareSatang(12_000, 2)).toBe(6_000);
    expect(splitShareSatang(10_000, 3)).toBe(3_333);
    expect(splitShareSatang(12_000, 3)).toBe(4_000);
    expect(splitShareSatang(0, 2)).toBe(0);

    // min(transaction, what they owe) when they owe money
    expect(defaultRepaymentSatang(10_000, 6_000)).toBe(6_000);
    expect(defaultRepaymentSatang(4_000, 6_000)).toBe(4_000);
    expect(defaultRepaymentSatang(10_000, 0)).toBe(10_000);
    expect(defaultRepaymentSatang(10_000, -2_000)).toBe(10_000);
  });

  test('formats Bangkok 24-hour date and time', () => {
    expect(formatTxDayTime('2027-01-02T10:15:00+07:00')).toBe('2 Jan, 10:15');
    expect(formatTxDayTime('2026-12-31T17:05:00Z')).toBe('1 Jan, 00:05');
  });

  test('labels owe kinds', () => {
    expect(oweKindLabel('they_owe')).toBe('They owe');
    expect(oweKindLabel('i_owe')).toBe('They paid for me');
    expect(oweKindLabel('they_paid')).toBe('They paid back');
    expect(oweKindLabel('i_paid')).toBe('I paid back');
  });

  test('parses contacts, owes, and extended month fields strictly', () => {
    expect(
      parseContactsResponse({
        contacts: [{ id: 'c1', name: 'Brother', note: 'family', balanceSatang: 6_000 }],
      }),
    ).toEqual([{ id: 'c1', name: 'Brother', note: 'family', balanceSatang: 6_000 }]);
    expect(parseContactsResponse({ contacts: [{ id: 'c1', name: 'Bad', balanceSatang: 1.5 }] })).toBeNull();

    expect(
      parseOwesResponse({
        owes: [
          {
            id: 'o1',
            contactId: 'c1',
            kind: 'they_owe',
            amountSatang: 6_000,
            txId: 'tx-1',
            occurredOn: '2027-01-05',
            note: 'lunch',
            space: null,
          },
        ],
      }),
    ).toHaveLength(1);
    expect(
      parseOwesResponse({
        owes: [
          {
            id: 'o1',
            contactId: 'c1',
            kind: 'they_owe',
            amountSatang: 0,
            txId: null,
            occurredOn: '2027-01-05',
            note: null,
            space: null,
          },
        ],
      }),
    ).toBeNull();

    const extended = parseMoneyMonth({
      ...monthFixture,
      owedToMeSatang: 6_000,
      iOweSatang: 4_000,
      transactions: [
        {
          ...monthFixture.transactions[0],
          myAmountSatang: -20_000,
          owes: [
            {
              id: 'o1',
              contactId: 'c1',
              contactName: 'Brother',
              kind: 'they_owe',
              amountSatang: 14_900,
            },
          ],
        },
      ],
    });
    expect(extended?.owedToMeSatang).toBe(6_000);
    expect(extended?.iOweSatang).toBe(4_000);
    expect(extended?.transactions[0]?.myAmountSatang).toBe(-20_000);
    expect(extended?.transactions[0]?.owes[0]?.contactName).toBe('Brother');
  });

  test('never leaks names or server text in errors and handles 403/409', () => {
    expect(oweErrorMessage(new ApiError(409, 'SECRET_NAME'), 'delete')).toContain('฿0');
    expect(oweErrorMessage(new ApiError(403, 'forbidden'), 'load')).toContain('read:money');
    expect(oweErrorMessage(new ApiError(403, 'forbidden'), 'save')).toContain('write:money');
    expect(oweErrorMessage(new ApiError(0, 'SECRET_HOST', true), 'save')).not.toContain('SECRET');
    expect(oweErrorMessage(new ApiError(409, 'SECRET_NAME'), 'delete')).not.toContain('SECRET');
  });
});

describe('contacts & owes API client', () => {
  const realFetch = globalThis.fetch;
  afterEach(() => {
    globalThis.fetch = realFetch;
  });

  const client = () => createApiClient({ baseUrl: 'http://127.0.0.1:8788', token: 'test-token' });

  test('calls the exact REST paths and handles 204 deletes', async () => {
    const calls: Array<{ method: string; url: string; body: unknown }> = [];
    globalThis.fetch = (async (url: string, init: RequestInit) => {
      calls.push({ method: init.method ?? 'GET', url, body: init.body });
      if (init.method === 'DELETE') return new Response(null, { status: 204 });
      if (url.endsWith('/v1/contacts')) {
        return new Response(
          JSON.stringify({ contacts: [{ id: 'c1', name: 'Bro', note: null, balanceSatang: 0 }] }),
        );
      }
      if (url.includes('/v1/contacts/')) {
        return new Response(
          JSON.stringify({ contact: { id: 'c1', name: 'Bro', note: null, balanceSatang: 0 } }),
        );
      }
      if (url.includes('/v1/money/owes?')) {
        return new Response(JSON.stringify({ owes: [] }));
      }
      return new Response(
        JSON.stringify({
          owe: {
            id: 'o1',
            contactId: 'c1',
            kind: 'they_owe',
            amountSatang: 6_000,
            txId: 'notif:abc',
            occurredOn: '2027-01-05',
            note: null,
            space: null,
          },
        }),
      );
    }) as unknown as typeof fetch;

    await client().listContacts();
    await client().putContact('c1', { name: 'Bro' });
    await client().deleteContact('c1');
    await client().listOwes('c1');
    await client().putOwe('o1', {
      contactId: 'c1',
      kind: 'they_owe',
      amountSatang: 6_000,
      txId: 'notif:abc',
      occurredOn: '2027-01-05',
    });
    await client().deleteOwe('o1');

    expect(calls.map((c) => [c.method, c.url.slice(21)])).toEqual([
      ['GET', '/v1/contacts'],
      ['PUT', '/v1/contacts/c1'],
      ['DELETE', '/v1/contacts/c1'],
      ['GET', '/v1/money/owes?contactId=c1'],
      ['PUT', '/v1/money/owes/o1'],
      ['DELETE', '/v1/money/owes/o1'],
    ]);
  });
});
