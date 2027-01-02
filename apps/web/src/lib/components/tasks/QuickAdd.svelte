<script lang="ts">
  import type { ParaItem, TaskRepeat } from '@everything/api-contract';
  import type { CreateTaskRequest } from '$lib/api';
  import { addDays } from '$lib/bkk';
  import { parseQuickAdd, relativeDateLabel } from '$lib/tasks/rules';
  import TimeField24 from '../TimeField24.svelte';
  import PickerInput from './PickerInput.svelte';

  interface Props {
    todayKey: string;
    projects: ParaItem[];
    /** The project of the space being viewed, or null for Personal and All. */
    spaceProjectId: string | null;
    /** Hides the space picker: every task goes to `spaceProjectId`. */
    fixedSpace?: boolean;
    onAdd: (body: CreateTaskRequest) => void;
  }

  let { todayKey, projects, spaceProjectId, fixedSpace = false, onAdd }: Props = $props();

  let text = $state('');
  let pickedProject = $state<string | null>(null);
  let planDate = $state('');
  let dueDate = $state('');
  let time = $state('');
  let timeText = $state('');
  let timeValid = $state(true);
  let timeError = $state('');
  let repeat = $state<TaskRepeat | ''>('');
  let notify = $state(true);
  let open = $state(false);
  let input = $state<HTMLInputElement | null>(null);
  let form = $state<HTMLFormElement | null>(null);
  let timeField = $state<{ reset: (next?: string) => void } | null>(null);

  const projectId = $derived(pickedProject ?? spaceProjectId ?? '');
  const draft = $derived(parseQuickAdd(text, todayKey, planDate || null));
  const planned = $derived(draft?.plannedDate ?? (planDate || (repeat ? todayKey : null)));
  const hasOptions = $derived(
    Boolean(planDate || dueDate || time || timeText.trim() || repeat || !notify),
  );

  // A space change starts over from that space.
  $effect(() => {
    void spaceProjectId;
    pickedProject = null;
  });

  export function focus(): void {
    input?.focus();
  }

  function resetOptions(): void {
    planDate = '';
    dueDate = '';
    time = '';
    timeText = '';
    timeValid = true;
    timeError = '';
    timeField?.reset('');
    repeat = '';
    notify = true;
  }

  function reset(): void {
    text = '';
    resetOptions();
  }

  function handleSubmit(event: SubmitEvent): void {
    event.preventDefault();
    if (!draft) return;
    if (timeText.trim() && !timeValid) {
      timeError = 'Enter a valid 24-hour reminder time (HH:mm).';
      return;
    }
    timeError = '';
    onAdd({
      id: crypto.randomUUID(),
      title: draft.title,
      paraItemId: projectId || null,
      plannedDate: planned,
      plannedTime: time || null,
      dueDate: dueDate || null,
      repeat: repeat || null,
      notify,
      items: draft.items.map((title) => ({ id: crypto.randomUUID(), title })),
    });
    reset();
    input?.focus();
  }

  // Collapsing on blur would move the list between mouse-down and mouse-up and swallow the
  // click, so the options close only after a finished click elsewhere, or on Escape.
  function collapse(): void {
    if (!text.trim() && !hasOptions) open = false;
  }

  function handleWindowClick(event: MouseEvent): void {
    if (form && !event.composedPath().includes(form)) collapse();
  }
</script>

<svelte:window onclick={handleWindowClick} />

<!-- svelte-ignore a11y_no_noninteractive_element_interactions (Escape from any field inside) -->
<form
  bind:this={form}
  class="quick-add"
  onsubmit={handleSubmit}
  onfocusin={() => (open = true)}
  onkeydown={(e) => {
    if (e.key === 'Escape') collapse();
  }}
