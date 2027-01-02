<script lang="ts">
  import { buildMonthGrid, formatTimeRange, minutesToHHMM, parseDateKey } from '$lib/bkk';
  import { layoutMonthWeek, layoutSpanRows } from '$lib/spans';
  import type { DaySchedule } from '$lib/types';
  import SpanBar from './SpanBar.svelte';

  interface Props {
    anchorDate: string;
    todayKey: string;
    schedules: Map<string, DaySchedule>;
    onOpenDay: (dateKey: string) => void;
  }

  let { anchorDate, todayKey, schedules, onOpenDay }: Props = $props();

  /** Space above the first line (padding and day number) and below the last, per cell. */
  const HEAD_PX = 32;
  const FOOT_PX = 3;
  const LINE_PX = 18;
  const GAP_PX = 2;

  let rowsHeight = $state(0);

  const rows = $derived(buildMonthGrid(anchorDate));
  const currentMonth = $derived(parseDateKey(anchorDate)?.month ?? 1);
  const weekdayLabels = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'];
  /** Lines of bars and chips that fit in one cell; 4 until the grid has been measured. */
  const capacity = $derived.by(() => {
    if (rowsHeight <= 0) return 4;
    const room = rowsHeight / rows.length - HEAD_PX - FOOT_PX;
    return Math.max(1, Math.floor((room + GAP_PX) / (LINE_PX + GAP_PX)));
  });

  interface MonthChip {
    id: string;
    label: string;
    tooltip: string;
    sortMin: number;
    kind: 'event' | 'block' | 'strip' | 'request';
    color?: string;
    colorIndex?: number | null;
    isArea?: boolean;
    failed?: boolean;
  }

  const weeks = $derived(
    rows.map((row) => {
      const dayChips = row.map(chipsForDay);
      const segments = layoutSpanRows(
        row.flatMap((dateKey) => schedules.get(dateKey)?.spanEvents ?? []),
        row,
      );
      const layout = layoutMonthWeek(
        segments,
        dayChips.map((chips) => chips.length),
        capacity,
      );
      return {
        bars: layout.bars,
        cells: row.map((dateKey, col) => {
          const parts = parseDateKey(dateKey);
          const column = layout.columns[col];
          return {
            dateKey,
            col,
            dayNum: parts?.day ?? '',
            outside: parts?.month !== currentMonth,
            isToday: dateKey === todayKey,
            chips: (column?.chipRows ?? []).flatMap((line, i) => {
              const chip = dayChips[col]?.[i];
              return chip ? [{ ...chip, line }] : [];
            }),
            more: column?.more ?? 0,
          };
        }),
      };
    }),
  );

  function chipsForDay(dateKey: string): MonthChip[] {
    const schedule = schedules.get(dateKey);
    if (!schedule) return [];
    const chips: MonthChip[] = [];
    for (const item of schedule.timedItems) {
      const time = minutesToHHMM(item.startMin);
      const range = formatTimeRange(item.startMin, item.endMin);
      if (item.kind === 'block') {
        chips.push({
          id: item.id,
          label: `${time} ${item.block.title}`,
          tooltip: `${item.block.title} · ${range}`,
          sortMin: item.startMin,
          kind: 'block',
          colorIndex: item.colorIndex,
          isArea: item.isArea,
        });
      } else if (item.kind === 'request') {
        const failed = item.request.status === 'failed';
        chips.push({
          id: item.id,
          label: `${time} ${item.request.title}`,
          tooltip: `${item.request.title} · ${range} (${failed ? 'failed on phone' : 'waiting for phone'})`,
          sortMin: item.startMin,
          kind: 'request',
          color: item.color,
          failed,
        });
      } else {
        chips.push({
          id: item.id,
          label: `${time} ${item.event.title}`,
          tooltip: `${item.event.title} · ${range} (${item.calendar?.name ?? 'Calendar'})`,
          sortMin: item.startMin,
          kind: 'event',
          color: item.color,
        });
      }
    }
    for (const strip of schedule.projectStrips) {
      chips.push({
        id: `strip:${strip.projectId}:${strip.startMin}`,
        label: strip.label,
        tooltip: strip.label,
        sortMin: strip.startMin,
        kind: 'strip',
        colorIndex: strip.colorIndex,
      });
    }
    return chips.sort((a, b) => a.sortMin - b.sortMin);
  }
