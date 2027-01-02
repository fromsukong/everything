<script lang="ts">
  import { untrack } from 'svelte';
  import {
    type ByWhenKind,
    type LifePeriods,
    applyByWhenChoice,
    byWhenOptions,
    inferByWhenChoice,
  } from '$lib/periods';
  import DatePicker from './DatePicker.svelte';

  interface Props {
    id?: string;
    periods: LifePeriods | null;
    startDate: string;
    targetDate: string;
    todayKey: string;
    fallbackStartDate?: string;
    disabled?: boolean;
    onchange: (next: { startDate: string; targetDate: string }) => void;
  }

  let {
    id,
    periods,
    startDate,
    targetDate,
    todayKey,
    fallbackStartDate = '',
    disabled = false,
    onchange,
  }: Props = $props();

  // Remember the original start date so switching back from "Next quarter" restores it.
  const baseStartDate = untrack(() => {
    const initialKind = inferByWhenChoice(startDate, targetDate, periods);
    return initialKind === 'next_quarter' ? fallbackStartDate : startDate;
  });

  let pickingCustom = $state(
    untrack(() => inferByWhenChoice(startDate, targetDate, periods) === 'custom'),
  );

  const options = $derived(byWhenOptions(periods));
  const activeKind = $derived<ByWhenKind>(
    pickingCustom ? 'custom' : inferByWhenChoice(startDate, targetDate, periods),
  );

  function selectOption(kind: ByWhenKind): void {
    if (disabled) return;
    if (kind === 'custom') {
      pickingCustom = true;
      return;
    }
    pickingCustom = false;
    const next = applyByWhenChoice(
      kind,
      { startDate, targetDate },
      baseStartDate,
      periods,
      fallbackStartDate,
    );
    onchange(next);
  }

  function handleCustomDate(picked: string): void {
    const cleaned = picked.trim();
    if (!cleaned) {
      pickingCustom = false;
      onchange(
        applyByWhenChoice(
          'none',
          { startDate, targetDate },
          baseStartDate,
          periods,
          fallbackStartDate,
        ),
      );
      return;
    }
    let nextStart = startDate.trim();
    if (nextStart && cleaned < nextStart) {
      const candidate = baseStartDate.trim();
      nextStart = candidate && candidate <= cleaned ? candidate : fallbackStartDate;
    }
    onchange({ startDate: nextStart, targetDate: cleaned });
  }
</script>

<div class="by-when" {id}>
  <div class="chips" role="group" aria-label="By when">
    {#each options as opt (opt.kind)}
      <button
        type="button"
        class={['chip', { active: activeKind === opt.kind }]}
        aria-pressed={activeKind === opt.kind}
        {disabled}
        onclick={() => selectOption(opt.kind)}
      >
        {opt.label}
      </button>
    {/each}
  </div>

  {#if activeKind === 'custom'}
    <div class="picker-row">
      <DatePicker
        id={id ? `${id}-date` : undefined}
        value={targetDate}
        {todayKey}
        {disabled}
        ariaLabel="Pick a date"
        placeholder="Choose a date"
        onchange={handleCustomDate}
      />
    </div>
  {/if}
</div>

<style>
  .by-when {
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-width: 0;
  }

  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }

  .chip {
    height: 30px;
    padding: 0 11px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
    white-space: nowrap;
  }

  .chip:hover:not(:disabled) {
    background: var(--surface-hover);
    color: var(--text);
  }

  .chip.active {
    background: var(--accent-soft);
    border-color: var(--accent);
    color: var(--accent-text);
  }

  .chip:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .picker-row {
    max-width: 220px;
  }
</style>
