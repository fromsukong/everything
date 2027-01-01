import {
  type BodyMetric,
  BodyMetricSchema,
  type CalendarEvent,
  CalendarEventSchema,
  type CalendarView,
  type HealthSummary,
  HealthSummarySchema,
  type ParaItem,
  ParaItemSchema,
  type ParaUpsert,
  type SleepNight,
  SleepNightSchema,
  type Task,
  type TaskPatch,
  TaskSchema,
  type TaskStatus,
  type TodaySummary,
  TodaySummarySchema,
} from '@everything/api-contract';
import { type ServerConfig, isAllowedServerUrl, normalizeBaseUrl } from './config';

const REQUEST_TIMEOUT_MS = 12_000;

export class ApiError extends Error {
  readonly status: number;
  readonly isNetwork: boolean;

  constructor(status: number, message: string, isNetwork = false) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.isNetwork = isNetwork;
  }

  get isConflict(): boolean {
    return this.status === 409;
  }

  get isAuthError(): boolean {
    return this.status === 401 || this.status === 403;
  }
}

export interface HealthCheckResponse {
  ok: boolean;
  service?: string;
  runtime?: string;
}

export interface ListTasksOptions {
  status?: TaskStatus | 'all';
  paraItemId?: string;
  limit?: number;
}

export interface CreateTaskInput {
  title: string;
  notes?: string | null;
  status?: TaskStatus;
  priority?: number;
  estimateMinutes?: number | null;
  paraItemId?: string | null;
  dueDate?: string | null;
}

export interface TaskActionResult {
  id: string;
  status: string;
  rev: number;
}

export interface LogSleepPayload {
  startIso: string;
  endIso: string;
  deepMinutes?: number | null;
  remMinutes?: number | null;
}

export interface LogWeightPayload {
  valueNum: number;
  measuredAt: string;
}

export interface ParaReviewResult {
  id: string;
  lastReviewedAt: string;
}

export interface ParaArchiveResult {
  id: string;
  status: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function extractErrorMessage(payload: unknown, fallback: string): string {
  if (isRecord(payload) && typeof payload.error === 'string' && payload.error.trim().length > 0) {
    return payload.error.trim();
  }
  return fallback;
}

async function fetchJson(
  url: string,
  init: RequestInit,
  timeoutMs = REQUEST_TIMEOUT_MS,
): Promise<unknown> {
  const controller = new AbortController();
  const timer = globalThis.setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(url, {
      ...init,
      signal: controller.signal,
    });
    const text = await response.text();
    let payload: unknown = null;
    if (text.length > 0) {
      try {
        payload = JSON.parse(text);
      } catch {
        payload = null;
      }
    }
    if (!response.ok) {
      const fallback =
        response.status === 409
          ? 'Conflict: this record was updated elsewhere. Refresh and try again.'
          : `Request failed (HTTP ${response.status})`;
      throw new ApiError(response.status, extractErrorMessage(payload, fallback));
    }
    return payload;
  } catch (error) {
    if (error instanceof ApiError) {
      throw error;
    }
    if (error instanceof DOMException && error.name === 'AbortError') {
      throw new ApiError(0, 'Connection timed out reaching server.', true);
    }
    const msg =
      error instanceof Error && error.message.length > 0
        ? `Unable to reach server (${error.message}).`
        : 'Unable to reach server.';
    throw new ApiError(0, msg, true);
  } finally {
    globalThis.clearTimeout(timer);
  }
}

export async function checkHealth(baseUrl: string): Promise<HealthCheckResponse> {
  const clean = normalizeBaseUrl(baseUrl);
  if (!isAllowedServerUrl(clean)) {
    throw new ApiError(
      0,
      'Invalid URL. Use https:// for remote/Tailscale hosts, or http:// only for localhost / 127.0.0.1.',
      false,
    );
  }
  const payload = await fetchJson(`${clean}/health`, { method: 'GET' }, 8_000);
  if (!isRecord(payload) || payload.ok !== true) {
    throw new ApiError(502, 'Server responded, but /health did not return { ok: true }.');
  }
  return {
    ok: true,
    service: typeof payload.service === 'string' ? payload.service : undefined,
    runtime: typeof payload.runtime === 'string' ? payload.runtime : undefined,
  };
}

