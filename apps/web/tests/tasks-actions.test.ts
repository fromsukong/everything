import { describe, expect, test } from 'bun:test';
import { type Task, TaskSchema } from '@everything/api-contract';
import { ApiError, type CreateTaskRequest, type EverythingApi } from '../src/lib/api';
import { type TaskActionState, createTaskActions } from '../src/lib/tasks/actions';
import { createTaskStore } from '../src/lib/tasks/store';

function task(id: string, overrides: Partial<Task> = {}): Task {
  return TaskSchema.parse({
    id,
    title: 'Invented task',
    notes: null,
    status: 'todo',
    priority: 3,
    estimateMinutes: null,
    paraItemId: 'p1',
    dueDate: null,
    rev: 1,
    updatedAt: '2027-01-01T00:00:00+00:00',
    ...overrides,
  });
}

const body: CreateTaskRequest = { id: 'new', title: 'Typed title', paraItemId: 'p1' };

function setup(api: Partial<EverythingApi>, server = new Map<string, Task>()) {
  const store = createTaskStore({
    fetchOne: async (id) => server.get(id) ?? null,
    onChange: () => {},
  });
  let state: TaskActionState = { failures: [], completed: null };
  const actions = createTaskActions({
    api: () => api as EverythingApi,
    store: () => store,
    onChange: (next) => {
      state = next;
    },
  });
  return { store, actions, state: () => state };
}

describe('task actions', () => {
  test('a failed add keeps what was typed and retries with the same id', async () => {
    const sent: CreateTaskRequest[] = [];
    let online = false;
    const { actions, store, state } = setup({
      createTask: async (request) => {
        sent.push(request);
        if (!online) throw new ApiError(0, 'Unable to reach server.', true);
        return task(request.id, { title: request.title });
      },
    });

    await actions.addTask(body);
    expect(store.tasks()).toEqual([]);
    expect(state().failures.map((f) => f.message)).toEqual([
      'Could not add “Typed title”. Unable to reach server. The change was rolled back.',
    ]);

    online = true;
    state().failures[0]?.retry?.();
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(state().failures).toEqual([]);
    expect(sent.map((r) => r.id)).toEqual(['new', 'new']);
    expect(store.tasks().map((t) => t.title)).toEqual(['Typed title']);
  });

  test('a lost response is not reported when the task turns out to be saved', async () => {
    const server = new Map<string, Task>();
    const { actions, state } = setup(
      {
        createTask: async (request) => {
          server.set(request.id, task(request.id, { title: request.title }));
          throw new ApiError(0, 'Connection timed out reaching server.', true);
        },
      },
      server,
    );
    await actions.addTask(body);
    expect(state().failures).toEqual([]);
  });

  test('completing offers an undo, and a refused completion takes it away', async () => {
    const { actions, store, state } = setup(
      {
        completeTask: async () => {
          throw new ApiError(403, 'forbidden');
        },
      },
      new Map([['a', task('a')]]),
    );
    store.applyFetched([task('a')], { since: 0, truncated: false, inScope: () => true });

    const pending = actions.toggleDone(task('a'));
    expect(state().completed).toEqual({ id: 'a', title: 'Invented task' });
    await pending;
    expect(state().completed).toBeNull();
    expect(state().failures[0]?.message).toContain('Your token lacks write:tasks');
    actions.reset();
    expect(state().failures).toEqual([]);
  });
});
