<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { untrack } from 'svelte';
  import {
    GOAL_MEASURE_OPTIONS,
    type Goal,
    type UpsertGoalBody,
    draftFromGoal,
    validateGoalDraft,
  } from '$lib/goals';
  import type { Habit, HabitKind, UpsertHabitBody } from '$lib/habits';
  import type { LifePeriods } from '$lib/periods';
  import ByWhenChooser from '../ByWhenChooser.svelte';
  import DatePicker from '../DatePicker.svelte';
  import TimeField24 from '../TimeField24.svelte';

  interface Props {
    goal: Goal | null;
    todayIso: string;
    periods: LifePeriods | null;
    areas: readonly ParaItem[];
    projects: readonly ParaItem[];
    habits: readonly Habit[];
    saving: boolean;
    error: string | null;
    onSave: (body: UpsertGoalBody, newHabit: UpsertHabitBody | null) => void;
    onDelete: (id: string) => void;
    onClose: () => void;
  }

  let {
    goal,
    todayIso,
    periods,
    areas,
    projects,
    habits,
    saving,
    error,
    onSave,
    onDelete,
    onClose,
  }: Props = $props();

  let dialogEl = $state<HTMLDialogElement | null>(null);
  let draft = $state(untrack(() => draftFromGoal(goal, todayIso, habits)));
  let stepInput = $state('');
  let newStepDue = $state('');
  let localError = $state<string | null>(null);
  let confirmingDelete = $state(false);

  const HABIT_KIND_OPTIONS: Array<{ value: HabitKind; label: string }> = [
    { value: 'nfc', label: 'Tap an NFC tag' },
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

  function addStep(): void {
    const title = stepInput.trim();
    if (!title) return;
    if (draft.steps.length >= 50) {
      localError = 'A goal can have at most 50 steps.';
      return;
    }
    draft.steps = [
      ...draft.steps,
      { id: crypto.randomUUID(), title, done: false, dueDate: newStepDue },
    ];
    stepInput = '';
    newStepDue = '';
    localError = null;
  }

  function removeStep(id: string): void {
    draft.steps = draft.steps.filter((s) => s.id !== id);
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const res = validateGoalDraft(draft, goal);
    if (!res.ok) {
      localError = res.error;
      return;
    }
    localError = null;
    onSave(res.body, res.newHabitBody);
  }
</script>

<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<dialog
  bind:this={dialogEl}
  class="goal-dialog"
  aria-labelledby="goal-dialog-title"
  oncancel={(e) => {
    e.preventDefault();
    requestClose();
  }}
  onclick={(e) => {
    if (e.target === e.currentTarget) requestClose();
  }}
>
  <form onsubmit={submit} novalidate>
    <div class="head">
      <h2 id="goal-dialog-title">{goal ? 'Edit goal' : 'New goal'}</h2>
      <button type="button" class="close" aria-label="Close" disabled={saving} onclick={requestClose}>
        ×
      </button>
    </div>

    <div class="field">
      <label for="goal-title">Title</label>
      <input
        id="goal-title"
        type="text"
        autocomplete="off"
        placeholder="e.g. Build an emergency fund"
        bind:value={draft.title}
        oninput={() => (localError = null)}
        disabled={saving}
      />
    </div>

    <div class="field">
      <label for="goal-area">Area (optional)</label>
      <select id="goal-area" bind:value={draft.areaId} disabled={saving}>
        <option value="">No area</option>
        {#each areas as area (area.id)}
          <option value={area.id}>{area.title}</option>
        {/each}
      </select>
    </div>

    <div class="field">
      <span class="field-label">By when</span>
      <ByWhenChooser
        id="goal-target-date"
        {periods}
        startDate={draft.startDate}
        targetDate={draft.targetDate}
        todayKey={todayIso}
        fallbackStartDate={todayIso}
        disabled={saving}
        onchange={(next) => {
          draft.startDate = next.startDate;
          draft.targetDate = next.targetDate;
          localError = null;
        }}
      />
    </div>

    <div class="field">
      <label for="goal-measure">Measure</label>
      <select id="goal-measure" bind:value={draft.measureKind} onchange={() => (localError = null)} disabled={saving}>
        {#each GOAL_MEASURE_OPTIONS as opt}
          <option value={opt.value}>{opt.label}</option>
        {/each}
      </select>
    </div>

    {#if draft.measureKind === 'weight'}
      <div class="row-2">
        <div class="field">
          <label for="goal-weight">Target weight (kg)</label>
          <input id="goal-weight" class="tabular" type="text" inputmode="decimal" bind:value={draft.targetKg} disabled={saving} />
        </div>
        <div class="field">
          <label for="goal-start-date">Start date</label>
          <DatePicker
            id="goal-start-date"
            bind:value={draft.startDate}
            todayKey={todayIso}
            required
            disabled={saving}
            ariaLabel="Start date"
          />
        </div>
      </div>
    {:else if draft.measureKind === 'save'}
      <div class="row-2">
        <div class="field">
          <label for="goal-save">Target amount (฿)</label>
          <input id="goal-save" class="tabular" type="text" inputmode="numeric" bind:value={draft.saveBaht} disabled={saving} />
        </div>
        <div class="field">
          <label for="goal-start-date">Count from</label>
          <DatePicker
            id="goal-start-date"
            bind:value={draft.startDate}
            todayKey={todayIso}
            required
            disabled={saving}
            ariaLabel="Count from"
          />
        </div>
      </div>
    {:else if draft.measureKind === 'spend'}
      <div class="row-2">
        <div class="field">
          <label for="goal-spend">Monthly limit (฿)</label>
          <input id="goal-spend" class="tabular" type="text" inputmode="numeric" bind:value={draft.spendLimitBaht} disabled={saving} />
        </div>
        <div class="field">
          <label for="goal-space">Space</label>
          <select id="goal-space" bind:value={draft.spendSpace} disabled={saving}>
            <option value="all">All spending</option>
            <option value="personal">Life</option>
            {#each projects as p (p.id)}
              <option value={p.id}>{p.title}</option>
            {/each}
          </select>
        </div>
      </div>
    {:else if draft.measureKind === 'habit'}
      <div class="habit-box">
        {#if habits.length > 0}
          <div class="mode-tabs">
            <button type="button" class={{ active: draft.habitMode === 'existing' }} onclick={() => (draft.habitMode = 'existing')}>
              Existing habit
            </button>
            <button type="button" class={{ active: draft.habitMode === 'new' }} onclick={() => (draft.habitMode = 'new')}>
              Create new habit
            </button>
          </div>
        {/if}

        {#if draft.habitMode === 'existing' && habits.length > 0}
          <div class="field">
            <label for="goal-habit-pick">Habit</label>
            <select id="goal-habit-pick" bind:value={draft.habitId} disabled={saving}>
              {#each habits as h (h.id)}
                <option value={h.id}>{h.name} ({h.perWeek}/week)</option>
              {/each}
            </select>
          </div>
        {:else}
          <div class="field">
            <label for="new-habit-name">Habit name</label>
            <input id="new-habit-name" type="text" placeholder="e.g. Fingerstyle practice" bind:value={draft.newHabit.name} disabled={saving} />
          </div>
          <div class="row-2">
            <div class="field">
              <label for="new-habit-kind">How it is measured</label>
              <select id="new-habit-kind" bind:value={draft.newHabit.kind} disabled={saving}>
                {#each HABIT_KIND_OPTIONS as opt}
                  <option value={opt.value}>{opt.label}</option>
                {/each}
              </select>
            </div>
            <div class="field">
              <label for="new-habit-per-week">Days per week</label>
              <select id="new-habit-per-week" bind:value={draft.newHabit.perWeek} disabled={saving}>
                {#each [1, 2, 3, 4, 5, 6, 7] as n}
                  <option value={n}>{n === 7 ? '7 (daily)' : `${n} / week`}</option>
                {/each}
              </select>
            </div>
          </div>
          {#if draft.newHabit.kind === 'nfc'}
            <div class="field">
              <label for="new-habit-tags">NFC tag IDs (optional)</label>
              <input id="new-habit-tags" class="mono" type="text" placeholder="Link later from your phone" bind:value={draft.newHabit.tagIdsText} disabled={saving} />
            </div>
          {:else if draft.newHabit.kind === 'workout'}
            <div class="field">
              <label for="new-habit-min">Minimum minutes</label>
              <input id="new-habit-min" type="number" min="1" max="1440" bind:value={draft.newHabit.minMinutes} disabled={saving} />
            </div>
          {:else if draft.newHabit.kind === 'sleep'}
            <div class="row-2">
              <div class="field">
                <label for="new-habit-hours">Minimum hours</label>
                <input id="new-habit-hours" type="text" inputmode="decimal" bind:value={draft.newHabit.minHours} disabled={saving} />
              </div>
              <div class="field">
                <label for="new-habit-bed">In bed by (24-hour)</label>
                <TimeField24
                  id="new-habit-bed"
                  value={draft.newHabit.bedBefore}
                  disabled={saving}
                  ariaLabel="In bed by"
                  onCommit={(next) => {
                    draft.newHabit.bedBefore = next;
                    localError = null;
                  }}
                />
              </div>
            </div>
          {:else}
            <div class="field">
              <label for="new-habit-steps">Minimum steps</label>
              <input id="new-habit-steps" type="number" min="1" max="200000" bind:value={draft.newHabit.minSteps} disabled={saving} />
            </div>
          {/if}
        {/if}
      </div>
    {:else}
      <div class="field">
        <label for="goal-start-date">Start date</label>
        <DatePicker
          id="goal-start-date"
          bind:value={draft.startDate}
          todayKey={todayIso}
          required
          disabled={saving}
          ariaLabel="Start date"
        />
      </div>
    {/if}

    <div class="field">
      <label for="goal-step-input">Milestone steps (optional)</label>
      <div class="step-add">
        <input
          id="goal-step-input"
          type="text"
          placeholder="Add a step"
          bind:value={stepInput}
          onkeydown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault();
              addStep();
            }
          }}
          disabled={saving}
        />
        <DatePicker
          bind:value={newStepDue}
          todayKey={todayIso}
          compact
          placeholder="Due date"
          disabled={saving}
          ariaLabel="New step due date"
        />
        <button type="button" class="outline-btn" disabled={saving} onclick={addStep}>Add</button>
      </div>
      {#if draft.steps.length > 0}
        <ul class="draft-steps">
          {#each draft.steps as s (s.id)}
            <li>
              <label>
                <input type="checkbox" bind:checked={s.done} disabled={saving} />
                <span>{s.title}</span>
              </label>
              <DatePicker
                bind:value={s.dueDate}
                todayKey={todayIso}
                compact
                placeholder="No due date"
                disabled={saving}
                ariaLabel={`Due date for ${s.title}`}
              />
              <button type="button" class="rm-step" aria-label="Remove step" disabled={saving} onclick={() => removeStep(s.id)}>×</button>
            </li>
          {/each}
        </ul>
      {/if}
    </div>

    {#if localError || error}
      <p class="dialog-error" role="alert">{localError ?? error}</p>
    {/if}

    <div class="actions">
      {#if goal}
        {#if confirmingDelete}
          <button type="button" class="danger-btn" disabled={saving} onclick={() => onDelete(goal.id)}>
            Confirm delete
          </button>
        {:else}
          <button type="button" class="danger-btn" disabled={saving} onclick={() => (confirmingDelete = true)}>
            Delete
          </button>
        {/if}
      {/if}
      <button type="button" class="outline-btn" disabled={saving} onclick={requestClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : goal ? 'Save changes' : 'Create goal'}
      </button>
    </div>
  </form>
</dialog>

<style>
  .goal-dialog {
    width: min(540px, calc(100vw - 32px));
    max-height: calc(100vh - 48px);
    padding: 0;
    border: 1px solid var(--border);
    border-radius: 16px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-popover);
    overflow: auto;
  }

  .goal-dialog::backdrop {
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

  label,
  .field-label {
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  input:not([type='checkbox']),
  select {
    width: 100%;
    height: 36px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 14px;
  }

  .field :global(.time-field24) {
    width: 100%;
    height: 36px;
    justify-content: center;
    font-size: 14px;
  }

  .habit-box {
    border: 1px solid var(--border-subtle);
    border-radius: 10px;
    padding: 10px 12px;
    background: var(--surface-subtle);
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .mode-tabs {
    display: flex;
    gap: 6px;
  }

  .mode-tabs button {
    flex: 1;
    height: 30px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
    cursor: pointer;
  }

  .mode-tabs button.active {
    background: var(--accent-soft);
    border-color: var(--accent);
    color: var(--accent-text);
  }

  .step-add {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .step-add input {
    flex: 1;
    min-width: 0;
  }

  .draft-steps {
    list-style: none;
    margin: 4px 0 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .draft-steps li {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 4px 8px;
    border-radius: 6px;
    background: var(--surface-subtle);
  }

  .draft-steps label {
    display: flex;
    align-items: center;
    gap: 8px;
    color: var(--text);
    font-weight: 400;
    font-size: 13px;
    flex: 1;
    min-width: 0;
  }

  .draft-steps label span {
    overflow-wrap: anywhere;
  }

  .rm-step {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 16px;
    cursor: pointer;
    padding: 0 4px;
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

  .outline-btn {
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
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
