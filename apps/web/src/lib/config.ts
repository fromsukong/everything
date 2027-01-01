import type {
  CalendarEvent,
  HealthSummary,
  ParaItem,
  Task,
  TodaySummary,
} from '@everything/api-contract';

export const CONFIG_STORAGE_KEY = 'everything.config.v1' as const;
export const SNAPSHOT_STORAGE_KEY = 'everything.snapshot.v1' as const;

export interface ServerConfig {
  baseUrl: string;
  token: string;
}

export interface CachedSnapshot {
  savedAtIso: string;
  today: TodaySummary | null;
  tasks: Task[];
  paraItems: ParaItem[];
  health: HealthSummary | null;
  calendarMacro: CalendarEvent[];
  calendarMicro: CalendarEvent[];
}

export function normalizeBaseUrl(raw: string): string {
  return raw.trim().replace(/\/+$/, '');
}

function isLoopbackHost(host: string): boolean {
  return host === '127.0.0.1' || host === 'localhost' || host === '::1';
}

function isTailscaleCgnatHost(host: string): boolean {
  const parts = host.split('.');
  if (parts.length !== 4) {
    return false;
  }
  const octets = parts.map((segment) => {
    if (!/^\d{1,3}$/.test(segment)) {
      return Number.NaN;
    }
    return Number(segment);
  });
  const a = octets[0];
  const b = octets[1];
  const c = octets[2];
  const d = octets[3];
  if (
    a === undefined ||
    b === undefined ||
    c === undefined ||
    d === undefined ||
    Number.isNaN(a) ||
    Number.isNaN(b) ||
    Number.isNaN(c) ||
    Number.isNaN(d)
  ) {
    return false;
  }
  if (a > 255 || b > 255 || c > 255 || d > 255) {
    return false;
  }
  return a === 100 && b >= 64 && b <= 127;
}

/**
 * Allows `https://` for any host and restricts plain `http://` to loopback
 * and Tailscale CGNAT addresses so bearer tokens are never sent over public HTTP.
 */
export function isAllowedServerUrl(raw: string): boolean {
  const normalized = normalizeBaseUrl(raw);
  if (normalized.length === 0) {
    return false;
  }
  try {
    const parsed = new URL(normalized);
    const host = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, '');
    if (host.length === 0) {
      return false;
    }
    if (parsed.protocol === 'https:') {
      return true;
    }
    if (parsed.protocol === 'http:') {
      return isLoopbackHost(host) || isTailscaleCgnatHost(host);
    }
    return false;
  } catch {
    return false;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function canUseStorage(): boolean {
  return typeof window !== 'undefined' && typeof window.localStorage !== 'undefined';
}

export function loadConfig(): ServerConfig | null {
  if (!canUseStorage()) {
    return null;
  }
  try {
    const raw = window.localStorage.getItem(CONFIG_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed: unknown = JSON.parse(raw);
    if (!isRecord(parsed)) {
      return null;
    }
    const baseUrl = typeof parsed.baseUrl === 'string' ? normalizeBaseUrl(parsed.baseUrl) : '';
    const token = typeof parsed.token === 'string' ? parsed.token.trim() : '';
    if (!baseUrl || !token || !isAllowedServerUrl(baseUrl)) {
      return null;
    }
    return { baseUrl, token };
  } catch {
    return null;
  }
}

export function saveConfig(config: ServerConfig): void {
  if (!canUseStorage()) {
    return;
  }
  const clean: ServerConfig = {
    baseUrl: normalizeBaseUrl(config.baseUrl),
    token: config.token.trim(),
  };
  try {
    window.localStorage.setItem(CONFIG_STORAGE_KEY, JSON.stringify(clean));
  } catch {
    // Ignore storage quota or private-mode restrictions; caller keeps in-memory state.
  }
}

export function clearConfig(): void {
  if (!canUseStorage()) {
    return;
  }
  try {
    window.localStorage.removeItem(CONFIG_STORAGE_KEY);
  } catch {
    // Ignore storage restrictions.
  }
}

export function loadSnapshot(): CachedSnapshot | null {
  if (!canUseStorage()) {
    return null;
  }
  try {
    const raw = window.localStorage.getItem(SNAPSHOT_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed: unknown = JSON.parse(raw);
    if (!isRecord(parsed) || typeof parsed.savedAtIso !== 'string') {
      return null;
    }
    return {
      savedAtIso: parsed.savedAtIso,
      today: isRecord(parsed.today) ? (parsed.today as unknown as TodaySummary) : null,
      tasks: Array.isArray(parsed.tasks) ? (parsed.tasks as Task[]) : [],
      paraItems: Array.isArray(parsed.paraItems) ? (parsed.paraItems as ParaItem[]) : [],
      health: isRecord(parsed.health) ? (parsed.health as unknown as HealthSummary) : null,
      calendarMacro: Array.isArray(parsed.calendarMacro)
        ? (parsed.calendarMacro as CalendarEvent[])
        : [],
      calendarMicro: Array.isArray(parsed.calendarMicro)
        ? (parsed.calendarMicro as CalendarEvent[])
        : [],
    };
  } catch {
    return null;
  }
}

export function saveSnapshot(snapshot: CachedSnapshot): void {
  if (!canUseStorage()) {
    return;
  }
  try {
    window.localStorage.setItem(SNAPSHOT_STORAGE_KEY, JSON.stringify(snapshot));
  } catch {
    // Best-effort offline cache only.
  }
}

export function clearSnapshot(): void {
  if (!canUseStorage()) {
    return;
  }
  try {
    window.localStorage.removeItem(SNAPSHOT_STORAGE_KEY);
  } catch {
    // Ignore storage restrictions.
  }
}