function parseTaskList(payload: unknown): Task[] {
  const raw = isRecord(payload) && Array.isArray(payload.tasks) ? payload.tasks : [];
  return TaskSchema.array().parse(raw);
}

function parseParaList(payload: unknown): ParaItem[] {
  const raw = isRecord(payload) && Array.isArray(payload.items) ? payload.items : [];
  return ParaItemSchema.array().parse(raw);
}

function parseCalendarEvents(payload: unknown): CalendarEvent[] {
  const raw = isRecord(payload) && Array.isArray(payload.events) ? payload.events : [];
  return CalendarEventSchema.array().parse(raw);
}

function parseTaskAction(payload: unknown, fallbackId: string): TaskActionResult {
  if (isRecord(payload)) {
    const taskCandidate = isRecord(payload.task) ? payload.task : payload;
    const id = typeof taskCandidate.id === 'string' ? taskCandidate.id : fallbackId;
    const status = typeof taskCandidate.status === 'string' ? taskCandidate.status : 'todo';
    const rev = typeof taskCandidate.rev === 'number' ? taskCandidate.rev : 0;
    return { id, status, rev };
  }
  return { id: fallbackId, status: 'todo', rev: 0 };
}

export function createApiClient(config: ServerConfig) {
  const baseUrl = normalizeBaseUrl(config.baseUrl);
  const token = config.token.trim();

  async function request(path: string, init: RequestInit = {}): Promise<unknown> {
    if (!isAllowedServerUrl(baseUrl)) {
      throw new ApiError(0, 'Server URL is not allowed.', false);
    }
    const headers: Record<string, string> = {
      Authorization: `Bearer ${token}`,
    };
    if (init.body !== undefined) {
      headers['Content-Type'] = 'application/json';
    }
    return fetchJson(`${baseUrl}${path}`, {
      ...init,
      headers,
    });
  }

  return {
    async getToday(): Promise<TodaySummary> {
      const payload = await request('/v1/today', { method: 'GET' });
      return TodaySummarySchema.parse(payload);
    },

    async listTasks(opts: ListTasksOptions = {}): Promise<Task[]> {
      const params = new URLSearchParams();
      // The server lists only open tasks unless done is asked for.
      const wanted = opts.status && opts.status !== 'all' ? opts.status : 'inbox,todo,doing,done';
      params.set('status', wanted);
      if (opts.paraItemId && opts.paraItemId.trim().length > 0) {
        params.set('paraItemId', opts.paraItemId.trim());
      }
      params.set('limit', String(opts.limit ?? 100));
      const query = params.toString();
      const payload = await request(`/v1/tasks?${query}`, { method: 'GET' });
      return parseTaskList(payload);
    },

    async createTask(input: CreateTaskInput): Promise<Task> {
      const body: Record<string, unknown> = {
        title: input.title.trim(),
        priority: input.priority ?? 3,
      };
      if (input.status !== undefined) {
        body.status = input.status;
      }
      if (input.notes !== undefined && input.notes !== null && input.notes.trim().length > 0) {
        body.notes = input.notes.trim();
      }
      if (input.estimateMinutes !== undefined && input.estimateMinutes !== null) {
        body.estimateMinutes = input.estimateMinutes;
      }
      if (input.paraItemId !== undefined && input.paraItemId !== null) {
        body.paraItemId = input.paraItemId;
      }
      if (input.dueDate !== undefined && input.dueDate !== null && input.dueDate.trim().length > 0) {
        body.dueDate = input.dueDate.trim();
      }
      const payload = await request('/v1/tasks', {
        method: 'POST',
        body: JSON.stringify(body),
      });
      if (!isRecord(payload) || !isRecord(payload.task)) {
        throw new ApiError(502, 'Unexpected response from POST /v1/tasks.');
      }
      return TaskSchema.parse(payload.task);
    },

    async patchTask(id: string, input: TaskPatch): Promise<Task | null> {
      const payload = await request(`/v1/tasks/${encodeURIComponent(id)}`, {
        method: 'PATCH',
        body: JSON.stringify(input),
      });
      if (isRecord(payload) && isRecord(payload.task)) {
        return TaskSchema.parse(payload.task);
      }
      const direct = TaskSchema.safeParse(payload);
      return direct.success ? direct.data : null;
    },

    async completeTask(id: string, expectedRev: number): Promise<TaskActionResult> {
      const payload = await request(`/v1/tasks/${encodeURIComponent(id)}/complete`, {
        method: 'POST',
        body: JSON.stringify({ expectedRev }),
      });
      return parseTaskAction(payload, id);
    },

    async reopenTask(id: string, expectedRev: number): Promise<TaskActionResult> {
      const payload = await request(`/v1/tasks/${encodeURIComponent(id)}/reopen`, {
        method: 'POST',
        body: JSON.stringify({ expectedRev }),
      });
      return parseTaskAction(payload, id);
    },

    async listPara(): Promise<ParaItem[]> {
      const payload = await request('/v1/para', { method: 'GET' });
      return parseParaList(payload);
    },

    async upsertPara(input: ParaUpsert): Promise<ParaItem> {
      const payload = await request('/v1/para', {
        method: 'POST',
        body: JSON.stringify(input),
      });
      if (!isRecord(payload) || !isRecord(payload.item)) {
        throw new ApiError(502, 'Unexpected response from POST /v1/para.');
      }
      return ParaItemSchema.parse(payload.item);
    },

    async reviewPara(id: string): Promise<ParaReviewResult> {
      const payload = await request(`/v1/para/${encodeURIComponent(id)}/review`, {
        method: 'POST',
      });
      if (isRecord(payload) && typeof payload.lastReviewedAt === 'string') {
        return {
          id: typeof payload.id === 'string' ? payload.id : id,
          lastReviewedAt: payload.lastReviewedAt,
        };
      }
      return { id, lastReviewedAt: new Date().toISOString() };
    },

    async archivePara(id: string): Promise<ParaArchiveResult> {
      const payload = await request(`/v1/para/${encodeURIComponent(id)}/archive`, {
        method: 'POST',
      });
      if (isRecord(payload) && typeof payload.status === 'string') {
        return {
          id: typeof payload.id === 'string' ? payload.id : id,
          status: payload.status,
        };
      }
      return { id, status: 'archived' };
    },

    async getHealthSummary(): Promise<HealthSummary> {
      const payload = await request('/v1/health/summary', { method: 'GET' });
      return HealthSummarySchema.parse(payload);
    },

    async logSleep(input: LogSleepPayload): Promise<SleepNight | null> {
      const body: Record<string, unknown> = {
        deviceId: 'web',
        startIso: input.startIso,
        endIso: input.endIso,
        source: 'manual',
      };
      if (input.deepMinutes !== undefined && input.deepMinutes !== null) {
        body.deepMinutes = input.deepMinutes;
      }
      if (input.remMinutes !== undefined && input.remMinutes !== null) {
        body.remMinutes = input.remMinutes;
      }
      const payload = await request('/v1/health/sleep', {
        method: 'POST',
        body: JSON.stringify(body),
      });
      const candidate =
        isRecord(payload) && isRecord(payload.sleep)
          ? payload.sleep
          : isRecord(payload) && isRecord(payload.night)
            ? payload.night
            : payload;
      const parsed = SleepNightSchema.safeParse(candidate);
      return parsed.success ? parsed.data : null;
    },

    async logWeight(input: LogWeightPayload): Promise<BodyMetric | null> {
      const payload = await request('/v1/health/weight', {
        method: 'POST',
        body: JSON.stringify({
          deviceId: 'web',
          valueNum: input.valueNum,
          unit: 'kg',
          measuredAt: input.measuredAt,
          source: 'manual',
        }),
      });
      const candidate =
        isRecord(payload) && isRecord(payload.metric)
          ? payload.metric
          : isRecord(payload) && isRecord(payload.weight)
            ? payload.weight
            : payload;
      const parsed = BodyMetricSchema.safeParse(candidate);
      return parsed.success ? parsed.data : null;
    },

    async listCalendar(view: CalendarView): Promise<CalendarEvent[]> {
      const params = new URLSearchParams({ view, limit: '100' });
      const payload = await request(`/v1/calendar/events?${params.toString()}`, {
        method: 'GET',
      });
      return parseCalendarEvents(payload);
    },
  };
}

export type EverythingApi = ReturnType<typeof createApiClient>;
