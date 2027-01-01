<script lang="ts">
  import type { ParaItem, Task, TaskStatus } from '@everything/api-contract';
  import type { CreateTaskInput } from '../api';
  import { formatShortDate, priorityLabel, safeExternalHref, taskStatusLabel } from '../format';

  type StatusFilter = 'all' | 'inbox' | 'todo' | 'doing' | 'done';

  interface Props {
    tasks: Task[];
    paraItems: ParaItem[];
    canWrite: boolean;
    busyIds: string[];
    onCreateTask: (input: CreateTaskInput) => Promise<boolean>;
    onCompleteTask: (task: Task) => Promise<void>;
    onReopenTask: (task: Task) => Promise<void>;
    onMoveStatus: (task: Task, nextStatus: TaskStatus) => Promise<void>;
  }

  let {
    tasks,
    paraItems,
    canWrite,
    busyIds,
    onCreateTask,
    onCompleteTask,
    onReopenTask,
    onMoveStatus,
  }: Props = $props();

  const statusTabs: StatusFilter[] = ['all', 'inbox', 'todo', 'doing', 'done'];
  const movableStatuses: TaskStatus[] = ['inbox', 'todo', 'doing'];

  let statusFilter = $state<StatusFilter>('all');
  let paraFilter = $state<string>('');
  let title = $state('');
  let priority = $state(3);
  let selectedParaId = $state('');
  let newStatus = $state<TaskStatus>('todo');
  let creating = $state(false);

  const paraTitleById = $derived.by(() => {
    const map = new Map<string, string>();
    for (const item of paraItems) {
      map.set(item.id, item.title);
    }
    return map;
  });

  const activeParaOptions = $derived(
    paraItems.filter((item) => item.type !== 'archive' && item.status !== 'archived'),
  );

  const counts = $derived.by(() => {
    const result: Record<StatusFilter, number> = {
      all: 0,
      inbox: 0,
      todo: 0,
      doing: 0,
      done: 0,
    };
    for (const task of tasks) {
      if (paraFilter && task.paraItemId !== paraFilter) {
        continue;
      }
      if (task.status !== 'archived') {
        result.all += 1;
      }
      if (
        task.status === 'inbox' ||
        task.status === 'todo' ||
        task.status === 'doing' ||
        task.status === 'done'
      ) {
        result[task.status] += 1;
      }
    }
    return result;
  });

  const filteredTasks = $derived.by(() => {
    return tasks
      .filter((task) => {
        if (paraFilter && task.paraItemId !== paraFilter) {
          return false;
        }
        if (statusFilter === 'all') {
          return task.status !== 'archived';
        }
        return task.status === statusFilter;
      })
      .map((task) => ({
        task,
        busy: busyIds.includes(task.id),
        href: safeExternalHref(task.externalUrl),
        paraTitle: task.paraItemId ? paraTitleById.get(task.paraItemId) : undefined,
      }));
  });

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    const trimmed = title.trim();
    if (!trimmed || !canWrite) {
      return;
    }
    creating = true;
    try {
      const ok = await onCreateTask({
        title: trimmed,
        priority,
        status: newStatus,
        paraItemId: selectedParaId || null,
      });
      if (ok) {
        title = '';
      }
    } finally {
      creating = false;
    }
  }
</script>

