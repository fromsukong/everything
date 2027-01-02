<script lang="ts">
  import { buildMonthGrid, formatTimeRange, parseDateKey } from '$lib/bkk';
  import type { DaySchedule } from '$lib/types';

  interface Props {
    anchorDate: string;
    todayKey: string;
    schedules: Map<string, DaySchedule>;
    onOpenDay: (dateKey: string) => void;
  }

  let { anchorDate, todayKey, schedules, onOpenDay }: Props = $props();

  const rows = $derived(buildMonthGrid(anchorDate));
  const currentMonth = $derived(parseDateKey(anchorDate)?.month ?? 1);
  const weekdayLabels = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
  const MAX_CHIPS = 4;
  const gridRows = $derived(
    rows.map((row) =>
      row.map((dateKey) => {
        const parts = parseDateKey(dateKey);
        const chips = chipsForDay(dateKey);
        return {
          dateKey,
          dayNum: parts?.day ?? '',
          outside: parts?.month !== currentMonth,
          isToday: dateKey === todayKey,
          visible: chips.visible,
          extra: chips.extra,
        };
      }),
    ),
  );

  interface MonthChip {
    id: string;
    label: string;
    kind: 'allday' | 'event' | 'block' | 'strip';
    color?: string;
    colorIndex?: number | null;
    isArea?: boolean;
  }

  function chipsForDay(dateKey: string): { visible: MonthChip[]; extra: number } {
    const schedule = schedules.get(dateKey);
    if (!schedule) return { visible: [], extra: 0 };
    const chips: MonthChip[] = [];

    for (const ad of schedule.allDayEvents) {
      chips.push({
        id: `ad:${ad.event.calendarKey}:${ad.event.eventId}`,
        label: ad.event.title,
        kind: 'allday',
        color: ad.color,
      });
    }

    const timedEntries: Array<{ sortMin: number; chip: MonthChip }> = [];
    for (const item of schedule.timedItems) {
      if (item.kind === 'block') {
        const time = formatTimeRange(item.startMin, item.endMin).split('–')[0] ?? '';
        timedEntries.push({
          sortMin: item.startMin,
          chip: {
            id: item.id,
            label: `${time} ${item.block.title}`,
            kind: 'block',
            colorIndex: item.colorIndex,
            isArea: item.isArea,
          },
        });
      } else {
        const time = formatTimeRange(item.startMin, item.endMin).split('–')[0] ?? '';
        timedEntries.push({
          sortMin: item.startMin,
          chip: {
            id: item.id,
            label: `${time} ${item.event.title}`,
            kind: 'event',
            color: item.color,
          },
        });
      }
    }
    for (const strip of schedule.projectStrips) {
      timedEntries.push({
        sortMin: strip.startMin,
        chip: {
          id: `strip:${strip.projectId}:${strip.startMin}`,
          label: strip.label,
          kind: 'strip',
          colorIndex: strip.colorIndex,
        },
      });
    }
    timedEntries.sort((a, b) => a.sortMin - b.sortMin);
    for (const entry of timedEntries) {
      chips.push(entry.chip);
    }

    const visible = chips.slice(0, MAX_CHIPS);
    const extra = Math.max(0, chips.length - MAX_CHIPS);
    return { visible, extra };
  }
</script>

