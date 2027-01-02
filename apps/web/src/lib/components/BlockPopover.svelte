<script lang="ts">
  import type { ParaItem, Task } from '@everything/api-contract';
  import { eventCreateErrorMessage, writableCalendars } from '$lib/events';
  import type { Contact } from '$lib/money-owe';
  import {
    LENGTH_PRESETS,
    MAX_BLOCK_MINUTES,
    MIN_BLOCK_MINUTES,
    TIME_STEP_MINUTES,
    computeEndFromStartAndLength,
    formatClock24,
    normalizeClock24,
    parseClock24,
    parseLengthFields,
    splitLengthMinutes,
    stepLengthMinutes,
  } from '$lib/time';
  import type {
    BlockEditScope,
    DeviceCalendar,
    PopoverState,
    PutEventRequestBody,
    RepeatChoice,
  } from '$lib/types';
  import { lengthHourOptions, lengthMinuteOptions } from '$lib/date-picker';
  import DatePicker from './DatePicker.svelte';
  import PeoplePicker from './PeoplePicker.svelte';
  import TimeField24 from './TimeField24.svelte';

  interface Props {
    popover: PopoverState;
    openTasks: Task[];
    projects: ParaItem[];
    areas: ParaItem[];
    calendars?: DeviceCalendar[];
    contacts?: Contact[];
    contactsNotice?: string | null;
    onClose: () => void;
    onSave: (next: PopoverState) => void;
    onCreateEvent?: (body: PutEventRequestBody) => Promise<void>;
    onCreateContact?: (name: string) => Promise<Contact>;
    onDelete: (existing: NonNullable<PopoverState['existing']>, scope: BlockEditScope) => void;
  }

  let {
    popover,
    openTasks,
    projects,
    areas,
    calendars = [],
    contacts = [],
    contactsNotice = null,
    onClose,
    onSave,
    onCreateEvent,
    onCreateContact,
    onDelete,
  }: Props = $props();

  let itemKind = $state<'block' | 'event'>('block');
  let calendarKey = $state('');
  let selectedContactIds = $state<string[]>([]);
  let submitting = $state(false);
  let title = $state('');
  let taskId = $state<string>('');
  let paraItemId = $state<string>('');
  let date = $state('');
  let startTime = $state('09:00');
  let startText = $state('09:00');
  let startValid = $state(true);
  let hoursText = $state('1');
  let minutesText = $state('0');
  let origDurationMinutes = $state(60);
  let repeat = $state<RepeatChoice>('once');
  let scope = $state<BlockEditScope>('this');
  let validationError = $state('');
  let titleInput = $state<HTMLInputElement | null>(null);

  const writableCals = $derived(writableCalendars(calendars));
  const isEventCreate = $derived(popover.mode === 'create' && itemKind === 'event');
  const isRepeatingEdit = $derived(popover.mode === 'edit' && popover.existing?.repeat !== null);
  const allowUnchangedLength = $derived(popover.mode === 'edit' ? origDurationMinutes : undefined);
  const parsedLength = $derived(parseLengthFields(hoursText, minutesText, allowUnchangedLength));
  const activeLength = $derived(parsedLength.ok ? parsedLength.minutes : null);
  const lengthHoursVal = $derived.by(() => {
    const n = Number(hoursText);
    return Number.isInteger(n) && n >= 0 ? n : 0;
  });
  const lengthMinutesVal = $derived.by(() => {
    const n = Number(minutesText);
    return Number.isInteger(n) && n >= 0 && n <= 59 ? n : 0;
  });
  const hourChoices = $derived(lengthHourOptions(lengthHoursVal, 24));
  const minuteChoices = $derived(lengthMinuteOptions(lengthMinutesVal, 5));
  const effectiveStart = $derived(startValid ? (normalizeClock24(startText) ?? startTime) : '');
  const endPreview = $derived(
    effectiveStart && activeLength !== null
      ? computeEndFromStartAndLength(date, effectiveStart, activeLength)
      : null,
  );
  const canDecrease = $derived(
    activeLength === null ? true : activeLength > MIN_BLOCK_MINUTES,
  );
  const canIncrease = $derived(
    activeLength === null ? true : activeLength < MAX_BLOCK_MINUTES,
  );

  $effect(() => {
    const split = splitLengthMinutes(popover.durationMinutes);
    itemKind = 'block';
    calendarKey = writableCals[0]?.key ?? '';
    selectedContactIds = [];
    submitting = false;
    title = popover.title;
    taskId = popover.taskId ?? '';
    paraItemId = popover.paraItemId ?? '';
    date = popover.date;
    startTime = popover.startTime;
    startText = popover.startTime;
    startValid = true;
    hoursText = String(split.hours);
    minutesText = String(split.minutes);
    origDurationMinutes = popover.durationMinutes;
    repeat = popover.repeat;
    scope = popover.scope;
    validationError = '';
  });

  $effect(() => {
    if (!calendarKey && writableCals.length > 0) {
      calendarKey = writableCals[0]?.key ?? '';
    }
  });

  $effect(() => {
    if (titleInput) {
      titleInput.focus();
      titleInput.select();
    }
  });

  const popoverStyle = $derived.by(() => {
    const width = 360;
    const estHeight = isEventCreate ? 580 : isRepeatingEdit ? 500 : 450;
    const vw = typeof window !== 'undefined' ? window.innerWidth : 1280;
    const vh = typeof window !== 'undefined' ? window.innerHeight : 800;
    let left = popover.anchor.x + 12;
    if (left + width > vw - 16) {
      left = Math.max(16, popover.anchor.x - width - 12);
    }
    const top = Math.max(66, Math.min(vh - estHeight - 16, popover.anchor.y - 24));
    return `left: ${Math.round(left)}px; top: ${Math.round(top)}px;`;
  });

  function setLengthMinutes(total: number): void {
    const clamped = Math.max(MIN_BLOCK_MINUTES, Math.min(MAX_BLOCK_MINUTES, Math.round(total)));
    const split = splitLengthMinutes(clamped);
    hoursText = String(split.hours);
    minutesText = String(split.minutes);
    validationError = '';
  }

  function stepLength(dir: 1 | -1): void {
    const base = activeLength ?? origDurationMinutes;
    setLengthMinutes(stepLengthMinutes(base, dir, TIME_STEP_MINUTES));
  }

  function handleLengthHourChange(event: Event & { currentTarget: HTMLSelectElement }): void {
    const h = Number(event.currentTarget.value);
    const m = lengthMinutesVal;
    if (h >= 24 && m > 0) {
      hoursText = String(h);
      minutesText = '0';
    } else if (h === 0 && m < MIN_BLOCK_MINUTES && origDurationMinutes !== m) {
      hoursText = '0';
      minutesText = String(MIN_BLOCK_MINUTES);
    } else {
      hoursText = String(h);
    }
    validationError = '';
  }

  function handleLengthMinuteChange(event: Event & { currentTarget: HTMLSelectElement }): void {
    const m = Number(event.currentTarget.value);
    if (lengthHoursVal >= 24 && m > 0) {
      hoursText = '23';
    }
    minutesText = String(m);
    validationError = '';
  }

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

  async function handleSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    if (!title.trim()) {
      validationError = isEventCreate ? 'Enter an event title.' : 'Enter a title or pick a task.';
      return;
    }
    if (!date) {
      validationError = 'Pick a date.';
      return;
    }
    const startMins = parseClock24(startText);
    if (startMins === null) {
      startValid = false;
      validationError = 'Enter a valid 24-hour start time (HH:mm).';
      return;
    }
    const normalizedStart = formatClock24(startMins);
    if (!parsedLength.ok) {
      validationError = parsedLength.error;
      return;
    }
    startTime = normalizedStart;
    startText = normalizedStart;
    startValid = true;
    if (isEventCreate) {
      if (!calendarKey) {
        validationError = 'No writable calendar available.';
        return;
      }
      if (!onCreateEvent || submitting) return;
      submitting = true;
      validationError = '';
      try {
        await onCreateEvent({
          calendarKey,
          title: title.trim(),
          date,
          startTime: normalizedStart,
          durationMinutes: parsedLength.minutes,
          repeat: repeat === 'once' ? null : repeat,
          contactIds: selectedContactIds,
        });
      } catch (err) {
        validationError = eventCreateErrorMessage(err);
      } finally {
        submitting = false;
      }
      return;
    }
    onSave({
      ...popover,
      title: title.trim(),
      taskId: taskId || null,
      paraItemId: paraItemId || null,
      date,
      startTime: normalizedStart,
      durationMinutes: parsedLength.minutes,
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
    aria-label={popover.mode === 'edit'
      ? 'Edit time block'
      : isEventCreate
        ? 'Create event'
        : 'Create time block'}
  >
    <form class="popover-form" novalidate onsubmit={handleSubmit}>
      <div class="popover-head">
        <span class="popover-heading">
          {popover.mode === 'edit'
            ? 'Edit time block'
            : isEventCreate
              ? 'New event'
              : 'New time block'}
        </span>
        <button type="button" class="close-btn" aria-label="Close" onclick={onClose}>×</button>
      </div>

      {#if popover.mode === 'create' && onCreateEvent}
        <div class="kind-toggle" role="tablist" aria-label="Item type">
          <button
            type="button"
            role="tab"
            class={['kind-tab', { active: itemKind === 'block' }]}
            aria-selected={itemKind === 'block'}
            onclick={() => {
              itemKind = 'block';
              validationError = '';
            }}
          >
            Time block
          </button>
          <button
            type="button"
            role="tab"
            class={['kind-tab', { active: itemKind === 'event' }]}
            aria-selected={itemKind === 'event'}
            onclick={() => {
              itemKind = 'event';
              validationError = '';
            }}
          >
            Event
          </button>
        </div>
      {/if}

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

      {#if isEventCreate}
        <div class="field">
          <label for="bp-calendar">Calendar</label>
          {#if writableCals.length === 0}
            <p class="no-cal-hint">No writable calendars synced from your phone yet.</p>
          {:else}
            <select id="bp-calendar" bind:value={calendarKey}>
              {#each writableCals as cal (cal.key)}
                <option value={cal.key}>{cal.name}</option>
              {/each}
            </select>
          {/if}
        </div>
      {:else}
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
      {/if}

      <div class="field-row">
        <div class="field">
          <label for="bp-date">Date</label>
          <DatePicker id="bp-date" bind:value={date} required ariaLabel="Date" />
        </div>
        <div class="field">
          <label for="bp-start">Start (+07:00)</label>
          <TimeField24
            id="bp-start"
            value={startTime}
            required
            invalid={!startValid}
            onValueChange={(next, meta) => {
              startText = meta.text;
              startValid = meta.valid;
              if (meta.valid && next) {
                startTime = next;
                validationError = '';
              }
            }}
            onCommit={(next) => {
              startTime = next;
              startText = next;
              startValid = true;
            }}
          />
        </div>
      </div>

      <fieldset class="length-group">
        <div class="length-head">
          <legend>Length</legend>
          <span class={['ends-hint', 'tabular', { muted: !endPreview }]} aria-live="polite">
            {endPreview ? endPreview.label : 'Ends —'}
          </span>
        </div>

        <div class="chip-row" role="group" aria-label="Quick length presets">
          {#each LENGTH_PRESETS as preset (preset.minutes)}
            <button
              type="button"
              class={['chip', { active: activeLength === preset.minutes }]}
              aria-pressed={activeLength === preset.minutes}
              onclick={() => setLengthMinutes(preset.minutes)}
            >
              {preset.label}
            </button>
          {/each}
        </div>

        <div class="stepper-row">
          <button
            type="button"
            class="step-btn"
            aria-label="Decrease length by 15 minutes"
            disabled={!canDecrease}
            onclick={() => stepLength(-1)}
          >
            −
          </button>
          <div class="num-unit">
            <select
              id="bp-len-h"
              class="num-select tabular"
              value={String(lengthHoursVal)}
              aria-label="Length hours"
              aria-invalid={!parsedLength.ok ? 'true' : undefined}
              onchange={handleLengthHourChange}
            >
              {#each hourChoices as h (h)}
                <option value={String(h)}>{h}</option>
              {/each}
            </select>
            <label for="bp-len-h">h</label>
          </div>
          <div class="num-unit">
            <select
              id="bp-len-m"
              class="num-select tabular"
              value={String(lengthMinutesVal)}
              aria-label="Length minutes"
              aria-invalid={!parsedLength.ok ? 'true' : undefined}
              onchange={handleLengthMinuteChange}
            >
              {#each minuteChoices as opt (opt.value)}
                <option
                  value={String(opt.value)}
                  disabled={(lengthHoursVal === 0 && opt.value < MIN_BLOCK_MINUTES && opt.value !== lengthMinutesVal) || (lengthHoursVal >= 24 && opt.value > 0 && opt.value !== lengthMinutesVal)}
                >
                  {opt.label}
                </option>
              {/each}
            </select>
            <label for="bp-len-m">min</label>
          </div>
          <button
            type="button"
            class="step-btn"
            aria-label="Increase length by 15 minutes"
            disabled={!canIncrease}
            onclick={() => stepLength(1)}
          >
            +
          </button>
        </div>
      </fieldset>

      {#if isEventCreate}
        <div class="field">
          <label for="bp-repeat">Repeat</label>
          <select id="bp-repeat" bind:value={repeat}>
            <option value="once">Once</option>
            <option value="daily">Daily</option>
            <option value="weekdays">Weekdays</option>
            <option value="weekly">Weekly</option>
          </select>
        </div>
        {#if onCreateContact}
          <PeoplePicker
            {contacts}
            selectedIds={selectedContactIds}
            {contactsNotice}
            onChangeSelected={(next) => (selectedContactIds = next)}
            {onCreateContact}
          />
        {/if}
      {:else}
        <div class="field-row">
          <div class="field">
            <label for="bp-repeat">Repeat</label>
            <select id="bp-repeat" bind:value={repeat}>
              <option value="once">Once</option>
              <option value="daily">Daily</option>
              <option value="weekdays">Weekdays</option>
              <option value="weekly">Weekly</option>
            </select>
          </div>
          <div class="field">
            <label for="bp-para">Project or area</label>
            <select id="bp-para" bind:value={paraItemId}>
              <option value="">Life (none)</option>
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
        </div>
      {/if}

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
          <button
            type="submit"
            class="save-btn"
            disabled={submitting || (isEventCreate && writableCals.length === 0)}
          >
            {submitting ? 'Saving…' : isEventCreate ? 'Add event' : 'Save'}
          </button>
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
    width: 360px;
    max-width: calc(100vw - 24px);
    max-height: calc(100vh - 80px);
    overflow-y: auto;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 16px;
    box-shadow: var(--shadow-popover);
    padding: 14px 16px 16px;
  }

  .kind-toggle {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 4px;
    padding: 3px;
    border-radius: 10px;
    background: var(--surface-subtle);
    border: 1px solid var(--border-subtle);
  }

  .kind-tab {
    height: 28px;
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .kind-tab.active {
    background: var(--surface);
    color: var(--accent-text);
    border: 1px solid var(--border);
  }

  .no-cal-hint {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
    background: var(--surface-subtle);
    border: 1px solid var(--border-subtle);
    border-radius: var(--radius-md);
    padding: 6px 9px;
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
    border-radius: var(--radius-sm);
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

  .field :global(.dp-trigger) {
    height: 32px;
  }

  .field :global(.time-field24) {
    width: 100%;
    justify-content: center;
  }

  .field select {
    height: 32px;
    padding: 0 8px;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
    min-width: 0;
  }

  .length-group {
    border: 1px solid var(--border-subtle);
    background: var(--surface-subtle);
    border-radius: 10px;
    padding: 8px 10px 10px;
    margin: 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .length-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  .length-head legend {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    padding: 0;
  }

  .ends-hint {
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  .ends-hint.muted {
    color: var(--text-muted);
  }

  .chip-row {
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    gap: 6px;
  }

  .chip {
    height: 28px;
    padding: 0 6px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
    white-space: nowrap;
  }

  .chip:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .chip.active {
    background: var(--accent-soft);
    border-color: var(--accent);
    color: var(--accent-text);
  }

  .stepper-row {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .step-btn {
    width: 32px;
    height: 32px;
    flex-shrink: 0;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 16px;
    line-height: 1;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .step-btn:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .step-btn:disabled {
    opacity: 0.4;
    cursor: default;
  }

  .num-unit {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 5px;
  }

  .num-unit label {
    font-size: 12px;
    color: var(--text-muted);
    flex-shrink: 0;
  }

  .num-select {
    width: 100%;
    min-width: 0;
    height: 32px;
    padding: 0 8px;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    cursor: pointer;
    box-sizing: border-box;
  }

  .num-select[aria-invalid='true'] {
    border-color: var(--danger);
    background: var(--danger-soft);
  }

  .err-msg {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    border-radius: var(--radius-md);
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
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .save-btn:hover {
    background: var(--primary-btn-hover);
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
