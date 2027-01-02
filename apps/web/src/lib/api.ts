import {
  type ParaItem,
  ParaItemSchema,
  type ParaStatus,
  type ParaType,
  type Task,
  type TaskRepeat,
  TaskSchema,
  type TaskStatus,
} from '@everything/api-contract';
import { type ActualBlock, parseTimeline } from './actual';
import { formatIsoDateKey } from './bkk';
import { type BodySummary, parseBodySummary } from './body';
import type { WeightLogBody } from './body-actions';
import {
  type Goal,
  type UpsertGoalBody,
  parseGoalResponse,
  parseGoalsResponse,
} from './goals';
import {
  type Habit,
  HABITS_DAYS,
  type UpsertHabitBody,
  parseHabitResponse,
  parseHabitsResponse,
} from './habits';
import { type ServerConfig, isAllowedServerUrl, normalizeBaseUrl } from './config';
import { type MoneyMonth, parseMoneyMonth } from './money';
import type { MoneyOverrideBody, MoneyRuleBody } from './money-actions';
import {
  type Contact,
  type MoneyOwe,
  type PutContactBody,
  type PutOweBody,
  parseContact,
  parseContactsResponse,
  parseOwe,
  parseOwesResponse,
} from './money-owe';
import { type ProfileView, parseProfileView } from './periods';
import {
  parseEventPeople,
  parseEventRequest,
  parseEventRequestsResponse,
} from './events';
import type {
  BlockRepeatRule,
  CalendarEventRequest,
  CreateBlockRequest,
  DeviceCalendar,
  DeviceCalendarEvent,
  DeviceEventsResponse,
  EventPerson,
  EventRequestStatus,
  PatchBlockRequest,
  PlanBlockOccurrence,
  PutEventRequestBody,
} from './types';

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

  get isForbidden(): boolean {
    return this.status === 403;
  }

  get isNotFound(): boolean {
    return this.status === 404;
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
}

export interface ListTasksOptions {
  status?: TaskStatus | 'all';
  limit?: number;
  paraItemId?: string;
}

export interface CreateTaskRequest {
  /** Client-generated UUID; the server returns the existing task when it is sent again. */
  id: string;
  title: string;
  paraItemId?: string | null;
  plannedDate?: string | null;
  plannedTime?: string | null;
  dueDate?: string | null;
  repeat?: TaskRepeat | null;
  notify?: boolean;
  items?: { id: string; title: string }[];
}

export interface PatchTaskRequest {
  expectedRev: number;
  title?: string;
  notes?: string | null;
  dueDate?: string | null;
  plannedDate?: string | null;
  plannedTime?: string | null;
  notify?: boolean;
  repeat?: TaskRepeat | null;
}

/** `POST /v1/para` updates the item with this id, or creates it. Omitted fields are kept. */
export interface UpsertParaRequest {
  id: string;
  slug: string;
  title: string;
  type: ParaType;
  status?: ParaStatus;
  parentId?: string;
  role?: string;
  reviewCadenceDays?: number;
  githubRepos?: string[];
  obsidianPath?: string;
  startDate?: string | null;
  targetDate?: string | null;
}

export interface CompleteTaskResult {
  rev: number;
  nextTaskId: string | null;
}

export interface ItemSuggestion {
  title: string;
  count: number;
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
    const response = await fetch(url, { ...init, signal: controller.signal });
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
          : response.status === 403
            ? 'Forbidden (HTTP 403).'
            : `Request failed (HTTP ${response.status})`;
      throw new ApiError(response.status, extractErrorMessage(payload, fallback));
    }
    return payload;
  } catch (error) {
    if (error instanceof ApiError) throw error;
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
  };
}

function parseRepeat(raw: unknown): BlockRepeatRule | null {
  if (raw === 'daily' || raw === 'weekdays' || raw === 'weekly') return raw;
  return null;
}

function parseBlock(raw: unknown): PlanBlockOccurrence | null {
  if (!isRecord(raw)) return null;
  if (
    typeof raw.id !== 'string' ||
    typeof raw.title !== 'string' ||
    typeof raw.startIso !== 'string' ||
    typeof raw.endIso !== 'string'
  ) {
    return null;
  }
  return {
    id: raw.id,
    title: raw.title,
    taskId: typeof raw.taskId === 'string' ? raw.taskId : null,
    paraItemId: typeof raw.paraItemId === 'string' ? raw.paraItemId : null,
    startIso: raw.startIso,
    endIso: raw.endIso,
    repeat: parseRepeat(raw.repeat),
    date: typeof raw.date === 'string' && raw.date.length >= 10 ? raw.date.slice(0, 10) : formatIsoDateKey(raw.startIso),
    rev: typeof raw.rev === 'number' ? raw.rev : 0,
    seriesStartIso:
      typeof raw.seriesStartIso === 'string' && raw.seriesStartIso.length > 0
        ? raw.seriesStartIso
        : raw.startIso,
  };
}