>
  <div class="line">
    <input
      bind:this={input}
      bind:value={text}
      type="text"
      class="title-input"
      aria-label="New task"
      placeholder="Add a task…  (or groceries: milk, eggs)"
      maxlength="2000"
      autocomplete="off"
    />
    <button type="submit" class="add" disabled={!draft}>Add</button>
  </div>

  {#if open || text.trim() || hasOptions}
    <div class="options">
      {#if !fixedSpace}
        <label class="option">
          <span>Space</span>
          <select value={projectId} onchange={(e) => (pickedProject = e.currentTarget.value)}>
            <option value="">Personal</option>
            {#each projects as project (project.id)}
              <option value={project.id}>{project.title}</option>
            {/each}
          </select>
        </label>
      {/if}
      <label class="option">
        <span>Plan</span>
        <PickerInput type="date" value={planDate} oninput={(e) => (planDate = e.currentTarget.value)} />
      </label>
      <button type="button" class="quick" onclick={() => (planDate = todayKey)}>Today</button>
      <button type="button" class="quick" onclick={() => (planDate = addDays(todayKey, 1))}>
        Tomorrow
      </button>
      <label class="option">
        <span>Deadline</span>
        <PickerInput type="date" value={dueDate} oninput={(e) => (dueDate = e.currentTarget.value)} />
      </label>
      <label class="option">
        <span>Remind at</span>
        <TimeField24
          bind:this={timeField}
          compact
          value={time}
          invalid={Boolean(timeText.trim()) && !timeValid}
          onValueChange={(next, meta) => {
            timeText = meta.text;
            timeValid = meta.valid;
            time = meta.valid ? next : '';
            if (meta.valid) timeError = '';
          }}
          onCommit={(next) => {
            time = next;
            timeText = next;
            timeValid = true;
            timeError = '';
          }}
        />
      </label>
      <label class="option">
        <span>Repeat</span>
        <select bind:value={repeat}>
          <option value="">Off</option>
          <option value="daily">Daily</option>
          <option value="weekly">Weekly</option>
          <option value="monthly">Monthly</option>
        </select>
      </label>
      <label class="option check">
        <input type="checkbox" bind:checked={notify} />
        <span>Alert on phone</span>
      </label>
      {#if hasOptions}
        <button type="button" class="quick" onclick={resetOptions}>
          Reset
        </button>
      {/if}
    </div>
  {/if}

  {#if timeError}
    <p class="time-err" role="alert">{timeError}</p>
  {/if}

  {#if draft && (planned || draft.items.length > 0 || draft.title !== text.trim())}
    <p class="preview" aria-live="polite">
      <strong>{draft.title}</strong>
      {#if planned}<span>· plan {relativeDateLabel(planned, todayKey)}</span>{/if}
      {#if draft.items.length > 0}<span>· {draft.items.length} items: {draft.items.join(', ')}</span>{/if}
    </p>
  {/if}
</form>

<style>
  .quick-add {
    display: flex;
    flex-direction: column;
    gap: 8px;
    padding: 8px 10px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 16px;
    box-shadow: var(--shadow-sm);
  }

  .quick-add:focus-within {
    border-color: var(--accent);
  }

  .line {
    display: flex;
    gap: 8px;
  }

  .title-input {
    flex: 1;
    min-width: 0;
    height: 34px;
    border: none;
    background: transparent;
    padding: 0 8px;
    font-size: 15px;
  }

  /* The card's accent border is the focus ring for this borderless field. */
  .title-input:focus-visible {
    outline: none;
  }

  .add {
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

  .add:disabled {
    opacity: 0.45;
    cursor: default;
  }

  .options {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px 10px;
    padding: 8px 4px 2px;
    border-top: 1px solid var(--border-subtle);
  }

  .option {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    font-size: 12px;
    color: var(--text-muted);
  }

  .option select {
    height: 28px;
    padding: 0 6px;
    border: 1px solid var(--border);
    border-radius: 8px;
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 12px;
    max-width: 160px;
  }

  .option.check {
    cursor: pointer;
  }

  .option.check input {
    margin: 0;
    accent-color: var(--accent);
  }

  .quick {
    height: 28px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 12px;
    cursor: pointer;
  }

  .quick:hover {
    background: var(--surface-hover);
  }

  .preview {
    margin: 0;
    padding: 0 8px 2px;
    font-size: 12px;
    color: var(--text-muted);
    overflow-wrap: anywhere;
  }

  .preview strong {
    color: var(--text-secondary);
    font-weight: 600;
  }

  .time-err {
    margin: 0;
    padding: 4px 8px;
    font-size: 12px;
    color: var(--danger);
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    border-radius: 8px;
  }
</style>
