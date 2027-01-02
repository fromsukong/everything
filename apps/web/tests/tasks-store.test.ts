import { describe, expect, test } from 'bun:test';
import { type Task, TaskSchema } from '@everything/api-contract';
import { createTaskStore } from '../src/lib/tasks/store';

function task(id: string, overrides: Partial<Task> = {}): Task {
  return TaskSchema.parse({
    id,
    title: 'server title',
    notes: null,
    status: 'todo',
    priority: 3,
    estimateMinutes: null,
    paraItemId: null,
    dueDate: null,
    rev: 1,
    updatedAt: '2027-01-01T00:00:00+00:00',
    ...overrides,
  });
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function setup(initial: Task[], server = new Map(initial.map((t) => [t.id, t]))) {
  const store = createTaskStore({
    fetchOne: async (id) => server.get(id) ?? null,
    onChange: () => {},
  });
  store.applyFetched(initial, { since: 0, truncated: false, inScope: () => true });
  const title = (id: string): string | undefined => store.tasks().find((t) => t.id === id)?.title;
  return { store, server, title };
}

const rename = (to: string) => (current: Task | undefined) =>
  current ? { ...current, title: to } : undefined;

describe('task store', () => {
  test('shows a write at once and keeps the server row when it succeeds', async () => {
    const { store, title } = setup([task('a')]);
    const reply = deferred<Task[]>();
    const result = store.write({
      taskId: 'a',
      optimistic: rename('typed'),
      send: () => reply.promise,
    });
    expect(title('a')).toBe('typed');
    reply.resolve([task('a', { title: 'saved', rev: 2 })]);
    expect(await result).toEqual({ ok: true });
    expect(title('a')).toBe('saved');
  });

  test('rolls back a failed write and re-reads the task', async () => {
    const { store, server, title } = setup([task('a')]);
    server.set('a', task('a', { title: 'edited elsewhere', rev: 5 }));
    const result = await store.write({
      taskId: 'a',
      optimistic: rename('typed'),
      send: async () => {
        throw new Error('409');
      },
    });
    expect(result.ok).toBe(false);
    expect(title('a')).toBe('edited elsewhere');
    expect(store.version('a')).toEqual({ rev: 5, external: 1 });
  });

  test('removes an optimistic create that the server never got', async () => {
    const { store } = setup([]);
    await store.write({
      taskId: 'new',
      optimistic: (current) => current ?? task('new', { rev: 0 }),
      send: async () => {
        throw new Error('offline');
      },
    });
    expect(store.tasks()).toEqual([]);
  });

  test('sends writes to one task in order, each with the latest revision', async () => {
    const { store } = setup([task('a')]);
    const first = deferred<Task[]>();
    const sent: number[] = [];
    const one = store.write({
      taskId: 'a',
      optimistic: rename('one'),
      send: ({ rev }) => {
        sent.push(rev);
        return first.promise;
      },
    });
    const two = store.write({
      taskId: 'a',
      optimistic: rename('two'),
      send: async ({ rev }) => {
        sent.push(rev);
        return [task('a', { title: 'two', rev: 3 })];
      },
    });
    await Promise.resolve();
    expect(sent).toEqual([1]);
    first.resolve([task('a', { title: 'one', rev: 2 })]);
    await Promise.all([one, two]);
    expect(sent).toEqual([1, 2]);
  });

  test('sends the revision the user saw when someone else changed the task since', async () => {
    const { store } = setup([task('a')]);
    const seen = store.version('a');
    store.applyFetched([task('a', { title: 'elsewhere', rev: 4 })], {
      since: store.beginFetch(),
      truncated: false,
      inScope: () => true,
    });
    let sent = 0;
    await store.write({
      taskId: 'a',
      seen,
      optimistic: rename('typed'),
      send: async ({ rev }) => {
        sent = rev;
        return [];
      },
    });
    expect(sent).toBe(1);
  });

  test('a list response older than a write does not undo it', async () => {
    const { store, title } = setup([task('a')]);
    const since = store.beginFetch();
    await store.write({
      taskId: 'a',
      optimistic: rename('saved'),
      send: async () => [task('a', { title: 'saved', rev: 2 })],
    });
    await store.write({
      taskId: 'b',
      optimistic: (current) => current ?? task('b'),
      send: async () => [task('b', { title: 'made meanwhile' })],
    });
    store.applyFetched([task('a')], { since, truncated: false, inScope: () => true });
    expect(title('a')).toBe('saved');
    expect(title('b')).toBe('made meanwhile');
  });

  test('a list response drops rows that left its scope, unless it was truncated', () => {
    const { store } = setup([task('a'), task('b'), task('c', { status: 'done' })]);
    const inScope = (t: Task) => t.status === 'todo';
    store.applyFetched([task('a')], { since: 0, truncated: true, inScope });
    expect(store.tasks().map((t) => t.id)).toEqual(['a', 'b', 'c']);
    store.applyFetched([task('a')], { since: 0, truncated: false, inScope });
    expect(store.tasks().map((t) => t.id)).toEqual(['a', 'c']);
  });
});