<div class="month-shell" aria-label="Month calendar">
  <div class="weekday-row" aria-hidden="true">
    {#each weekdayLabels as label (label)}
      <div class="weekday-cell">{label}</div>
    {/each}
  </div>

  <div class="month-rows" style={`--row-count: ${rows.length}`}>
    {#each gridRows as row, rIdx (rIdx)}
      <div class="month-row">
        {#each row as cell (cell.dateKey)}
          <button
            type="button"
            class={['day-cell', { outside: cell.outside }]}
            aria-label={`Open ${cell.dateKey}`}
            onclick={() => onOpenDay(cell.dateKey)}
          >
            <span class={['day-num', 'tabular', { today: cell.isToday }]}>{cell.dayNum}</span>
            <div class="chip-stack">
              {#each cell.visible as chip (chip.id)}
                {#if chip.kind === 'allday'}
                  <span class="chip chip-allday" style={`--ev-color: ${chip.color ?? 'var(--accent)'}`}>
                    {chip.label}
                  </span>
                {:else if chip.kind === 'event'}
                  <span class="chip chip-event" style={`--ev-color: ${chip.color ?? 'var(--accent)'}`}>
                    {chip.label}
                  </span>
                {:else if chip.kind === 'strip'}
                  <span class="chip chip-strip">{chip.label}</span>
                {:else}
                  <span
                    class={['chip', 'chip-block', { area: chip.isArea && chip.colorIndex === null }]}
                    data-proj={chip.colorIndex ?? undefined}
                  >
                    {chip.label}
                  </span>
                {/if}
              {/each}
              {#if cell.extra > 0}
                <span class="more-label tabular">+{cell.extra} more</span>
              {/if}
            </div>
          </button>
        {/each}
      </div>
    {/each}
  </div>
</div>

<style>
  .month-shell {
    flex: 1;
    min-width: 0;
    min-height: 0;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    overflow: hidden;
    display: flex;
    flex-direction: column;
  }

  .weekday-row {
    display: grid;
    grid-template-columns: repeat(7, minmax(0, 1fr));
    border-bottom: 1px solid var(--border-subtle);
    flex-shrink: 0;
  }

  .weekday-cell {
    padding: 8px 0 6px;
    text-align: center;
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    letter-spacing: 0.04em;
    border-right: 1px solid var(--border-subtle);
  }

  .weekday-cell:last-child {
    border-right: none;
  }

  .month-rows {
    flex: 1;
    min-height: 0;
    display: grid;
    grid-template-rows: repeat(var(--row-count), minmax(0, 1fr));
  }

  .month-row {
    display: grid;
    grid-template-columns: repeat(7, minmax(0, 1fr));
    border-bottom: 1px solid var(--border-subtle);
    min-height: 0;
  }

  .month-row:last-child {
    border-bottom: none;
  }

  .day-cell {
    border: none;
    border-right: 1px solid var(--border-subtle);
    background: transparent;
    padding: 6px;
    display: flex;
    flex-direction: column;
    align-items: stretch;
    gap: 4px;
    text-align: left;
    cursor: pointer;
    min-width: 0;
    min-height: 0;
    overflow: hidden;
  }

  .day-cell:last-child {
    border-right: none;
  }

  .day-cell:hover {
    background: var(--surface-subtle);
  }

  .day-num {
    align-self: center;
    min-width: 24px;
    height: 24px;
    border-radius: 999px;
    display: grid;
    place-items: center;
    font-size: 12px;
    font-weight: 500;
    color: var(--text);
  }

  .day-cell.outside .day-num {
    color: var(--text-muted);
    opacity: 0.65;
  }

  .day-num.today {
    background: var(--accent);
    color: var(--surface);
    font-weight: 600;
  }

  .chip-stack {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
    overflow: hidden;
  }

  .chip {
    display: block;
    font-size: 11px;
    line-height: 1.35;
    padding: 1px 6px;
    border-radius: 4px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .chip-block {
    background: var(--block-bg);
    color: var(--block-text);
    border-left: 3px solid var(--block-border);
  }

  .chip-block.area {
    background: var(--area-bg);
    color: var(--area-text);
    border-left-color: var(--area-border);
  }

  .chip-block[data-proj='0'] { background: var(--proj-0-bg); color: var(--proj-0-text); border-left-color: var(--proj-0-border); }
  .chip-block[data-proj='1'] { background: var(--proj-1-bg); color: var(--proj-1-text); border-left-color: var(--proj-1-border); }
  .chip-block[data-proj='2'] { background: var(--proj-2-bg); color: var(--proj-2-text); border-left-color: var(--proj-2-border); }
  .chip-block[data-proj='3'] { background: var(--proj-3-bg); color: var(--proj-3-text); border-left-color: var(--proj-3-border); }
  .chip-block[data-proj='4'] { background: var(--proj-4-bg); color: var(--proj-4-text); border-left-color: var(--proj-4-border); }
  .chip-block[data-proj='5'] { background: var(--proj-5-bg); color: var(--proj-5-text); border-left-color: var(--proj-5-border); }

  .chip-event,
  .chip-allday {
    background: transparent;
    border: 1px solid var(--ev-color);
    color: var(--text);
  }

  .chip-strip {
    background: var(--strip-bg);
    border: 1px solid var(--strip-border);
    color: var(--strip-text);
    font-style: italic;
  }

  .more-label {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    padding: 0 4px;
  }
</style>