</script>

<div class="month-shell" aria-label="Month calendar">
  <div class="weekday-row" aria-hidden="true">
    {#each weekdayLabels as label (label)}
      <div class="weekday-cell">{label}</div>
    {/each}
  </div>

  <div class="month-rows" style={`--row-count: ${rows.length}`} bind:clientHeight={rowsHeight}>
    {#each weeks as week, rIdx (rIdx)}
      <div class="month-row">
        {#each week.cells as cell (cell.dateKey)}
          <button
            type="button"
            class={['day-cell', { outside: cell.outside }]}
            aria-label={`Open ${cell.dateKey}`}
            onclick={() => onOpenDay(cell.dateKey)}
          >
            <span class={['day-num', 'tabular', { today: cell.isToday }]}>{cell.dayNum}</span>
          </button>
        {/each}

        <!-- Laid over the cells so a bar can run across several of them. -->
        <div class="lines">
          {#each week.bars as segment (segment.span.id)}
            <SpanBar
              {segment}
              onOpen={(col) => onOpenDay(week.cells[col]?.dateKey ?? anchorDate)}
            />
          {/each}
          {#each week.cells as cell (cell.dateKey)}
            {#each cell.chips as chip (chip.id)}
              <button
                type="button"
                tabindex="-1"
                class={[
                  'chip',
                  `chip-${chip.kind}`,
                  {
                    area: chip.kind === 'block' && chip.isArea && chip.colorIndex === null,
                    failed: chip.failed === true,
                  },
                ]}
                data-proj={chip.kind === 'block' ? (chip.colorIndex ?? undefined) : undefined}
                style={`grid-column: ${cell.col + 1}; grid-row: ${chip.line + 1}; --ev-color: ${chip.color ?? 'var(--accent)'};`}
                title={chip.tooltip}
                onclick={() => onOpenDay(cell.dateKey)}
              >
                {chip.label}
              </button>
            {/each}
            {#if cell.more > 0}
              <button
                type="button"
                tabindex="-1"
                class="more-label tabular"
                style={`grid-column: ${cell.col + 1}; grid-row: ${capacity};`}
                onclick={() => onOpenDay(cell.dateKey)}
              >
                +{cell.more} more
              </button>
            {/if}
          {/each}
        </div>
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
    position: relative;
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
    color: var(--accent-on);
    font-weight: 600;
  }

  .lines {
    position: absolute;
    top: 32px;
    bottom: 0;
    left: 0;
    right: 0;
    display: grid;
    grid-template-columns: repeat(7, minmax(0, 1fr));
    grid-auto-rows: 18px;
    row-gap: 2px;
    align-content: start;
    overflow: hidden;
    pointer-events: none;
  }

  .chip {
    display: block;
    min-width: 0;
    height: 18px;
    margin: 0 3px 0 4px;
    padding: 0 6px;
    border: 1px solid transparent;
    border-radius: var(--radius-sm);
    font-size: 11px;
    line-height: 16px;
    text-align: left;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    cursor: pointer;
    pointer-events: auto;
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

  .chip-event {
    background: transparent;
    border-color: var(--ev-color);
    color: var(--text);
  }

  .chip-request {
    background: color-mix(in srgb, var(--ev-color) 6%, var(--surface));
    border: 1px dashed var(--ev-color);
    color: var(--text);
    font-style: italic;
  }

  .chip-request.failed {
    border-color: var(--danger);
    background: var(--danger-soft);
    color: var(--danger);
  }

  .chip-strip {
    background: var(--strip-bg);
    border-color: var(--strip-border);
    color: var(--strip-text);
    font-style: italic;
  }

  .more-label {
    min-width: 0;
    margin: 0 3px 0 4px;
    padding: 0 6px;
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    font-size: 11px;
    font-weight: 600;
    text-align: left;
    white-space: nowrap;
    overflow: hidden;
    color: var(--text-secondary);
    cursor: pointer;
    pointer-events: auto;
  }

  .more-label:hover {
    background: var(--surface-hover);
  }
</style>