function parseDeviceCalendar(raw: unknown): DeviceCalendar | null {
  if (!isRecord(raw) || typeof raw.key !== 'string' || typeof raw.name !== 'string') return null;
  return {
    key: raw.key,
    name: raw.name,
    color: typeof raw.color === 'string' && raw.color.trim().length > 0 ? raw.color.trim() : '#c2410c',
    accessLevel: typeof raw.accessLevel === 'number' ? raw.accessLevel : undefined,
    spaceId: typeof raw.spaceId === 'string' && raw.spaceId.trim().length > 0 ? raw.spaceId : null,
    ownerKey: typeof raw.ownerKey === 'string' && raw.ownerKey.length > 0 ? raw.ownerKey : raw.key,
  };
}

function parseDeviceEvent(raw: unknown): DeviceCalendarEvent | null {
  if (
    !isRecord(raw) ||
    typeof raw.calendarKey !== 'string' ||
    typeof raw.eventId !== 'number' ||
    typeof raw.title !== 'string' ||
    typeof raw.startIso !== 'string' ||
    typeof raw.endIso !== 'string'
  ) {
    return null;
  }
  return {
    calendarKey: raw.calendarKey,
    eventId: raw.eventId,
    title: raw.title,
    startIso: raw.startIso,
    endIso: raw.endIso,
    allDay: raw.allDay === true,
    startDate: typeof raw.startDate === 'string' ? raw.startDate : null,
    endDate: typeof raw.endDate === 'string' ? raw.endDate : null,
    people: parseEventPeople(raw.people),
  };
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
    return fetchJson(`${baseUrl}${path}`, { ...init, headers });
  }

  function parseTask(payload: unknown, from: string): Task {
    const parsed = TaskSchema.safeParse(isRecord(payload) ? payload.task : null);
    if (!parsed.success) throw new ApiError(502, `Unexpected response from ${from}.`);
    return parsed.data;
  }

  function parseRev(payload: unknown, from: string): number {
    if (isRecord(payload) && typeof payload.rev === 'number') return payload.rev;
    throw new ApiError(502, `Unexpected response from ${from}.`);
  }

  async function postTask(path: string, method: 'POST' | 'PATCH', body?: unknown): Promise<Task> {
    const payload = await request(path, {
      method,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    return parseTask(payload, `${method} ${path}`);
  }

  const taskPath = (id: string): string => `/v1/tasks/${encodeURIComponent(id)}`;
  const itemPath = (id: string, itemId: string): string =>
    `${taskPath(id)}/items/${encodeURIComponent(itemId)}`;

  return {
    async getTask(id: string): Promise<Task> {
      return parseTask(await request(taskPath(id), { method: 'GET' }), 'GET /v1/tasks/:id');
    },

    createTask(body: CreateTaskRequest): Promise<Task> {
      return postTask('/v1/tasks', 'POST', body);
    },

    patchTask(id: string, body: PatchTaskRequest): Promise<Task> {
      return postTask(taskPath(id), 'PATCH', body);
    },

    async completeTask(id: string): Promise<CompleteTaskResult> {
      const payload = await request(`${taskPath(id)}/complete`, { method: 'POST' });
      return {
        rev: parseRev(payload, 'POST /v1/tasks/:id/complete'),
        nextTaskId:
          isRecord(payload) && typeof payload.nextTaskId === 'string' ? payload.nextTaskId : null,
      };
    },

    async reopenTask(id: string, expectedRev: number): Promise<number> {
      const payload = await request(`${taskPath(id)}/reopen`, {
        method: 'POST',
        body: JSON.stringify({ expectedRev }),
      });
      return parseRev(payload, 'POST /v1/tasks/:id/reopen');
    },

    rescheduleTask(
      id: string,
      body: { plannedDate: string; plannedTime?: string | null },
    ): Promise<Task> {
      return postTask(`${taskPath(id)}/reschedule`, 'POST', body);
    },

    addTaskItem(id: string, item: { id: string; title: string }): Promise<Task> {
      return postTask(`${taskPath(id)}/items`, 'POST', item);
    },

    patchTaskItem(id: string, itemId: string, body: { done: boolean }): Promise<Task> {
      return postTask(itemPath(id, itemId), 'PATCH', body);
    },

    removeTaskItem(id: string, itemId: string): Promise<Task> {
      return postTask(`${itemPath(id, itemId)}/remove`, 'POST');
    },

    async listItemSuggestions(limit = 30): Promise<ItemSuggestion[]> {
      const payload = await request(`/v1/tasks/item-suggestions?limit=${limit}`, {
        method: 'GET',
      });
      const raw = isRecord(payload) && Array.isArray(payload.suggestions) ? payload.suggestions : [];
      return raw.flatMap((entry: unknown) =>
        isRecord(entry) && typeof entry.title === 'string'
          ? [{ title: entry.title, count: typeof entry.count === 'number' ? entry.count : 1 }]
          : [],
      );
    },

    async listTasks(opts: ListTasksOptions = {}): Promise<Task[]> {
      const params = new URLSearchParams();
      const wanted = opts.status && opts.status !== 'all' ? opts.status : 'inbox,todo,doing';
      params.set('status', wanted);
      params.set('limit', String(opts.limit ?? 200));
      if (opts.paraItemId) params.set('paraItemId', opts.paraItemId);
      const payload = await request(`/v1/tasks?${params.toString()}`, { method: 'GET' });
      const raw = isRecord(payload) && Array.isArray(payload.tasks) ? payload.tasks : [];
      return TaskSchema.array().parse(raw);
    },

    async listPara(): Promise<ParaItem[]> {
      // 250 is the most the server returns; its default of 100 would hide items.
      const payload = await request('/v1/para?limit=250', { method: 'GET' });
      const raw = isRecord(payload) && Array.isArray(payload.items) ? payload.items : [];
      return ParaItemSchema.array().parse(raw);
    },

    async upsertPara(body: UpsertParaRequest): Promise<ParaItem> {
      const payload = await request('/v1/para', { method: 'POST', body: JSON.stringify(body) });
      const parsed = ParaItemSchema.safeParse(isRecord(payload) ? payload.item : null);
      if (!parsed.success) throw new ApiError(502, 'Unexpected response from POST /v1/para.');
      return parsed.data;
    },

    async archivePara(id: string): Promise<void> {
      await request(`/v1/para/${encodeURIComponent(id)}/archive`, { method: 'POST' });
    },

    async reviewPara(id: string): Promise<void> {
      await request(`/v1/para/${encodeURIComponent(id)}/review`, { method: 'POST' });
    },

    async listBlocks(from: string, to: string): Promise<PlanBlockOccurrence[]> {
      const params = new URLSearchParams({ from, to });
      const payload = await request(`/v1/blocks?${params.toString()}`, { method: 'GET' });
      const raw = isRecord(payload) && Array.isArray(payload.blocks) ? payload.blocks : [];
      return raw.map(parseBlock).filter((b): b is PlanBlockOccurrence => b !== null);
    },

    async createBlock(body: CreateBlockRequest): Promise<PlanBlockOccurrence> {
      const payload = await request('/v1/blocks', {
        method: 'POST',
        body: JSON.stringify(body),
      });
      const block = isRecord(payload) ? parseBlock(payload.block) : null;
      if (!block) {
        throw new ApiError(502, 'Unexpected response from POST /v1/blocks.');
      }
      return block;
    },

    async patchBlock(id: string, body: PatchBlockRequest): Promise<PlanBlockOccurrence> {
      const payload = await request(`/v1/blocks/${encodeURIComponent(id)}`, {
        method: 'PATCH',
        body: JSON.stringify(body),
      });
      const block = isRecord(payload) ? parseBlock(payload.block) : null;
      if (!block) {
        throw new ApiError(502, 'Unexpected response from PATCH /v1/blocks.');
      }
      return block;
    },

    async removeBlock(id: string): Promise<void> {
      await request(`/v1/blocks/${encodeURIComponent(id)}/remove`, { method: 'POST' });
    },

    async skipBlock(id: string, date: string): Promise<void> {
      await request(`/v1/blocks/${encodeURIComponent(id)}/skip`, {
        method: 'POST',
        body: JSON.stringify({ date }),
      });
    },

    async listDeviceEvents(from: string, to: string): Promise<DeviceEventsResponse> {
      const params = new URLSearchParams({ from, to });
      try {
        const payload = await request(`/v1/calendar/device-events?${params.toString()}`, {
          method: 'GET',
        });
        if (!isRecord(payload)) return { calendars: [], events: [], lastSyncedAt: null };
        const calendars = Array.isArray(payload.calendars)
          ? payload.calendars.map(parseDeviceCalendar).filter((c): c is DeviceCalendar => c !== null)
          : [];
        const events = Array.isArray(payload.events)
          ? payload.events.map(parseDeviceEvent).filter((e): e is DeviceCalendarEvent => e !== null)
          : [];
        const lastSyncedAt =
          typeof payload.lastSyncedAt === 'string' ? payload.lastSyncedAt : null;
        return { calendars, events, lastSyncedAt };
      } catch (error) {
        if (error instanceof ApiError && error.isNotFound) {
          return { calendars: [], events: [], lastSyncedAt: null };
        }
        throw error;
      }
    },

    async listEventRequests(opts: {
      status?: EventRequestStatus;
      deviceId?: string;
      from?: string;
      to?: string;
    } = {}): Promise<CalendarEventRequest[]> {
      const params = new URLSearchParams();
      if (opts.status) params.set('status', opts.status);
      if (opts.deviceId) params.set('deviceId', opts.deviceId);
      if (opts.from) params.set('from', opts.from);
      if (opts.to) params.set('to', opts.to);
      const qs = params.toString();
      const payload = await request(`/v1/calendar/event-requests${qs ? `?${qs}` : ''}`, {
        method: 'GET',
      });
      const requests = parseEventRequestsResponse(payload);
      if (!requests) {
        throw new ApiError(502, 'Unexpected response from GET /v1/calendar/event-requests.');
      }
      return requests;
    },

    async putEventRequest(id: string, body: PutEventRequestBody): Promise<CalendarEventRequest> {
      const payload = await request(`/v1/calendar/event-requests/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      const req = isRecord(payload) ? parseEventRequest(payload.request) : null;
      if (!req) {
        throw new ApiError(502, 'Unexpected response from PUT /v1/calendar/event-requests.');
      }
      return req;
    },

    async cancelEventRequest(id: string): Promise<CalendarEventRequest> {
      const payload = await request(`/v1/calendar/event-requests/${encodeURIComponent(id)}`, {
        method: 'DELETE',
      });
      const req = isRecord(payload) ? parseEventRequest(payload.request) : null;
      if (!req) {
        throw new ApiError(502, 'Unexpected response from DELETE /v1/calendar/event-requests.');
      }
      return req;
    },

    async putEventPeople(body: {
      calendarKey: string;
      eventId: number;
      startIso: string;
      contactIds: string[];
    }): Promise<EventPerson[]> {
      const payload = await request('/v1/calendar/event-people', {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      if (!isRecord(payload) || !Array.isArray(payload.people)) {
        throw new ApiError(502, 'Unexpected response from PUT /v1/calendar/event-people.');
      }
      return parseEventPeople(payload.people);
    },

    async getTimeline(date: string): Promise<ActualBlock[]> {
      const params = new URLSearchParams({ date });
      const payload = await request(`/v1/activity/timeline?${params.toString()}`, {
        method: 'GET',
      });
      const blocks = parseTimeline(payload);
      if (!blocks) {
        throw new ApiError(502, 'Unexpected response from GET /v1/activity/timeline.');
      }
      return blocks;
    },

    async getHealthSummary(): Promise<BodySummary> {
      const payload = await request('/v1/health/summary', { method: 'GET' });
      const summary = parseBodySummary(payload);
      if (!summary) {
        throw new ApiError(200, 'Unexpected response from GET /v1/health/summary.');
      }
      return summary;
    },

    async getProfile(): Promise<ProfileView> {
      const payload = await request('/v1/profile', { method: 'GET' });
      const profile = parseProfileView(payload);
      if (!profile) {
        throw new ApiError(200, 'Unexpected response from GET /v1/profile.');
      }
      return profile;
    },

    async logWeight(body: WeightLogBody): Promise<void> {
      const payload = await request('/v1/health/weight', {
        method: 'POST',
        body: JSON.stringify(body),
      });
      if (!isRecord(payload) || !isRecord(payload.metric)) {
        throw new ApiError(200, 'Unexpected response from POST /v1/health/weight.');
      }
    },

    async listHabits(days = HABITS_DAYS): Promise<Habit[]> {
      const payload = await request(`/v1/habits?days=${encodeURIComponent(String(days))}`, {
        method: 'GET',
      });
      const habits = parseHabitsResponse(payload);
      if (!habits) {
        throw new ApiError(200, 'Unexpected response from GET /v1/habits.');
      }
      return habits;
    },

    async putHabit(id: string, body: UpsertHabitBody): Promise<Habit> {
      const payload = await request(`/v1/habits/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      const habit = parseHabitResponse(payload);
      if (!habit) {
        throw new ApiError(200, 'Unexpected response from PUT /v1/habits.');
      }
      return habit;
    },

    async deleteHabit(id: string): Promise<void> {
      await request(`/v1/habits/${encodeURIComponent(id)}`, { method: 'DELETE' });
    },

    async listGoals(): Promise<Goal[]> {
      const payload = await request('/v1/goals', { method: 'GET' });
      const goals = parseGoalsResponse(payload);
      if (!goals) throw new ApiError(200, 'Unexpected response from GET /v1/goals.');
      return goals;
    },

    async putGoal(id: string, body: UpsertGoalBody): Promise<Goal> {
      const payload = await request(`/v1/goals/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      const goal = parseGoalResponse(payload);
      if (!goal) throw new ApiError(200, 'Unexpected response from PUT /v1/goals.');
      return goal;
    },

    async completeGoal(id: string): Promise<Goal> {
      const payload = await request(`/v1/goals/${encodeURIComponent(id)}/complete`, {
        method: 'POST',
      });
      const goal = parseGoalResponse(payload);
      if (!goal) throw new ApiError(200, 'Unexpected response from POST /v1/goals/complete.');
      return goal;
    },

    async dropGoal(id: string): Promise<Goal> {
      const payload = await request(`/v1/goals/${encodeURIComponent(id)}/drop`, {
        method: 'POST',
      });
      const goal = parseGoalResponse(payload);
      if (!goal) throw new ApiError(200, 'Unexpected response from POST /v1/goals/drop.');
      return goal;
    },

    async reopenGoal(id: string): Promise<Goal> {
      const payload = await request(`/v1/goals/${encodeURIComponent(id)}/reopen`, {
        method: 'POST',
      });
      const goal = parseGoalResponse(payload);
      if (!goal) throw new ApiError(200, 'Unexpected response from POST /v1/goals/reopen.');
      return goal;
    },

    async deleteGoal(id: string): Promise<void> {
      await request(`/v1/goals/${encodeURIComponent(id)}`, { method: 'DELETE' });
    },

    async getMoneyMonth(month: string, space: string): Promise<MoneyMonth> {
      const params = new URLSearchParams({ month, space });
      const payload = await request(`/v1/money/month?${params.toString()}`, { method: 'GET' });
      const view = parseMoneyMonth(payload);
      if (!view) {
        throw new ApiError(200, 'Unexpected response from GET /v1/money/month.');
      }
      return view;
    },

    async setMoneyBudget(space: string, amountSatang: number): Promise<void> {
      await request(`/v1/money/budgets/${encodeURIComponent(space)}`, {
        method: 'PUT',
        body: JSON.stringify({ amountSatang }),
      });
    },

    async setMoneyRule(body: MoneyRuleBody): Promise<void> {
      await request('/v1/money/rules', { method: 'PUT', body: JSON.stringify(body) });
    },

    async setMoneyTransaction(id: string, body: MoneyOverrideBody): Promise<void> {
      await request(`/v1/money/transactions/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
    },

    async listContacts(): Promise<Contact[]> {
      const payload = await request('/v1/contacts', { method: 'GET' });
      const contacts = parseContactsResponse(payload);
      if (!contacts) throw new ApiError(200, 'Unexpected response from GET /v1/contacts.');
      return contacts;
    },

    async putContact(id: string, body: PutContactBody): Promise<Contact> {
      const payload = await request(`/v1/contacts/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      const contact = isRecord(payload) ? parseContact(payload.contact) : null;
      if (!contact) throw new ApiError(200, 'Unexpected response from PUT /v1/contacts.');
      return contact;
    },

    async deleteContact(id: string): Promise<void> {
      await request(`/v1/contacts/${encodeURIComponent(id)}`, { method: 'DELETE' });
    },

    async listOwes(contactId?: string): Promise<MoneyOwe[]> {
      const query = contactId ? `?contactId=${encodeURIComponent(contactId)}` : '';
      const payload = await request(`/v1/money/owes${query}`, { method: 'GET' });
      const owes = parseOwesResponse(payload);
      if (!owes) throw new ApiError(200, 'Unexpected response from GET /v1/money/owes.');
      return owes;
    },

    async putOwe(id: string, body: PutOweBody): Promise<MoneyOwe> {
      const payload = await request(`/v1/money/owes/${encodeURIComponent(id)}`, {
        method: 'PUT',
        body: JSON.stringify(body),
      });
      const owe = isRecord(payload) ? parseOwe(payload.owe) : null;
      if (!owe) throw new ApiError(200, 'Unexpected response from PUT /v1/money/owes.');
      return owe;
    },

    async deleteOwe(id: string): Promise<void> {
      await request(`/v1/money/owes/${encodeURIComponent(id)}`, { method: 'DELETE' });
    },
  };
}

export type EverythingApi = ReturnType<typeof createApiClient>;
