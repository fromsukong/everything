<script lang="ts">
  import type { ParaItem, Task } from '@everything/api-contract';
  import type { BlockEditScope, PopoverState, RepeatChoice } from '$lib/types';

  interface Props {
    popover: PopoverState;
    openTasks: Task[];
    projects: ParaItem[];
    areas: ParaItem[];
    onClose: () => void;
    onSave: (next: PopoverState) => void;
    onDelete: (existing: NonNullable<PopoverState['existing']>, scope: BlockEditScope) => void;
  }

  let { popover, openTasks, projects, areas, onClose, onSave, onDelete }: Props = $props();

  let title = $state('');
  let taskId = $state<string>('');
  let paraItemId = $state<string>('');
  let date = $state('');
  let startTime = $state('09:00');
  let endTime = $state('10:00');
  let repeat = $state<RepeatChoice>('once');
  let scope = $state<BlockEditScope>('this');
  let validationError = $state('');
  let titleInput = $state<HTMLInputElement | null>(null);

  const isRepeatingEdit = $derived(popover.mode === 'edit' && popover.existing?.repeat !== null);

  $effect(() => {
    title = popover.title;
    taskId = popover.taskId ?? '';
    paraItemId = popover.paraItemId ?? '';
    date = popover.date;
    startTime = popover.startTime;
    endTime = popover.endTime;
    repeat = popover.repeat;
    scope = popover.scope;
    validationError = '';
  });

  $effect(() => {
    if (titleInput) {
      titleInput.focus();
      titleInput.select();
    }
  });

  const popoverStyle = $derived.by(() => {
    const width = 340;
    const estHeight = isRepeatingEdit ? 430 : 380;
    const vw = typeof window !== 'undefined' ? window.innerWidth : 1280;
    const vh = typeof window !== 'undefined' ? window.innerHeight : 800;
    let left = popover.anchor.x + 12;
    if (left + width > vw - 16) {
      left = Math.max(16, popover.anchor.x - width - 12);
    }
    const top = Math.max(66, Math.min(vh - estHeight - 16, popover.anchor.y - 24));
    return `left: ${Math.round(left)}px; top: ${Math.round(top)}px;`;
  });

  function handleTaskPick(nextTaskId: string): void {
    taskId = nextTaskId;
    if (!nextTaskId) return;
    const picked = openTasks.find((t) => t.id === nextTaskId);
    if (!picked) return;
    if (!title.trim()) {
      title = picked.title;
    }
    if (!paraItemId && picked.paraItemId) {
      paraItemId = picked.paraItemId;
    }
  }

  function handleSubmit(event: SubmitEvent): void {
    event.preventDefault();
    if (!title.trim()) {
      validationError = 'Enter a title or pick a task.';
      return;
    }
    if (endTime <= startTime) {
      validationError = 'End time must be after start time.';
      return;
    }
    onSave({
      ...popover,
      title: title.trim(),
      taskId: taskId || null,
      paraItemId: paraItemId || null,
      date,
      startTime,
      endTime,
      repeat,
      scope,
    });
  }
</script>

<div
  class="popover-backdrop"
  role="presentation"
  onclick={(e) => {
    if (e.target === e.currentTarget) onClose();
  }}
