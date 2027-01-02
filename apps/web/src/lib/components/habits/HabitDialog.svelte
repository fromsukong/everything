<script lang="ts">
  import { untrack } from 'svelte';
  import {
    type Habit,
    type HabitKind,
    type UpsertHabitBody,
    draftFromHabit,
    validateHabitDraft,
  } from '$lib/habits';
  import TimeField24 from '../TimeField24.svelte';

  interface Props {
    habit: Habit | null;
    saving: boolean;
    error: string | null;
    onSave: (body: UpsertHabitBody) => void;
    onDelete: (id: string) => void;
    onClose: () => void;
  }

  let { habit, saving, error, onSave, onDelete, onClose }: Props = $props();

  let dialogEl = $state<HTMLDialogElement | null>(null);
  let draft = $state(untrack(() => draftFromHabit(habit)));
  let localError = $state<string | null>(null);
  let confirmingDelete = $state(false);

  const KIND_OPTIONS: Array<{ value: HabitKind; label: string }> = [
    { value: 'nfc', label: 'NFC tag' },
    { value: 'workout', label: 'Workout' },
    { value: 'sleep', label: 'Sleep' },
    { value: 'steps', label: 'Steps' },
  ];

  $effect(() => {
    const dialog = dialogEl;
    if (!dialog) return;
    dialog.showModal();
    return () => dialog.close();
  });

  function requestClose(): void {
    if (!saving) onClose();
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const res = validateHabitDraft(draft);
    if (!res.ok) {
      localError = res.error;
      return;
    }
    localError = null;
    onSave(res.body);
  }
</script>

<svelte:window
  onkeydown={(event) => {
    if (saving && event.key === 'Escape') event.preventDefault();
  }}
/>

<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<dialog
  bind:this={dialogEl}
  class="habit-dialog"
  aria-labelledby="habit-dialog-title"
  oncancel={(event) => {
    event.preventDefault();
    requestClose();
  }}
  onclick={(event) => {
    if (event.target === event.currentTarget) requestClose();
  }}