<div class="tasks-stack">
  <section class="card form-card" aria-label="Add a task">
    <form class="add-form" onsubmit={handleSubmit}>
      <div class="field field-grow">
        <label for="task-title">New task</label>
        <input
          id="task-title"
          bind:value={title}
          type="text"
          maxlength={300}
          placeholder="What needs to move forward?"
          disabled={!canWrite || creating}
        />
      </div>
      <div class="field">
        <label for="task-priority">Priority</label>
        <select id="task-priority" bind:value={priority} disabled={!canWrite || creating}>
          <option value={1}>P1 · Urgent</option>
          <option value={2}>P2 · High</option>
          <option value={3}>P3 · Normal</option>
          <option value={4}>P4 · Low</option>
        </select>
      </div>
      <div class="field">
        <label for="task-status">Status</label>
        <select id="task-status" bind:value={newStatus} disabled={!canWrite || creating}>
          <option value="inbox">Inbox</option>
          <option value="todo">Todo</option>
          <option value="doing">Doing</option>
        </select>
      </div>
      <div class="field">
        <label for="task-para">PARA</label>
        <select id="task-para" bind:value={selectedParaId} disabled={!canWrite || creating}>
          <option value="">None</option>
          {#each activeParaOptions as item (item.id)}
            <option value={item.id}>{item.title}</option>
          {/each}
        </select>
      </div>
      <button type="submit" class="primary-btn submit-btn" disabled={!canWrite || creating || !title.trim()}>
        {creating ? 'Adding…' : 'Add task'}
      </button>
    </form>
  </section>

  <section class="card list-card" aria-label="Task list">
    <div class="toolbar">
      <div class="tabs" role="tablist" aria-label="Filter tasks by status">
        {#each statusTabs as tab (tab)}
          <button
            type="button"
            role="tab"
            aria-selected={statusFilter === tab}
            class={['tab-btn', { active: statusFilter === tab }]}
            onclick={() => (statusFilter = tab)}
          >
            <span>{tab === 'all' ? 'All' : taskStatusLabel(tab)}</span>
            <span class="tab-count tabular">{counts[tab]}</span>
          </button>
        {/each}
      </div>

      <div class="filter-group">
        <label for="para-filter" class="sr-only">Filter by PARA item</label>
        <select id="para-filter" bind:value={paraFilter}>
          <option value="">All PARA items</option>
          {#each paraItems as item (item.id)}
            <option value={item.id}>{item.title}</option>
          {/each}
        </select>
      </div>
    </div>

    {#if filteredTasks.length === 0}
      <p class="empty">No tasks match the current filter.</p>
    {:else}
      <ul class="task-list">
        {#each filteredTasks as row (row.task.id)}
          <li class={['task-item', { 'is-busy': row.busy }]}>
            <div class="task-head">
              <span
                class={`priority-dot p${row.task.priority}`}
                title={priorityLabel(row.task.priority)}
              ></span>
              <div class="task-body">
                <div class="title-line">
                  <span class={['task-title', { done: row.task.status === 'done' }]}>
                    {row.task.title}
                  </span>
                  {#if row.href}
                    <a
                      class="issue-pill mono"
                      href={row.href}
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      {row.task.externalId ?? 'GitHub issue'}
                    </a>
                  {/if}
                </div>
                {#if row.task.notes}
                  <p class="task-notes">{row.task.notes}</p>
                {/if}
                <div class="meta-row">
                  <span class="pill">{priorityLabel(row.task.priority)}</span>
                  <span class="pill status-pill">{taskStatusLabel(row.task.status)}</span>
                  {#if row.paraTitle}
                    <span class="pill">{row.paraTitle}</span>
                  {/if}
                  {#if row.task.dueDate}
                    <span class="pill tabular">Due {formatShortDate(row.task.dueDate)}</span>
                  {/if}
                  <span class="rev mono">rev {row.task.rev}</span>
                </div>
              </div>
            </div>

            <div class="actions">
              {#if row.task.status === 'done'}
                <button
                  type="button"
                  class="action-btn"
                  disabled={!canWrite || row.busy}
                  onclick={() => onReopenTask(row.task)}
                >
                  Reopen
                </button>
              {:else}
                {#each movableStatuses as target (target)}
                  {#if target !== row.task.status}
                    <button
                      type="button"
                      class="action-btn subtle"
                      disabled={!canWrite || row.busy}
                      onclick={() => onMoveStatus(row.task, target)}
                    >
                      Move to {taskStatusLabel(target)}
                    </button>
                  {/if}
                {/each}
                <button
                  type="button"
                  class="action-btn done-btn"
                  disabled={!canWrite || row.busy}
                  onclick={() => onCompleteTask(row.task)}
                >
                  Complete
                </button>
              {/if}
            </div>
          </li>
        {/each}
      </ul>
    {/if}
  </section>
</div>

<style>
  .tasks-stack {
    display: flex;
    flex-direction: column;
    gap: 16px;
  }

  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 16px 18px;
    box-shadow: var(--shadow-sm);
  }

  .add-form {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    align-items: flex-end;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 4px;
    min-width: 120px;
  }

  .field-grow {
    flex: 1 1 240px;
  }

  label {
    font-size: 11px;
    font-weight: 600;
    color: var(--text-secondary);
    text-transform: uppercase;
    letter-spacing: 0.04em;
  }

  input,
  select {
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 8px 10px;
    font-size: 13px;
  }

  input:disabled,
  select:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .primary-btn {
    border: 1px solid var(--accent);
    background: var(--accent);
    color: #ffffff;
    border-radius: var(--radius-sm);
    padding: 8px 14px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    height: 35px;
    white-space: nowrap;
  }

  .primary-btn:hover:not(:disabled) {
    background: var(--accent-hover);
  }

  .primary-btn:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }

  .toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    flex-wrap: wrap;
    gap: 10px;
    padding-bottom: 12px;
    border-bottom: 1px solid var(--border);
  }

  .tabs {
    display: flex;
    flex-wrap: wrap;
    gap: 4px;
    background: var(--surface-muted);
    padding: 3px;
    border-radius: 8px;
  }

  .tab-btn {
    border: none;
    background: transparent;
    padding: 5px 10px;
    border-radius: 6px;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
    cursor: pointer;
    display: inline-flex;
    align-items: center;
    gap: 5px;
  }

  .tab-btn.active {
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-sm);
  }

  .tab-count {
    font-size: 11px;
    color: var(--text-muted);
  }

  .empty {
    margin: 20px 0 8px;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
  }

  .task-list {
    list-style: none;
    margin: 0;
    padding: 0;
  }

  .task-item {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 12px;
    padding: 12px 0;
    border-top: 1px solid var(--border);
  }

  .task-item:first-child {
    border-top: none;
  }

  .task-item.is-busy {
    opacity: 0.65;
  }

  .task-head {
    display: flex;
    gap: 10px;
    align-items: flex-start;
    min-width: 0;
    flex: 1;
  }

  .priority-dot {
    width: 9px;
    height: 9px;
    border-radius: 999px;
    margin-top: 6px;
    flex-shrink: 0;
  }

  .p1 {
    background: #dc2626;
  }

  .p2 {
    background: #d97706;
  }

  .p3 {
    background: #059669;
  }

  .p4 {
    background: #a8a29e;
  }

  .task-body {
    display: flex;
    flex-direction: column;
    gap: 5px;
    min-width: 0;
    flex: 1;
  }

  .title-line {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
  }

  .task-title {
    font-size: 14px;
    font-weight: 500;
    word-break: break-word;
  }

  .task-title.done {
    text-decoration: line-through;
    color: var(--text-muted);
  }

  .task-notes {
    margin: 0;
    font-size: 12px;
    color: var(--text-secondary);
    white-space: pre-wrap;
    word-break: break-word;
  }

  .issue-pill {
    font-size: 11px;
    font-weight: 600;
    color: var(--accent);
    background: var(--accent-soft);
    border: 1px solid var(--accent-border);
    border-radius: 999px;
    padding: 1px 8px;
    text-decoration: none;
  }

  .issue-pill:hover {
    text-decoration: underline;
  }

  .meta-row {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
  }

  .pill {
    font-size: 11px;
    color: var(--text-secondary);
    background: var(--surface-muted);
    padding: 2px 7px;
    border-radius: 999px;
  }

  .status-pill {
    font-weight: 600;
  }

  .rev {
    font-size: 11px;
    color: var(--text-muted);
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    justify-content: flex-end;
    flex-shrink: 0;
  }

  .action-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface);
    color: var(--text);
    border-radius: var(--radius-sm);
    padding: 5px 9px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    white-space: nowrap;
  }

  .action-btn.subtle {
    background: var(--surface-subtle);
    color: var(--text-secondary);
    font-weight: 500;
  }

  .action-btn.done-btn {
    border-color: var(--accent-border);
    background: var(--accent-soft);
    color: var(--accent);
  }

  .action-btn:hover:not(:disabled) {
    border-color: var(--text-muted);
  }

  .action-btn:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }

  .sr-only {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }

  @media (max-width: 720px) {
    .task-item {
      flex-direction: column;
    }

    .actions {
      justify-content: flex-start;
    }
  }
</style>
