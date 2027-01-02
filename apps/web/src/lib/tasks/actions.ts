// The task writes every task list offers (add, complete, reopen, undo) and the notices for the
// ones that fail. A retry sends the same ids again, so nothing typed is lost or doubled.
import type { Task } from '@everything/api-contract';
import { ApiError, type CreateTaskRequest, type EverythingApi } from '../api';
import type { TaskStore, TaskWrite } from './store';
import { completeWrite, createWrite, reopenWrite } from './writes';

export interface Failure {
  key: number;
  message: string;
  retry?: () => void;
}

export interface TaskActionState {
  failures: Failure[];
  completed: { id: string; title: string } | null;
}

export interface TaskActionsOptions {
  api: () => EverythingApi | null;
  store: () => TaskStore | null;
  onChange: (state: TaskActionState) => void;
}

const UNDO_MS = 6_000;

export function describeTaskError(error: unknown): string {
  if (!(error instanceof ApiError)) return 'Something went wrong; the change was rolled back.';
  if (error.isForbidden) {
    return 'Your token lacks write:tasks. On the server run everything-server grant-scope <token-name> write:tasks.';
  }
  if (error.isConflict && error.message.startsWith('revision mismatch')) {
    return 'It was changed somewhere else, so it was reloaded and your change was not saved.';
  }
  if (error.isNetwork) return `${error.message} The change was rolled back.`;
  return `${error.message} (HTTP ${error.status}). The change was rolled back.`;
}

export function createTaskActions({ api, store, onChange }: TaskActionsOptions) {
  let failures: Failure[] = [];
  let completed: TaskActionState['completed'] = null;
  let completedTimer: ReturnType<typeof setTimeout> | null = null;
  let sequence = 0;

  const publish = (): void => onChange({ failures, completed });

  function dismiss(key: number): void {
    failures = failures.filter((failure) => failure.key !== key);
    publish();
  }

  function dismissAll(): void {
    failures = [];
    publish();
  }

  function addFailure(message: string, retry?: () => void): void {
    sequence += 1;
    const key = sequence;
    const retryOnce = retry
      ? () => {
          dismiss(key);
          retry();
        }
      : undefined;
    failures = [...failures, { key, message, retry: retryOnce }];
    publish();
  }

  /** Runs a write; a failure is shown with a Retry that sends the same ids again. */
  async function submit(write: TaskWrite, label: string): Promise<boolean> {
    const active = store();
    if (!active) return false;
    const result = await active.write(write);
    if (result.ok) return true;
    addFailure(`${label}. ${describeTaskError(result.error)}`, () => {
      void submit({ ...write, seen: undefined }, label);
    });
    return false;
  }

  async function addTask(body: CreateTaskRequest): Promise<void> {
    const client = api();
    const active = store();
    if (!client || !active) return;
    const result = await active.write(createWrite(client, body));
    // A lost response is not a lost task: if the re-read found it, it was saved.
    if (result.ok || active.tasks().some((task) => task.id === body.id)) return;
    addFailure(`Could not add “${body.title}”. ${describeTaskError(result.error)}`, () => {
      void addTask(body);
    });
  }

  function clearCompleted(): void {
    if (completedTimer !== null) globalThis.clearTimeout(completedTimer);
    completedTimer = null;
    if (completed === null) return;
    completed = null;
    publish();
  }

  async function toggleDone(task: Task): Promise<void> {
    const client = api();
    if (!client) return;
    if (task.status === 'done') {
      clearCompleted();
      await submit(reopenWrite(client, task.id), `Could not reopen “${task.title}”`);
      return;
    }
    clearCompleted();
    // A repeating task has already spawned its next occurrence, so it has no simple undo.
    if (!task.repeat) {
      completed = { id: task.id, title: task.title };
      completedTimer = globalThis.setTimeout(clearCompleted, UNDO_MS);
      publish();
    }
    const ok = await submit(
      completeWrite(client, task.id),
      `Could not complete “${task.title}”`,
    );
    if (!ok && completed?.id === task.id) clearCompleted();
  }

  function undoComplete(): void {
    const client = api();
    const target = completed;
    clearCompleted();
    if (client && target) {
      void submit(reopenWrite(client, target.id), `Could not reopen “${target.title}”`);
    }
  }

  /** For a new connection or a cleared one: nothing pending can be retried. */
  function reset(): void {
    clearCompleted();
    dismissAll();
  }

  return {
    addFailure,
    dismiss,
    dismissAll,
    submit,
    addTask,
    toggleDone,
    undoComplete,
    clearCompleted,
    reset,
  };
}