>
  <form onsubmit={submit} novalidate>
    <div class="head">
      <h2 id="habit-dialog-title">{habit ? 'Edit habit' : 'New habit'}</h2>
      <button type="button" class="close" aria-label="Close" disabled={saving} onclick={requestClose}>
        ×
      </button>
    </div>

    <div class="field">
      <label for="habit-name">Name</label>
      <input
        id="habit-name"
        type="text"
        autocomplete="off"
        placeholder="e.g. Sunscreen"
        bind:value={draft.name}
        oninput={() => (localError = null)}
        disabled={saving}
      />
    </div>

    <div class="row-2">
      <div class="field">
        <label for="habit-kind">Tracked from</label>
        <select id="habit-kind" bind:value={draft.kind} onchange={() => (localError = null)} disabled={saving}>
          {#each KIND_OPTIONS as opt}
            <option value={opt.value}>{opt.label}</option>
          {/each}
        </select>
      </div>

      <div class="field">
        <label for="habit-per-week">Days per week</label>
        <select id="habit-per-week" bind:value={draft.perWeek} disabled={saving}>
          {#each [1, 2, 3, 4, 5, 6, 7] as n}
            <option value={n}>{n === 7 ? '7 (daily)' : `${n} / week`}</option>
          {/each}
        </select>
      </div>
    </div>

    {#if draft.kind === 'nfc'}
      <div class="field">
        <label for="habit-tags">NFC tag IDs (optional)</label>
        <input
          id="habit-tags"
          class="mono"
          type="text"
          autocomplete="off"
          placeholder="Leave blank to link from your phone"
          bind:value={draft.tagIdsText}
          oninput={() => (localError = null)}
          disabled={saving}
        />
        <p class="hint">Comma-separated tag IDs. Leave blank to link a tag from your phone later.</p>
      </div>
    {:else if draft.kind === 'workout'}
      <div class="field">
        <label for="habit-minutes">Minimum minutes</label>
        <input
          id="habit-minutes"
          class="tabular"
          type="number"
          min="1"
          max="1440"
          step="1"
          bind:value={draft.minMinutes}
          oninput={() => (localError = null)}
          disabled={saving}
        />
      </div>
    {:else if draft.kind === 'sleep'}
      <div class="row-2">
        <div class="field">
          <label for="habit-hours">Minimum hours</label>
          <input
            id="habit-hours"
            class="tabular"
            type="text"
            inputmode="decimal"
            placeholder="7"
            bind:value={draft.minHours}
            oninput={() => (localError = null)}
            disabled={saving}
          />
        </div>
        <div class="field">
          <label for="habit-bed">In bed by (optional)</label>
          <TimeField24
            id="habit-bed"
            value={draft.bedBefore}
            disabled={saving}
            ariaLabel="In bed by"
            onCommit={(next) => {
              draft.bedBefore = next;
              localError = null;
            }}
          />
        </div>
      </div>
      <p class="hint">24-hour time (Asia/Bangkok). Times after midnight count as later.</p>
    {:else}
      <div class="field">
        <label for="habit-steps">Minimum steps</label>
        <input
          id="habit-steps"
          class="tabular"
          type="number"
          min="1"
          max="200000"
          step="100"
          bind:value={draft.minSteps}
          oninput={() => (localError = null)}
          disabled={saving}
        />
      </div>
    {/if}

    {#if localError || error}
      <p class="dialog-error" role="alert">{localError ?? error}</p>
    {/if}

    <div class="actions">
      {#if habit}
        {#if confirmingDelete}
          <button
            type="button"
            class="danger-btn"
            disabled={saving}
            onclick={() => onDelete(habit.id)}
          >
            Confirm delete
          </button>
        {:else}
          <button
            type="button"
            class="danger-btn"
            disabled={saving}
            onclick={() => (confirmingDelete = true)}
          >
            Delete
          </button>
        {/if}
      {/if}
      <button type="button" class="outline-btn" disabled={saving} onclick={requestClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : habit ? 'Save changes' : 'Create habit'}
      </button>
    </div>
  </form>
</dialog>

<style>
  .habit-dialog {
    width: min(440px, calc(100vw - 32px));
    max-height: calc(100vh - 48px);
    padding: 0;
    border: 1px solid var(--border);
    border-radius: 16px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-popover);
    overflow: auto;
  }

  .habit-dialog::backdrop {
    background: rgba(0, 0, 0, 0.4);
  }

  form {
    padding: 18px 20px 20px;
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  h2 {
    margin: 0;
    font-size: 16px;
    font-weight: 600;
  }

  .close {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 22px;
    line-height: 1;
    padding: 0 6px 2px;
    border-radius: 50%;
    cursor: pointer;
  }

  .close:hover:not(:disabled) {
    background: var(--surface-hover);
    color: var(--text);
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 5px;
    min-width: 0;
  }

  .row-2 {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 10px;
  }

  label {
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  input,
  select {
    width: 100%;
    height: 38px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 14px;
  }

  .field :global(.time-field24) {
    width: 100%;
    height: 38px;
    justify-content: center;
    font-size: 14px;
  }

  .hint {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .dialog-error {
    margin: 0;
    padding: 8px 10px;
    border-radius: var(--radius-md);
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
    font-size: 12px;
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 4px;
  }

  .primary-btn,
  .outline-btn,
  .danger-btn {
    height: 34px;
    padding: 0 16px;
    border-radius: 999px;
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .primary-btn {
    border: none;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
  }

  .primary-btn:hover:not(:disabled) {
    background: var(--primary-btn-hover);
  }

  .outline-btn {
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
  }

  .outline-btn:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .danger-btn {
    margin-right: auto;
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
  }

  button:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }
</style>
