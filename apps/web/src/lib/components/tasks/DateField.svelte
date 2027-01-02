<script lang="ts">
  import { onDestroy } from 'svelte';
  import TimeField24 from '../TimeField24.svelte';
  import PickerInput from './PickerInput.svelte';

  interface Props {
    type: 'date' | 'time';
    value: string | null;
    label: string;
    onCommit: (value: string | null) => void;
  }

  let { type, value, label, onCommit }: Props = $props();

  let draft = $state<string | null>(null);
  let timer: ReturnType<typeof setTimeout> | null = null;
  let timeField = $state<{ reset: (next?: string) => void } | null>(null);

  // Typing a year passes through 0002, 0020, 0202; only a finished value is worth sending.
  function isCompleteDate(text: string): boolean {
    return /^\d{4}-\d{2}-\d{2}$/.test(text) && Number(text.slice(0, 4)) >= 2000;
  }

  function cancelTimer(): void {
    if (timer !== null) globalThis.clearTimeout(timer);
    timer = null;
  }

  function flush(): void {
    cancelTimer();
    const next = draft;
    draft = null;
    if (next !== null && isCompleteDate(next) && next !== value) onCommit(next);
  }

  function handleDateInput(text: string): void {
    draft = text;
    cancelTimer();
    if (isCompleteDate(text)) timer = globalThis.setTimeout(flush, 900);
  }

  function commitTime(next: string): void {
    const normalized = next || null;
    if (normalized !== value) onCommit(normalized);
  }

  // Leaving the field already saves; a field torn down mid-typing only drops its timer.
  onDestroy(cancelTimer);
</script>

<div class="date-field">
  {#if type === 'time'}
    <TimeField24
      bind:this={timeField}
      compact
      ariaLabel={label}
      value={value ?? ''}
      onCommit={commitTime}
    />
  {:else}
    <PickerInput
      type="date"
      aria-label={label}
      value={draft ?? value ?? ''}
      oninput={(e) => handleDateInput(e.currentTarget.value)}
      onblur={flush}
      onkeydown={(e) => {
        if (e.key === 'Enter') flush();
      }}
    />
  {/if}
  <!-- Keeps its space when empty, so saving a date does not move the buttons beside it. -->
  <button
    type="button"
    class={['clear', { empty: !value }]}
    aria-label={`Clear ${label.toLowerCase()}`}
    title={`Clear ${label.toLowerCase()}`}
    onclick={() => {
      cancelTimer();
      draft = null;
      timeField?.reset('');
      onCommit(null);
    }}
  >
    ×
  </button>
</div>

<style>
  .date-field {
    display: inline-flex;
    align-items: center;
    gap: 2px;
  }

  .clear {
    width: 24px;
    height: 24px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text-muted);
    font-size: 16px;
    line-height: 1;
    cursor: pointer;
  }

  .clear.empty {
    visibility: hidden;
  }

  .clear:hover {
    background: var(--surface-hover);
    color: var(--text);
  }
</style>
