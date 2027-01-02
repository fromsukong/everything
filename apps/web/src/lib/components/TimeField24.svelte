<script lang="ts">
  import { formatTwoDigits, hourOptions24, minuteOptions24 } from '$lib/date-picker';
  import { parseClock24 } from '$lib/time';

  interface Props {
    id?: string;
    value: string;
    placeholder?: string;
    required?: boolean;
    disabled?: boolean;
    ariaLabel?: string;
    invalid?: boolean;
    compact?: boolean;
    minuteStep?: number;
    onValueChange?: (next: string, meta: { text: string; valid: boolean }) => void;
    onCommit?: (next: string) => void;
    onKeyDown?: (event: KeyboardEvent) => void;
  }

  let {
    id,
    value,
    required = false,
    disabled = false,
    ariaLabel,
    invalid = false,
    compact = false,
    minuteStep = 5,
    onValueChange,
    onCommit,
    onKeyDown,
  }: Props = $props();

  const hours = hourOptions24();

  let selectedHour = $state<string>('');
  let selectedMinute = $state<string>('');
  let lastSyncedProp = '';
  let lastEmittedValue = '';
  let hasInitialized = false;

  const parsedMinute = $derived(selectedMinute !== '' ? Number(selectedMinute) : null);
  const minutes = $derived(minuteOptions24(parsedMinute, minuteStep));
  const labelPrefix = $derived(ariaLabel ? `${ariaLabel} ` : '');

  function applyValue(incoming: string): void {
    const mins = parseClock24(incoming);
    if (mins === null) {
      selectedHour = '';
      selectedMinute = '';
    } else {
      selectedHour = String(Math.floor(mins / 60));
      selectedMinute = String(mins % 60);
    }
  }

  $effect(() => {
    const incoming = value;
    if (!hasInitialized) {
      hasInitialized = true;
      lastSyncedProp = incoming;
      lastEmittedValue = incoming;
      applyValue(incoming);
      return;
    }
    if (incoming !== lastSyncedProp) {
      lastSyncedProp = incoming;
      if (incoming !== lastEmittedValue) {
        lastEmittedValue = incoming;
        applyValue(incoming);
      }
    }
  });

  export function reset(next = ''): void {
    lastSyncedProp = next;
    lastEmittedValue = next;
    applyValue(next);
  }

  function emit(nextHour: string, nextMinute: string): void {
    selectedHour = nextHour;
    selectedMinute = nextMinute;
    if (nextHour === '' && nextMinute === '') {
      lastEmittedValue = '';
      onValueChange?.('', { text: '', valid: !required });
      onCommit?.('');
      return;
    }
    const h = Number(nextHour);
    const m = Number(nextMinute);
    if (!Number.isInteger(h) || !Number.isInteger(m) || h < 0 || h > 23 || m < 0 || m > 59) {
      return;
    }
    const formatted = `${formatTwoDigits(h)}:${formatTwoDigits(m)}`;
    lastEmittedValue = formatted;
    onValueChange?.(formatted, { text: formatted, valid: true });
    onCommit?.(formatted);
  }

  function handleHourChange(event: Event & { currentTarget: HTMLSelectElement }): void {
    const nextHour = event.currentTarget.value;
    if (nextHour === '') {
      emit('', '');
      return;
    }
    const nextMinute = selectedMinute === '' ? '0' : selectedMinute;
    emit(nextHour, nextMinute);
  }

  function handleMinuteChange(event: Event & { currentTarget: HTMLSelectElement }): void {
    const nextMinute = event.currentTarget.value;
    if (nextMinute === '') {
      emit('', '');
      return;
    }
    const nextHour = selectedHour === '' ? '0' : selectedHour;
    emit(nextHour, nextMinute);
  }

  function handleKeyDown(event: KeyboardEvent): void {
    onKeyDown?.(event);
  }
</script>

<span
  class={['time-field24', { compact, invalid }]}
  role="group"
  aria-label={ariaLabel ?? 'Time (24-hour)'}
>
  <span class="select-wrap">
    <select
      {id}
      {disabled}
      value={selectedHour}
      aria-label={`${labelPrefix}hour`.trim()}
      aria-invalid={invalid ? 'true' : undefined}
      class="time-select tabular"
      onchange={handleHourChange}
      onkeydown={handleKeyDown}
    >
      {#if !required}
        <option value="">--</option>
      {/if}
      {#each hours as opt (opt.value)}
        <option value={String(opt.value)}>{opt.label}</option>
      {/each}
    </select>
    <svg class="caret" width="10" height="6" viewBox="0 0 10 6" fill="none" aria-hidden="true">
      <path d="M1 1l4 4 4-4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
    </svg>
  </span>
  <span class="sep" aria-hidden="true">:</span>
  <span class="select-wrap">
    <select
      {disabled}
      value={selectedMinute}
      aria-label={`${labelPrefix}minute`.trim()}
      aria-invalid={invalid ? 'true' : undefined}
      class="time-select tabular"
      onchange={handleMinuteChange}
      onkeydown={handleKeyDown}
    >
      {#if !required}
        <option value="">--</option>
      {/if}
      {#each minutes as opt (opt.value)}
        <option value={String(opt.value)}>{opt.label}</option>
      {/each}
    </select>
    <svg class="caret" width="10" height="6" viewBox="0 0 10 6" fill="none" aria-hidden="true">
      <path d="M1 1l4 4 4-4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" />
    </svg>
  </span>
</span>

<style>
  .time-field24 {
    display: inline-flex;
    align-items: center;
    gap: 2px;
    height: 32px;
    padding: 0 4px;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
    box-sizing: border-box;
    width: fit-content;
  }

  .time-field24.compact {
    height: 30px;
    font-size: 12px;
  }

  .time-field24:focus-within {
    outline: 2px solid var(--accent);
    outline-offset: -1px;
    border-color: var(--accent);
  }

  .time-field24.invalid {
    border-color: var(--danger);
    background: var(--danger-soft);
  }

  .time-field24.invalid:focus-within {
    outline-color: var(--danger);
    border-color: var(--danger);
  }

  .select-wrap {
    position: relative;
    display: inline-flex;
    align-items: center;
    height: 100%;
  }

  .caret {
    position: absolute;
    right: 5px;
    pointer-events: none;
    color: var(--text-muted);
  }

  .time-select {
    appearance: none;
    -webkit-appearance: none;
    height: 100%;
    min-width: 44px;
    padding: 0 17px 0 6px;
    border: none;
    border-radius: 6px;
    background: transparent;
    color: var(--text);
    font-size: inherit;
    text-align: center;
    text-align-last: center;
    cursor: pointer;
  }

  .time-select:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .time-select:focus {
    outline: none;
  }

  .time-select:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .sep {
    color: var(--text-muted);
    font-weight: 500;
    user-select: none;
  }
</style>