>
  <div
    class="popover"
    style={popoverStyle}
    role="dialog"
    aria-modal="true"
    aria-label={popover.mode === 'create' ? 'Create time block' : 'Edit time block'}
  >
  <form class="popover-form" onsubmit={handleSubmit}>
    <div class="popover-head">
      <span class="popover-heading">
        {popover.mode === 'create' ? 'New time block' : 'Edit time block'}
      </span>
      <button type="button" class="close-btn" aria-label="Close" onclick={onClose}>×</button>
    </div>

    {#if isRepeatingEdit}
      <fieldset class="scope-box">
        <legend>Repeating block</legend>
        <label class={['scope-opt', { active: scope === 'this' }]}>
          <input type="radio" name="repeat-scope" value="this" bind:group={scope} />
          <span>This event</span>
        </label>
        <label class={['scope-opt', { active: scope === 'all' }]}>
          <input type="radio" name="repeat-scope" value="all" bind:group={scope} />
          <span>All events</span>
        </label>
      </fieldset>
    {/if}

    <input
      bind:this={titleInput}
      class="title-input"
      type="text"
      bind:value={title}
      placeholder="Add title"
      aria-label="Title"
      maxlength="200"
    />

    <div class="field">
      <label for="bp-task">Open task</label>
      <select
        id="bp-task"
        value={taskId}
        onchange={(e) => handleTaskPick(e.currentTarget.value)}
      >
        <option value="">None</option>
        {#each openTasks as task (task.id)}
          <option value={task.id}>{task.title}</option>
        {/each}
      </select>
    </div>

    <div class="field-row">
      <div class="field">
        <label for="bp-date">Date</label>
        <input id="bp-date" type="date" bind:value={date} required />
      </div>
      <div class="field">
        <label for="bp-repeat">Repeat</label>
        <select id="bp-repeat" bind:value={repeat}>
          <option value="once">Once</option>
          <option value="daily">Daily</option>
          <option value="weekdays">Weekdays</option>
          <option value="weekly">Weekly</option>
        </select>
      </div>
    </div>

    <div class="field-row">
      <div class="field">
        <label for="bp-start">Start (+07:00)</label>
        <input id="bp-start" class="tabular" type="time" step="900" bind:value={startTime} required />
      </div>
      <div class="field">
        <label for="bp-end">End (+07:00)</label>
        <input id="bp-end" class="tabular" type="time" step="900" bind:value={endTime} required />
      </div>
    </div>

    <div class="field">
      <label for="bp-para">Project or area</label>
      <select id="bp-para" bind:value={paraItemId}>
        <option value="">Personal (none)</option>
        {#if projects.length > 0}
          <optgroup label="Projects">
            {#each projects as p (p.id)}
              <option value={p.id}>{p.title}</option>
            {/each}
          </optgroup>
        {/if}
        {#if areas.length > 0}
          <optgroup label="Areas">
            {#each areas as a (a.id)}
              <option value={a.id}>{a.title}</option>
            {/each}
          </optgroup>
        {/if}
      </select>
    </div>

    {#if validationError}
      <p class="err-msg" role="alert">{validationError}</p>
    {/if}

    <div class="actions">
      {#if popover.mode === 'edit' && popover.existing}
        <button
          type="button"
          class="delete-btn"
          onclick={() => {
            if (popover.existing) onDelete(popover.existing, scope);
          }}
        >
          Delete
        </button>
      {:else}
        <span></span>
      {/if}
      <div class="right-actions">
        <button type="button" class="ghost-btn" onclick={onClose}>Cancel</button>
        <button type="submit" class="save-btn">Save</button>
      </div>
    </div>
  </form>
  </div>
</div>

<style>
  .popover-backdrop {
    position: fixed;
    inset: 0;
    z-index: 40;
    background: transparent;
  }

  .popover {
    position: fixed;
    width: 340px;
    max-width: calc(100vw - 24px);
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 16px;
    box-shadow: var(--shadow-popover);
    padding: 14px 16px 16px;
  }

  .popover-form {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .popover-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .popover-heading {
    font-size: 12px;
    font-weight: 600;
    color: var(--text-muted);
    letter-spacing: 0.02em;
    text-transform: uppercase;
  }

  .close-btn {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 20px;
    line-height: 1;
    width: 28px;
    height: 28px;
    border-radius: 50%;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .close-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .scope-box {
    border: 1px solid var(--border-subtle);
    background: var(--surface-subtle);
    border-radius: 10px;
    padding: 6px 8px 8px;
    margin: 0;
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 6px;
  }

  .scope-box legend {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    padding: 0 4px;
  }

  .scope-opt {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    padding: 5px 8px;
    border-radius: 7px;
    border: 1px solid transparent;
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
    cursor: pointer;
  }

  .scope-opt.active {
    background: var(--accent-soft);
    border-color: var(--accent);
    color: var(--accent-text);
  }

  .scope-opt input {
    margin: 0;
    accent-color: var(--accent);
  }

  .title-input {
    border: none;
    border-bottom: 2px solid var(--border);
    background: transparent;
    padding: 6px 2px;
    font-size: 17px;
    font-weight: 500;
    color: var(--text);
  }

  .title-input:focus {
    outline: none;
    border-bottom-color: var(--accent);
  }

  .field-row {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 8px;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 3px;
    min-width: 0;
  }

  .field label {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
  }

  .field input,
  .field select {
    height: 32px;
    padding: 0 8px;
    border-radius: 8px;
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    font-size: 13px;
    min-width: 0;
  }

  .err-msg {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    border-radius: 8px;
    padding: 6px 9px;
  }

  .actions {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-top: 4px;
  }

  .right-actions {
    display: flex;
    gap: 8px;
  }

  .save-btn {
    height: 34px;
    padding: 0 18px;
    border: none;
    border-radius: 999px;
    background: var(--accent);
    color: var(--surface);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .save-btn:hover {
    background: var(--accent-hover);
  }

  .ghost-btn {
    height: 34px;
    padding: 0 12px;
    border: 1px solid transparent;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .ghost-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .delete-btn {
    height: 34px;
    padding: 0 12px;
    border: 1px solid var(--danger-border);
    border-radius: 999px;
    background: var(--danger-soft);
    color: var(--danger);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }
</style>
