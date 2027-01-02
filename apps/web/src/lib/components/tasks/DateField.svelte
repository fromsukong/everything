<script lang="ts">
  import DatePicker from '../DatePicker.svelte';
  import TimeField24 from '../TimeField24.svelte';

  interface Props {
    type: 'date' | 'time';
    value: string | null;
    label: string;
    todayKey?: string;
    onCommit: (value: string | null) => void;
  }

  let { type, value, label, todayKey, onCommit }: Props = $props();

  let timeField = $state<{ reset: (next?: string) => void } | null>(null);

  function commitDate(next: string): void {
    const normalized = next || null;
    if (normalized !== value) onCommit(normalized);
  }

  function commitTime(next: string): void {
    const normalized = next || null;
    if (normalized !== value) onCommit(normalized);
  }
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
    <DatePicker
      compact
      {todayKey}
      ariaLabel={label}
      value={value ?? ''}
      onchange={commitDate}
    />
  {/if}
  <!-- Keeps its space when empty, so saving a date does not move the buttons beside it. -->
  <button
    type="button"
    class={['clear', { empty: !value }]}
    aria-label={`Clear ${label.toLowerCase()}`}
    title={`Clear ${label.toLowerCase()}`}
    onclick={() => {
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
