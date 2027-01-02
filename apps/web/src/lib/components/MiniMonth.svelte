<script lang="ts">
  import { addMonths, buildMonthGrid, formatMonthTitle, parseDateKey, startOfWeekMonday } from '$lib/bkk';
  import type { CalendarViewMode } from '$lib/types';

  interface Props {
    anchorDate: string;
    todayKey: string;
    view: CalendarViewMode;
    onSelectDate: (dateKey: string) => void;
  }

  let { anchorDate, todayKey, view, onSelectDate }: Props = $props();

  let displayMonth = $state('');

  $effect(() => {
    displayMonth = anchorDate.slice(0, 7) + '-01';
  });

  const gridRows = $derived(
    buildMonthGrid(displayMonth || anchorDate).map((row) => ({
      band: inSelectedWeek(row[0] ?? ''),
      cells: row.map((dateKey) => {
        const parts = parseDateKey(dateKey);
        return {
          dateKey,
          dayNum: parts?.day ?? '',
          outside: parts?.month !== displayMonthNum,
          isToday: dateKey === todayKey,
          isSelected: dateKey === anchorDate,
        };
      }),
    })),
  );
  const displayMonthNum = $derived(parseDateKey(displayMonth || anchorDate)?.month ?? 1);
  const weekStart = $derived(startOfWeekMonday(anchorDate));
  const title = $derived(formatMonthTitle(displayMonth || anchorDate));
  const weekdayLabels = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];

  function inSelectedWeek(dateKey: string): boolean {
    if (view !== 'week') return false;
    return startOfWeekMonday(dateKey) === weekStart;
  }
</script>

<section class="mini-month" aria-label="Mini calendar">
  <div class="mini-head">
    <span class="mini-title">{title}</span>
    <div class="mini-nav">
      <button
        type="button"
        class="mini-arrow"
        aria-label="Previous month"
        onclick={() => (displayMonth = addMonths(displayMonth || anchorDate, -1))}
      >
        ‹
      </button>
      <button
        type="button"
        class="mini-arrow"
        aria-label="Next month"
        onclick={() => (displayMonth = addMonths(displayMonth || anchorDate, 1))}
      >
        ›
      </button>
    </div>
  </div>

  <div class="mini-weekdays" aria-hidden="true">
    {#each weekdayLabels as label, idx (idx)}
      <span>{label}</span>
    {/each}
  </div>

  <div class="mini-grid">
    {#each gridRows as row, rIdx (rIdx)}
      <div class={['mini-row', { 'week-band': row.band }]}>
        {#each row.cells as cell (cell.dateKey)}
          <button
            type="button"
            class={[
              'mini-day',
              'tabular',
              { outside: cell.outside, today: cell.isToday, selected: cell.isSelected && !cell.isToday },
            ]}
            aria-label={cell.dateKey}
            aria-current={cell.isToday ? 'date' : undefined}
            onclick={() => onSelectDate(cell.dateKey)}
          >
            {cell.dayNum}
          </button>
        {/each}
      </div>
    {/each}
  </div>
</section>

<style>
  .mini-month {
    padding: 0 4px;
    user-select: none;
  }

  .mini-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 6px;
    padding: 0 4px;
  }

  .mini-title {
    font-size: 13px;
    font-weight: 500;
    color: var(--text);
  }

  .mini-nav {
    display: flex;
    gap: 2px;
  }

  .mini-arrow {
    width: 24px;
    height: 24px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text-muted);
    font-size: 16px;
    line-height: 1;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .mini-arrow:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .mini-weekdays {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    text-align: center;
    font-size: 10px;
    font-weight: 500;
    color: var(--text-muted);
    margin-bottom: 4px;
  }

  .mini-grid {
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .mini-row {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    place-items: center;
    border-radius: 999px;
  }

  .mini-row.week-band {
    background: color-mix(in srgb, var(--accent-soft) 55%, transparent);
  }

  .mini-day {
    width: 26px;
    height: 26px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text);
    font-size: 11px;
    cursor: pointer;
    display: grid;
    place-items: center;
    padding: 0;
  }

  .mini-day:hover:not(.today) {
    background: var(--surface-hover);
  }

  .mini-day.outside {
    color: var(--text-muted);
    opacity: 0.65;
  }

  .mini-day.selected {
    background: var(--accent-soft);
    color: var(--accent-text);
    font-weight: 600;
  }

  .mini-day.today {
    background: var(--accent);
    color: var(--accent-on);
    font-weight: 600;
  }
</style>
