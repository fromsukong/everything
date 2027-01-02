import type { ParaItem, Task } from '@everything/api-contract';
import type { DeviceCalendar, DeviceCalendarEvent, PlanBlockOccurrence } from './types';

export const CONFIG_STORAGE_KEY = 'everything.config.v1' as const;
export const SNAPSHOT_STORAGE_KEY = 'everything.calendar.snapshot.v1' as const;
export const SPACE_STORAGE_KEY = 'everything.space.v1' as const;
export const ALL_CALENDARS_STORAGE_KEY = 'everything.allCalendars.v1' as const;
export const SHOW_ACTUAL_STORAGE_KEY = 'everything.showActual.v1' as const;

export interface ServerConfig {
  baseUrl: string;
  token: string;
}

export interface CachedSnapshot {
  savedAtIso: string;
  blocks: PlanBlockOccurrence[];
  calendars: DeviceCalendar[];
  events: DeviceCalendarEvent[];
  lastSyncedAt: string | null;
  tasks: Task[];
  paraItems: ParaItem[];
}

export function normalizeBaseUrl(raw: string): string {
  return raw.trim().replace(/\/+$/, '');
}

function isLoopbackHost(host: string): boolean {
  return host === '127.0.0.1' || host === 'localhost' || host === '::1';
}

function isTailscaleCgnatHost(host: string): boolean {
  const parts = host.split('.');
  if (parts.length !== 4) return false;
  const octets = parts.map((segment) => (/^\d{1,3}$/.test(segment) ? Number(segment) : Number.NaN));
  const [a, b, c, d] = octets;
  if (
    a === undefined ||
    b === undefined ||
    c === undefined ||
    d === undefined ||
    Number.isNaN(a) ||
    Number.isNaN(b) ||
    Number.isNaN(c) ||
    Number.isNaN(d) ||
    a > 255 ||
    b > 255 ||
    c > 255 ||
    d > 255
  ) {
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
  if (!normalized) return false;
  try {
    const parsed = new URL(normalized);
    const host = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, '');
    if (!host) return false;
    if (parsed.protocol === 'https:') return true;
    if (parsed.protocol === 'http:') return isLoopbackHost(host) || isTailscaleCgnatHost(host);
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

function parseServerConfig(raw: unknown): ServerConfig | null {
  if (!isRecord(raw)) return null;
  const baseUrl = typeof raw.baseUrl === 'string' ? normalizeBaseUrl(raw.baseUrl) : '';
  const token = typeof raw.token === 'string' ? raw.token.trim() : '';
  if (!baseUrl || !token || !isAllowedServerUrl(baseUrl)) return null;
  return { baseUrl, token };
}

export function loadConfig(): ServerConfig | null {
  if (!canUseStorage()) return null;
  try {
    const raw = window.localStorage.getItem(CONFIG_STORAGE_KEY);
    if (!raw) return null;
    return parseServerConfig(JSON.parse(raw));
  } catch {
    return null;
  }
}

export function saveConfig(config: ServerConfig): void {
  if (!canUseStorage()) return;
  const clean: ServerConfig = {
    baseUrl: normalizeBaseUrl(config.baseUrl),
    token: config.token.trim(),
  };
  try {
    window.localStorage.setItem(CONFIG_STORAGE_KEY, JSON.stringify(clean));
  } catch {
    // Ignore storage quota or private-mode restrictions.
  }
}

export function clearConfig(): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.removeItem(CONFIG_STORAGE_KEY);
  } catch {
    // Ignore storage restrictions.
  }
}

type TauriInvokeFn = (cmd: string, args?: Record<string, unknown>) => Promise<unknown>;

function getTauriInvoke(): TauriInvokeFn | null {
  if (typeof window === 'undefined') return null;
  const win = window as unknown as {
    __TAURI_INTERNALS__?: { invoke?: TauriInvokeFn };
    __TAURI__?: { core?: { invoke?: TauriInvokeFn } };
  };
  if (typeof win.__TAURI_INTERNALS__?.invoke === 'function') {
    return win.__TAURI_INTERNALS__.invoke;
  }
  if (typeof win.__TAURI__?.core?.invoke === 'function') {
    return win.__TAURI__.core.invoke;
  }
  return null;
}

/**
 * Loads server URL and token from the Tauri desktop backend (`everything-client`)
 * when running inside the Tauri shell and nothing is saved in web settings.
 */
export async function loadTauriConfig(): Promise<ServerConfig | null> {
  const invoke = getTauriInvoke();
  if (!invoke) return null;
  try {
    const result = await invoke('load_client_config');
    return parseServerConfig(result);
  } catch {
    return null;
  }
}

export function loadSnapshot(): CachedSnapshot | null {
  if (!canUseStorage()) return null;
  try {
    const raw = window.localStorage.getItem(SNAPSHOT_STORAGE_KEY);
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    if (!isRecord(parsed) || typeof parsed.savedAtIso !== 'string') return null;
    return {
      savedAtIso: parsed.savedAtIso,
      blocks: Array.isArray(parsed.blocks) ? (parsed.blocks as PlanBlockOccurrence[]) : [],
      calendars: Array.isArray(parsed.calendars) ? (parsed.calendars as DeviceCalendar[]) : [],
      events: Array.isArray(parsed.events) ? (parsed.events as DeviceCalendarEvent[]) : [],
      lastSyncedAt: typeof parsed.lastSyncedAt === 'string' ? parsed.lastSyncedAt : null,
      tasks: Array.isArray(parsed.tasks) ? (parsed.tasks as Task[]) : [],
      paraItems: Array.isArray(parsed.paraItems) ? (parsed.paraItems as ParaItem[]) : [],
    };
  } catch {
    return null;
  }
}

export function saveSnapshot(snapshot: CachedSnapshot): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.setItem(SNAPSHOT_STORAGE_KEY, JSON.stringify(snapshot));
  } catch {
    // Best-effort read-only cache only.
  }
}

export function clearSnapshot(): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.removeItem(SNAPSHOT_STORAGE_KEY);
  } catch {
    // Ignore storage restrictions.
  }
}

export function loadStoredSpaceKey(): string | null {
  if (!canUseStorage()) return null;
  try {
    return window.localStorage.getItem(SPACE_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function saveStoredSpaceKey(key: string): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.setItem(SPACE_STORAGE_KEY, key);
  } catch {
    // Ignore storage restrictions.
  }
}

export function loadShowAllCalendars(): boolean {
  if (!canUseStorage()) return false;
  try {
    return window.localStorage.getItem(ALL_CALENDARS_STORAGE_KEY) === '1';
  } catch {
    return false;
  }
}

export function saveShowAllCalendars(enabled: boolean): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.setItem(ALL_CALENDARS_STORAGE_KEY, enabled ? '1' : '0');
  } catch {
    // Ignore storage restrictions.
  }
}

export function loadShowActual(): boolean {
  if (!canUseStorage()) return false;
  try {
    return window.localStorage.getItem(SHOW_ACTUAL_STORAGE_KEY) === '1';
  } catch {
    return false;
  }
}

export function saveShowActual(enabled: boolean): void {
  if (!canUseStorage()) return;
  try {
    window.localStorage.setItem(SHOW_ACTUAL_STORAGE_KEY, enabled ? '1' : '0');
  } catch {
    // Ignore storage restrictions.
  }
}
