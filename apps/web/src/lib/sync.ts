/** Keeping loads in order, and saying when the phone last sent its calendars. */
import { bkkPartsFromMs, formatIsoClockHHMM, formatShortDateLabel, parseBkkIsoMs } from './bkk';

/**
 * Latest request wins, separately for each piece of data: a reply is used only when it is newer
 * than the one already on screen.
 */
export function createLatestGate<K extends string>() {
  let issued = 0;
  const applied = new Map<K, number>();
  return {
    /** Call when a request is sent; pass the ticket to `accept` with its reply. */
    begin(): number {
      issued += 1;
      return issued;
    },
    accept(key: K, ticket: number): boolean {
      if (ticket <= (applied.get(key) ?? 0)) return false;
      applied.set(key, ticket);
      return true;
    },
    /** Drops the replies to every request already sent, e.g. after a local change. */
    invalidate(...keys: K[]): void {
      issued += 1;
      for (const key of keys) applied.set(key, issued);
    },
  };
}

/** "14:52" for today, "Jan 1, 14:52" otherwise; `null` when unknown. */
export function formatSentAt(sentAtIso: string | null, todayKey: string): string | null {
  if (!sentAtIso) return null;
  const ms = parseBkkIsoMs(sentAtIso);
  if (ms === null) return null;
  const { dateKey, year } = bkkPartsFromMs(ms);
  const clock = formatIsoClockHHMM(sentAtIso);
  if (dateKey === todayKey) return clock;
  const date = formatShortDateLabel(dateKey);
  return dateKey.slice(0, 4) === todayKey.slice(0, 4)
    ? `${date}, ${clock}`
    : `${date}, ${year}, ${clock}`;
}
