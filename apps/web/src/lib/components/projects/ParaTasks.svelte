<script lang="ts">
  import type { ParaItem, Task } from '@everything/api-contract';
  import type { CreateTaskRequest } from '$lib/api';
  import QuickAdd from '$lib/components/tasks/QuickAdd.svelte';
  import TaskRow from '$lib/components/tasks/TaskRow.svelte';
  import { type TaskSection } from '$lib/tasks/rules';

  interface Props {
    item: ParaItem;
    sections: TaskSection[];
    view: 'open' | 'done';
    todayKey: string;
    selectedTaskId: string | null;
    /** Null when a task cannot be added here. */
    onAdd: ((body: CreateTaskRequest) => void) | null;
    /** The list has arrived, so an empty one can be called empty. */
    loaded: boolean;
    loading: boolean;
    /** Why the list is missing or stale. */
    problem: string | null;
    truncated: boolean;
    onChangeView: (view: 'open' | 'done') => void;
    onSelect: (id: string) => void;
    onToggleDone: (task: Task) => void;
  }

  let {
    item,
    sections,
    view,
    todayKey,
    selectedTaskId,
    onAdd,
    loaded,
    loading,
    problem,
    truncated,
    onChangeView,
    onSelect,
    onToggleDone,
  }: Props = $props();

  let quickAdd = $state<QuickAdd | null>(null);

  export function focus(): void {
    quickAdd?.focus();
  }
</script>

<section class="tasks" aria-label="Tasks">
  <div class="head">
    <h3>Tasks</h3>
    <div class="view-switch" role="group" aria-label="Task view">
      {#each [['open', 'Open'], ['done', 'Done']] as const as [key, label] (key)}
        <button
          type="button"
          class={{ active: view === key }}
          aria-pressed={view === key}
          onclick={() => onChangeView(key)}
        >
          {label}
        </button>
      {/each}
    </div>
  </div>

  {#if view === 'open' && onAdd}
    <QuickAdd
      bind:this={quickAdd}
      {todayKey}
      projects={[]}
      spaceProjectId={item.id}
      fixedSpace
      {onAdd}
    />
  {/if}

  {#if problem}
    <p class="problem" role="alert">{problem}</p>
  {/if}

  {#each sections as section (section.key)}
    <section aria-label={section.title}>
      <h4 class={{ late: section.key === 'overdue' }}>
        {section.title}
        <span class="count tabular">{section.tasks.length}</span>
      </h4>
      <ul>
        {#each section.tasks as task (task.id)}
          <TaskRow
            {task}
            {todayKey}
            spaceLabel={null}
            linkIssue
            selected={task.id === selectedTaskId}
            onSelect={() => onSelect(task.id)}
            onToggleDone={() => onToggleDone(task)}
          />
        {/each}
      </ul>
    </section>
  {:else}
    {#if loaded}
      <p class="empty">{view === 'done' ? 'Nothing done yet.' : 'No open tasks.'}</p>
    {:else if loading}
      <p class="empty" role="status">Loading…</p>
    {/if}
  {/each}

  {#if truncated}
    <p class="empty">The server returns at most 200 tasks per status, so some are not shown here.</p>
  {/if}
</section>

<style>
  .tasks {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }

  h3,
  h4 {
    margin: 0;
    font-weight: 600;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  h3 {
    padding: 0 4px;
    font-size: 12px;
    letter-spacing: 0.04em;
  }

  h4 {
    display: flex;
    align-items: baseline;
    gap: 8px;
    margin-bottom: 6px;
    padding: 0 14px;
    font-size: 12px;
    letter-spacing: 0.02em;
  }

  h4.late {
    color: var(--danger);
  }

  .count {
    font-size: 11px;
    font-weight: 500;
  }

  .view-switch {
    display: inline-flex;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    padding: 2px;
  }

  .view-switch button {
    height: 26px;
    padding: 0 12px;
    border: none;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .view-switch button.active {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  ul {
    list-style: none;
    margin: 0;
    padding: 0;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    overflow: hidden;
  }

  .empty,
  .problem {
    margin: 4px 0;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
  }

  .problem {
    padding: 8px 12px;
    border: 1px solid var(--danger-border);
    border-radius: 12px;
    background: var(--danger-soft);
    color: var(--danger);
    text-align: left;
  }
</style>
