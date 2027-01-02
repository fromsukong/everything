<script lang="ts">
  import { tick } from 'svelte';
  import {
    addDays,
    addMonths,
    buildMonthGrid,
    formatMonthTitle,
    nowBkkDateKey,
    parseDateKey,
    startOfWeekMonday,
  } from '$lib/bkk';
  import { clampPopoverPosition, formatDisplayDate } from '$lib/date-picker';

  interface Props {
    id?: string;
    value?: string;
    todayKey?: string;
    required?: boolean;
    disabled?: boolean;
    ariaLabel?: string;
    placeholder?: string;
    compact?: boolean;
    onchange?: (next: string) => void;
    onblur?: () => void;
  }

  let {
    id,
    value = $bindable(''),
    todayKey,
    required = false,
    disabled = false,
    ariaLabel,
    placeholder = 'Not set',
    compact = false,
    onchange,
    onblur,
  }: Props = $props();

  const weekdayLabels = ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su'] as const;

  let open = $state(false);
  let displayMonth = $state('');
  let focusedKey = $state('');
  let popoverStyle = $state('left: 8px; top: 8px;');
  let triggerEl = $state<HTMLButtonElement | null>(null);
  let popoverEl = $state<HTMLDivElement | null>(null);
  let rootEl = $state<HTMLSpanElement | null>(null);

  const effectiveToday = $derived(todayKey || nowBkkDateKey());
  const normalizedValue = $derived(value ? value.trim().slice(0, 10) : '');
  const displayLabel = $derived(normalizedValue ? formatDisplayDate(normalizedValue) : '');
  const displayMonthNum = $derived(parseDateKey(displayMonth || effectiveToday)?.month ?? 1);
  const monthTitle = $derived(formatMonthTitle(displayMonth || effectiveToday));
  const gridRows = $derived(
    buildMonthGrid(displayMonth || effectiveToday).map((row) =>
      row.map((dateKey) => {
        const parts = parseDateKey(dateKey);
        return {
          dateKey,
          dayNum: parts?.day ?? '',
          outside: parts?.month !== displayMonthNum,
          isToday: dateKey === effectiveToday,
          isSelected: Boolean(normalizedValue) && dateKey === normalizedValue,
        };
      }),
    ),
  );

  function positionPopover(): void {
    if (!triggerEl || !popoverEl || typeof window === 'undefined') return;
    const rect = triggerEl.getBoundingClientRect();
    const popWidth = popoverEl.offsetWidth || 268;
    const popHeight = popoverEl.offsetHeight || 312;
    const pos = clampPopoverPosition(
      rect,
      popWidth,
      popHeight,
      window.innerWidth,
      window.innerHeight,
    );
    popoverStyle = `left: ${pos.left}px; top: ${pos.top}px;`;
  }

  async function focusGridDay(dateKey: string): Promise<void> {
    focusedKey = dateKey;
    displayMonth = `${dateKey.slice(0, 7)}-01`;
    await tick();
    positionPopover();
    const btn = popoverEl?.querySelector<HTMLButtonElement>(`button[data-date="${dateKey}"]`);
    btn?.focus();
  }

  async function openPicker(): Promise<void> {
    if (disabled) return;
    const initial = parseDateKey(normalizedValue) ? normalizedValue : effectiveToday;
    displayMonth = `${initial.slice(0, 7)}-01`;
    focusedKey = initial;
    open = true;
    await tick();
    positionPopover();
    await focusGridDay(initial);
  }

  function closePicker(restoreFocus = true): void {
    if (!open) return;
    open = false;
    if (restoreFocus) {
      triggerEl?.focus();
    }
    onblur?.();
  }

  function commitValue(next: string): void {
    value = next;
    onchange?.(next);
    closePicker(true);
  }

  function shiftMonth(delta: number): void {
    const base = displayMonth || `${effectiveToday.slice(0, 7)}-01`;
    displayMonth = `${addMonths(base, delta).slice(0, 7)}-01`;
    const nextFocus = addMonths(focusedKey || base, delta);
    focusedKey = nextFocus;
    void tick().then(positionPopover);
  }

  function handleGridKeydown(event: KeyboardEvent): void {
    const current = focusedKey || (parseDateKey(normalizedValue) ? normalizedValue : effectiveToday);
    let target: string | null = null;
    switch (event.key) {
      case 'ArrowLeft':
        target = addDays(current, -1);
        break;
      case 'ArrowRight':
        target = addDays(current, 1);
        break;
      case 'ArrowUp':
        target = addDays(current, -7);
        break;
      case 'ArrowDown':
        target = addDays(current, 7);
        break;
      case 'Home':
        target = startOfWeekMonday(current);
        break;
      case 'End':
        target = addDays(startOfWeekMonday(current), 6);
        break;
      case 'PageUp':
        target = addMonths(current, event.shiftKey ? -12 : -1);
        break;
      case 'PageDown':
        target = addMonths(current, event.shiftKey ? 12 : 1);
        break;
      case 'Escape':
        event.preventDefault();
        event.stopPropagation();
        closePicker(true);
        return;
      default:
        return;
    }
    event.preventDefault();
    event.stopPropagation();
    void focusGridDay(target);
  }

  function handlePopoverKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      closePicker(true);
    }
  }

  function handleWindowPointerDown(event: PointerEvent): void {
    if (!open || !rootEl) return;
    const target = event.target as Node | null;
    if (target && !rootEl.contains(target)) {
      closePicker(false);
    }
  }

  function handleWindowResize(): void {
    if (open) positionPopover();
  }

  function handleWindowScroll(event: Event): void {
    if (!open || !popoverEl) return;
    const target = event.target as Node | null;
    if (target && popoverEl.contains(target)) return;
    positionPopover();
  }
