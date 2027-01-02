// Server-authoritative task state. Confirmed rows only ever come from the server; a write in
// flight is an overlay on top of them, so a failure rolls back by dropping the overlay.
import type { Task } from '@everything/api-contract';

export interface TaskVersion {
  rev: number;
  /** Counts the times this task was found changed by someone else. */
  external: number;
}

export interface TaskWrite {
  taskId: string;
  /** Must be safe to apply twice, because a refresh may already contain the change. */
  optimistic: (task: Task | undefined) => Task | undefined;
  /** Resolves to the confirmed rows. `rev` is the value to send as `expectedRev`. */
  send: (context: { confirmed: Task | undefined; rev: number }) => Promise<Task[]>;
  /** The version the user was looking at, when it was read before this call. */
  seen?: TaskVersion;
}

export type WriteResult = { ok: true } | { ok: false; error: unknown };

export interface TaskStoreOptions {
  /** Re-reads one task after a failed write; `null` means it does not exist. */
  fetchOne: (id: string) => Promise<Task | null>;
  onChange: () => void;
}

export function createTaskStore({ fetchOne, onChange }: TaskStoreOptions) {
  const confirmed = new Map<string, Task>();
  const pending = new Set<TaskWrite>();
  const queues = new Map<string, Promise<unknown>>();
  const writtenAt = new Map<string, number>();
  const external = new Map<string, number>();
  let sequence = 0;

  function noteExternal(next: Task): void {
    const previous = confirmed.get(next.id);
    if (previous && next.rev > previous.rev) {
      external.set(next.id, (external.get(next.id) ?? 0) + 1);
    }
  }

  function version(id: string): TaskVersion {
    return { rev: confirmed.get(id)?.rev ?? 0, external: external.get(id) ?? 0 };
  }

  function isPending(id: string): boolean {
    for (const write of pending) if (write.taskId === id) return true;
    return false;
  }

  function tasks(): Task[] {
    const view = new Map(confirmed);
    for (const write of pending) {
      const next = write.optimistic(view.get(write.taskId));
      if (next) view.set(write.taskId, next);
      else view.delete(write.taskId);
    }
    return [...view.values()];
  }

  /** Call before a list request and pass the result to `applyFetched`. */
  function beginFetch(): number {
    return sequence;
  }

  /**
   * Replaces the confirmed rows that `inScope` covers with a list response. Rows written since
   * the request started, or being written now, keep the local copy. A truncated response only
   * adds and updates, because a missing row may simply not have fitted.
   */
  function applyFetched(
    fetched: readonly Task[],
    options: { since: number; inScope: (task: Task) => boolean; truncated: boolean },
  ): void {
    const isNewer = (id: string): boolean =>
      isPending(id) || (writtenAt.get(id) ?? 0) > options.since;
    const ids = new Set(fetched.map((task) => task.id));
    if (!options.truncated) {
      for (const task of [...confirmed.values()]) {
        if (options.inScope(task) && !ids.has(task.id) && !isNewer(task.id)) {
          confirmed.delete(task.id);
        }
      }
    }
    for (const task of fetched) {
      if (isNewer(task.id)) continue;
      noteExternal(task);
      confirmed.set(task.id, task);
    }
    onChange();
  }

  async function resync(id: string): Promise<void> {
    try {
      const task = await fetchOne(id);
      if (task) {
        noteExternal(task);
        confirmed.set(id, task);
      } else {
        confirmed.delete(id);
      }
      writtenAt.set(id, ++sequence);
      onChange();
    } catch {
      // Still unreachable; the next refresh brings the row up to date.
    }
  }

  async function run(write: TaskWrite, seen: TaskVersion): Promise<WriteResult> {
    try {
      const current = confirmed.get(write.taskId);
      // Send our own latest revision, unless someone else changed the task since the user
      // looked: then the stale one makes the server refuse to overwrite that change.
      const changedElsewhere = seen.external !== (external.get(write.taskId) ?? 0);
      const rev = changedElsewhere || !current ? seen.rev : current.rev;
      const rows = await write.send({ confirmed: current, rev });
      for (const task of rows) {
        confirmed.set(task.id, task);
        writtenAt.set(task.id, ++sequence);
      }
      pending.delete(write);
      onChange();
      return { ok: true };
    } catch (error) {
      pending.delete(write);
      onChange();
      await resync(write.taskId);
      return { ok: false, error };
    }
  }

  /** Shows the change at once and sends it after earlier writes to the same task. */
  function write(next: TaskWrite): Promise<WriteResult> {
    const seen = next.seen ?? version(next.taskId);
    pending.add(next);
    onChange();
    const previous = queues.get(next.taskId) ?? Promise.resolve();
    const result = previous.then(() => run(next, seen));
    queues.set(next.taskId, result);
    return result;
  }

  return { tasks, version, beginFetch, applyFetched, write };
}

export type TaskStore = ReturnType<typeof createTaskStore>;
