<script lang="ts">
  import type { Task } from '@everything/api-contract';
  import type { CalendarViewMode } from '$lib/types';
  import MiniMonth from './MiniMonth.svelte';

  interface Props {
    anchorDate: string;
    todayKey: string;
    view: CalendarViewMode;
    tasks: Task[];
    showAllCalendars: boolean;
    hasAnyCalendars: boolean;
    onCreate: () => void;
    onSelectDate: (dateKey: string) => void;
    onToggleAllCalendars: (next: boolean) => void;
    onTaskDragStart: (task: Task | null) => void;
    onTaskClick: (task: Task) => void;
  }

  let {
    anchorDate,
    todayKey,
    view,
    tasks,
    showAllCalendars,
    hasAnyCalendars,
    onCreate,
    onSelectDate,
    onToggleAllCalendars,
    onTaskDragStart,
    onTaskClick,
  }: Props = $props();

  function handleDragStart(event: DragEvent, task: Task): void {
    event.dataTransfer?.setData('application/x-everything-task', task.id);
    event.dataTransfer?.setData('text/plain', task.title);
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'copy';
    }
    onTaskDragStart(task);
  }
</script>

<aside class="sidebar" aria-label="Calendar controls and tasks">
  <button type="button" class="create-btn" onclick={onCreate} title="Create time block (c)">
    <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
      <path d="M10 4v12M4 10h12" stroke-linecap="round" />
    </svg>
    <span>Create</span>
  </button>

  <MiniMonth {anchorDate} {todayKey} {view} {onSelectDate} />

  <div class="divider"></div>

  <label class="toggle-row">
    <input
      type="checkbox"
      checked={showAllCalendars}
      onchange={(e) => onToggleAllCalendars(e.currentTarget.checked)}
    />
    <span class="toggle-text">All calendars</span>
    {#if !hasAnyCalendars}
      <span class="toggle-hint">none synced</span>
    {/if}
  </label>

  <div class="divider"></div>

  <section class="tasks-section" aria-label="Open tasks">
    <div class="tasks-header">
      <span>Open tasks</span>
      <span class="tasks-count tabular">{tasks.length}</span>
    </div>

    {#if tasks.length === 0}
      <p class="empty-tasks">No open tasks in this space.</p>
    {:else}
      <ul class="task-list">
        {#each tasks as task (task.id)}
          <li>
            <button
              type="button"
              class="task-card"
              draggable="true"
              ondragstart={(e) => handleDragStart(e, task)}
              ondragend={() => onTaskDragStart(null)}
              onclick={() => onTaskClick(task)}
              title="Drag onto the grid to schedule a block, or click to plan"
            >
              <span class="task-dot" aria-hidden="true"></span>
              <span class="task-title">{task.title}</span>
              {#if task.estimateMinutes}
                <span class="task-est tabular">{task.estimateMinutes}m</span>
              {/if}
            </button>
          </li>
        {/each}
      </ul>
    {/if}
  </section>
</aside>

<style>
  .sidebar {
    width: 248px;
    flex-shrink: 0;
    background: var(--bg);
    padding: 12px 12px 16px;
    display: flex;
    flex-direction: column;
    gap: 14px;
    overflow: hidden;
  }

  .create-btn {
    align-self: flex-start;
    height: 44px;
    padding: 0 20px 0 16px;
    border-radius: 16px;
    border: 1px solid var(--border-subtle);
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-sm);
    font-size: 14px;
    font-weight: 500;
    display: inline-flex;
    align-items: center;
    gap: 10px;
    cursor: pointer;
    transition: background 120ms ease, box-shadow 120ms ease;
  }

  .create-btn:hover {
    background: var(--surface-hover);
  }

  .create-btn svg {
    width: 20px;
    height: 20px;
    color: var(--accent);
  }

  .divider {
    height: 1px;
    background: var(--border-subtle);
    margin: 0 4px;
  }

  .toggle-row {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 4px 8px;
    font-size: 13px;
    color: var(--text-secondary);
    cursor: pointer;
    user-select: none;
    border-radius: 8px;
  }

  .toggle-row:hover {
    background: var(--surface-hover);
  }

  .toggle-row input[type='checkbox'] {
    accent-color: var(--accent);
    width: 15px;
    height: 15px;
    margin: 0;
    cursor: pointer;
  }

  .toggle-text {
    font-weight: 500;
    color: var(--text);
  }

  .toggle-hint {
    margin-left: auto;
    font-size: 11px;
    color: var(--text-muted);
  }

  .tasks-section {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .tasks-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 0 8px;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-muted);
    letter-spacing: 0.02em;
    text-transform: uppercase;
  }

  .tasks-count {
    font-size: 11px;
    font-weight: 500;
  }

  .empty-tasks {
    margin: 4px 8px;
    font-size: 12px;
    color: var(--text-muted);
  }

  .task-list {
    list-style: none;
    margin: 0;
    padding: 0 2px;
    overflow-y: auto;
    display: flex;
    flex-direction: column;
    gap: 3px;
  }

  .task-card {
    width: 100%;
    border: 1px solid transparent;
    background: transparent;
    border-radius: 8px;
    padding: 6px 8px;
    display: flex;
    align-items: center;
    gap: 8px;
    text-align: left;
    font-size: 13px;
    color: var(--text);
    cursor: grab;
  }

  .task-card:hover {
    background: var(--surface);
    border-color: var(--border-subtle);
  }

  .task-card:active {
    cursor: grabbing;
  }

  .task-dot {
    width: 7px;
    height: 7px;
    border-radius: 50%;
    border: 1.5px solid var(--text-muted);
    flex-shrink: 0;
  }

  .task-title {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .task-est {
    font-size: 11px;
    color: var(--text-muted);
    flex-shrink: 0;
  }
</style>
