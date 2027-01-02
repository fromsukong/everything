// Each task write as an optimistic change plus the request that confirms it. Ids are chosen
// before a write is built, so building it once and sending it again is a safe retry.
import type { Task, TaskItem } from '@everything/api-contract';
import type { CreateTaskRequest, EverythingApi, PatchTaskRequest } from '../api';
import type { TaskVersion, TaskWrite } from './store';

export type TaskFieldChanges = Omit<PatchTaskRequest, 'expectedRev'>;

function change(update: (task: Task) => Task): (task: Task | undefined) => Task | undefined {
  return (task) => (task ? update(task) : undefined);
}

export function createWrite(api: EverythingApi, body: CreateTaskRequest): TaskWrite {
  const nowIso = new Date().toISOString();
  const draft: Task = {
    id: body.id,
    title: body.title,
    notes: null,
    status: 'inbox',
    priority: 3,
    estimateMinutes: null,
    paraItemId: body.paraItemId ?? null,
    dueDate: body.dueDate ?? null,
    plannedDate: body.plannedDate ?? null,
    plannedTime: body.plannedTime ?? null,
    notify: body.notify ?? true,
    repeat: body.repeat ?? null,
    items: (body.items ?? []).map((item, position) => ({ ...item, position, done: false })),
    rev: 0,
    createdAt: nowIso,
    updatedAt: nowIso,
  };
  return {
    taskId: body.id,
    optimistic: (task) => task ?? draft,
    send: async () => [await api.createTask(body)],
  };
}

export function editWrite(
  api: EverythingApi,
  id: string,
  changes: TaskFieldChanges,
  seen?: TaskVersion,
): TaskWrite {
  return {
    taskId: id,
    seen,
    optimistic: change((task) => ({ ...task, ...changes })),
    send: async ({ rev }) => [await api.patchTask(id, { ...changes, expectedRev: rev })],
  };
}

/** Sets the plan date, and the reminder time when `plannedTime` is given. Needs no revision. */
export function rescheduleWrite(
  api: EverythingApi,
  id: string,
  body: { plannedDate: string; plannedTime?: string | null },
): TaskWrite {
  return {
    taskId: id,
    optimistic: change((task) => ({ ...task, ...body })),
    send: async () => [await api.rescheduleTask(id, body)],
  };
}

export function completeWrite(api: EverythingApi, id: string): TaskWrite {
  const completedAt = new Date().toISOString();
  return {
    taskId: id,
    optimistic: change((task) => ({ ...task, status: 'done', completedAt })),
    send: async ({ confirmed }) => {
      const result = await api.completeTask(id);
      const done: Task[] = confirmed
        ? [{ ...confirmed, status: 'done', completedAt, rev: result.rev }]
        : [];
      if (result.nextTaskId) {
        // The completion is saved either way; a refresh picks the next occurrence up later.
        const next = await api.getTask(result.nextTaskId).catch(() => null);
        if (next) done.push(next);
      }
      return done;
    },
  };
}

export function reopenWrite(api: EverythingApi, id: string): TaskWrite {
  return {
    taskId: id,
    optimistic: change((task) => ({ ...task, status: 'todo', completedAt: undefined })),
    send: async ({ confirmed, rev }) => {
      const next = await api.reopenTask(id, rev);
      return confirmed
        ? [{ ...confirmed, status: 'todo', completedAt: undefined, rev: next }]
        : [];
    },
  };
}

export function addItemWrite(
  api: EverythingApi,
  id: string,
  item: { id: string; title: string },
): TaskWrite {
  return {
    taskId: id,
    optimistic: change((task) => {
      if (task.items.some((existing) => existing.id === item.id)) return task;
      const position = Math.max(-1, ...task.items.map((existing) => existing.position)) + 1;
      return { ...task, items: [...task.items, { ...item, position, done: false }] };
    }),
    send: async () => [await api.addTaskItem(id, item)],
  };
}

export function tickItemWrite(
  api: EverythingApi,
  id: string,
  itemId: string,
  done: boolean,
): TaskWrite {
  const tick = (item: TaskItem): TaskItem => (item.id === itemId ? { ...item, done } : item);
  return {
    taskId: id,
    optimistic: change((task) => ({ ...task, items: task.items.map(tick) })),
    send: async () => [await api.patchTaskItem(id, itemId, { done })],
  };
}

export function removeItemWrite(api: EverythingApi, id: string, itemId: string): TaskWrite {
  return {
    taskId: id,
    optimistic: change((task) => ({
      ...task,
      items: task.items.filter((item) => item.id !== itemId),
    })),
    send: async () => [await api.removeTaskItem(id, itemId)],
  };
}