</script>

<svelte:window
  onpointerdown={handleWindowPointerDown}
  onresize={handleWindowResize}
  onscrollcapture={handleWindowScroll}
/>

<span class={['dp-root', { compact }]} bind:this={rootEl}>
  <button
    bind:this={triggerEl}
    {id}
    type="button"
    {disabled}
    class={['dp-trigger', 'tabular', { compact, empty: !displayLabel }]}
    aria-haspopup="dialog"
    aria-expanded={open}
    aria-label={ariaLabel}
    onclick={() => {
      if (open) closePicker(true);
      else void openPicker();
    }}
  >
    <span class="dp-value">{displayLabel || placeholder}</span>
    <svg
      class="dp-icon"
      width="14"
      height="14"
      viewBox="0 0 16 16"
      fill="none"
      aria-hidden="true"
    >
      <rect x="2" y="3.2" width="12" height="10.8" rx="1.8" stroke="currentColor" stroke-width="1.3" />
      <path d="M2 6.5h12M5.5 1.8v2.6M10.5 1.8v2.6" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" />
    </svg>
  </button>

  {#if open}
    <!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
    <div
      bind:this={popoverEl}
      class="dp-popover"
      style={popoverStyle}
      role="dialog"
      aria-label={ariaLabel ? `Choose ${ariaLabel.toLowerCase()}` : 'Choose date'}
      tabindex="-1"
      onkeydown={handlePopoverKeydown}
      onclick={(e) => e.stopPropagation()}
    >
      <div class="dp-head">
        <button
          type="button"
          class="dp-nav"
          aria-label="Previous month"
          onclick={() => shiftMonth(-1)}
        >
          ‹
        </button>
        <span class="dp-title" aria-live="polite">{monthTitle}</span>
        <button
          type="button"
          class="dp-nav"
          aria-label="Next month"
          onclick={() => shiftMonth(1)}
        >
          ›
        </button>
      </div>

      <div class="dp-weekdays" aria-hidden="true">
        {#each weekdayLabels as label (label)}
          <span>{label}</span>
        {/each}
      </div>

      <div class="dp-grid" role="grid" aria-label={monthTitle} tabindex="-1" onkeydown={handleGridKeydown}>
        {#each gridRows as row, rIdx (rIdx)}
          <div class="dp-row" role="row">
            {#each row as cell (cell.dateKey)}
              <button
                type="button"
                role="gridcell"
                data-date={cell.dateKey}
                tabindex={cell.dateKey === focusedKey ? 0 : -1}
                class={[
                  'dp-day',
                  'tabular',
                  {
                    outside: cell.outside,
                    today: cell.isToday,
                    selected: cell.isSelected,
                  },
                ]}
                aria-label={formatDisplayDate(cell.dateKey)}
                aria-selected={cell.isSelected}
                aria-current={cell.isToday ? 'date' : undefined}
                onclick={() => commitValue(cell.dateKey)}
              >
                {cell.dayNum}
              </button>
            {/each}
          </div>
        {/each}
      </div>

      <div class="dp-foot">
        <button type="button" class="dp-action" onclick={() => commitValue(effectiveToday)}>
          Today
        </button>
        {#if !required && normalizedValue}
          <button type="button" class="dp-action clear" onclick={() => commitValue('')}>
            Clear
          </button>
        {/if}
      </div>
    </div>
  {/if}
</span>

<style>
  .dp-root {
    position: relative;
    display: inline-flex;
    width: 100%;
    min-width: 0;
  }

  .dp-root.compact {
    width: auto;
  }

  .dp-trigger {
    display: inline-flex;
    align-items: center;
    justify-content: space-between;
    gap: 6px;
    width: 100%;
    min-width: 122px;
    height: 36px;
    padding: 0 9px 0 10px;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
    font-weight: 400;
    cursor: pointer;
    text-align: left;
  }

  .dp-trigger.compact {
    width: auto;
    height: 30px;
    min-width: 120px;
    padding: 0 8px 0 9px;
  }

  .dp-trigger:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .dp-trigger:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .dp-trigger.empty .dp-value {
    color: var(--text-muted);
  }

  .dp-value {
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .dp-icon {
    flex-shrink: 0;
    color: var(--text-muted);
  }

  .dp-popover {
    position: fixed;
    z-index: 1000;
    width: 268px;
    padding: 12px;
    border-radius: var(--radius-xl);
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-popover);
    user-select: none;
  }

  .dp-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
    gap: 6px;
  }

  .dp-title {
    font-size: 13px;
    font-weight: 600;
    color: var(--text);
  }

  .dp-nav {
    width: 28px;
    height: 28px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text-secondary);
    font-size: 18px;
    line-height: 1;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .dp-nav:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .dp-weekdays {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    text-align: center;
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    margin-bottom: 4px;
  }

  .dp-grid {
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .dp-row {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    place-items: center;
  }

  .dp-day {
    width: 32px;
    height: 32px;
    padding: 0;
    border: 1px solid transparent;
    border-radius: 50%;
    background: transparent;
    color: var(--text);
    font-size: 12px;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .dp-day:hover:not(.selected) {
    background: var(--surface-hover);
  }

  .dp-day.outside {
    color: var(--text-muted);
    opacity: 0.55;
  }

  .dp-day.today {
    border-color: var(--accent);
    color: var(--accent-text);
    font-weight: 600;
  }

  .dp-day.selected {
    background: var(--accent);
    border-color: var(--accent);
    color: var(--accent-on);
    font-weight: 600;
    opacity: 1;
  }

  .dp-foot {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid var(--border-subtle);
  }

  .dp-action {
    border: none;
    background: transparent;
    color: var(--accent-text);
    font-size: 12px;
    font-weight: 500;
    padding: 4px 8px;
    border-radius: var(--radius-md);
    cursor: pointer;
  }

  .dp-action:hover {
    background: var(--accent-soft);
  }

  .dp-action.clear {
    color: var(--text-muted);
  }

  .dp-action.clear:hover {
    background: var(--surface-hover);
    color: var(--text);
  }
</style>
