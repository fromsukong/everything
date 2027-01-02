<script lang="ts">
  import type { ActualSpan } from '$lib/actual';
  import { formatTimeRange } from '$lib/bkk';
  import { eventRequestStatusLabel, formatPeopleSummary } from '$lib/events';
  import { layoutOverlappingItems } from '$lib/layout';
  import type {
    CalendarEventRequest,
    DaySchedule,
    DayTimelineItem,
    DeviceCalendar,
    DeviceCalendarEvent,
    PlanBlockOccurrence,
    PopoverAnchor,
  } from '$lib/types';
  import ActualLane from './ActualLane.svelte';

  interface DragGhost {
    dateKey: string;
    startMin: number;
    endMin: number;
    title: string;
    kind: 'create' | 'move' | 'resize' | 'task';
  }

  interface Props {
    dateKey: string;
    colIndex: number;
    hourHeight: number;
    isToday: boolean;
    nowMinutes: number;
    schedule: DaySchedule;
    selectedBlockKey: string | null;
    draggingBlockKey: string | null;
    ghost: DragGhost | null;
    onColumnPointerDown: (e: PointerEvent, dateKey: string, colIndex: number) => void;
    onBlockPointerDown: (
      e: PointerEvent,
      block: PlanBlockOccurrence,
      startMin: number,
      endMin: number,
      colIndex: number,
      mode: 'move' | 'resize',
    ) => void;
    onBlockClick: (block: PlanBlockOccurrence, startMin: number, endMin: number, anchor: PopoverAnchor) => void;
    onSelectEvent?: (event: DeviceCalendarEvent, calendar: DeviceCalendar | undefined, anchor: PopoverAnchor) => void;
    onCancelRequest?: (request: CalendarEventRequest) => void;
    onTaskDragOver: (e: DragEvent, dateKey: string) => void;
    onTaskDrop: (e: DragEvent, dateKey: string) => void;
    onTaskDragLeave: (e: DragEvent, dateKey: string) => void;
    /** `null` when the Actual lane is off. */
    actualSpans: ActualSpan[] | null;
    onSelectActual: (span: ActualSpan, dateKey: string, anchor: PopoverAnchor) => void;
  }

  let {
    dateKey,
    colIndex,
    hourHeight,
    isToday,
    nowMinutes,
    schedule,
    selectedBlockKey,
    draggingBlockKey,
    ghost,
    onColumnPointerDown,
    onBlockPointerDown,
    onBlockClick,
    onSelectEvent,
    onCancelRequest,
    onTaskDragOver,
    onTaskDrop,
    onTaskDragLeave,
    actualSpans,
    onSelectActual,
  }: Props = $props();

  const hours = Array.from({ length: 24 }, (_, i) => i);
  const pxPerMin = $derived(hourHeight / 60);

  const laidOut = $derived(
    layoutOverlappingItems<DayTimelineItem>(
      schedule.timedItems,
      (item) => item.startMin,
      (item) => item.endMin,
    ).map((placed) => ({
      ...placed,
      selKey: placed.item.kind === 'block' ? blockSelectionKey(placed.item.block) : '',
      isShort: placed.endMin - placed.startMin <= 30,
      timeLabel: formatTimeRange(placed.startMin, placed.endMin),
      peopleText:
        placed.item.kind === 'event' ? formatPeopleSummary(placed.item.event.people) : '',
      reqFailed: placed.item.kind === 'request' && placed.item.request.status === 'failed',
      reqStatus:
        placed.item.kind === 'request' ? eventRequestStatusLabel(placed.item.request.status) : '',
    })),
  );

  function blockSelectionKey(block: PlanBlockOccurrence): string {
    return `${block.id}:${block.date}`;
  }

  function itemStyle(startMin: number, endMin: number, col: number, totalCols: number): string {
    const top = startMin * pxPerMin;
    const height = Math.max(16, (endMin - startMin) * pxPerMin - 2);
    // The plan shares the column with the Actual lane when that is on.
    const plan = '(100% - var(--lane-w, 0px))';
    return `top: ${top}px; height: ${height}px; left: calc(${plan} * ${col / totalCols} + 2px); width: calc(${plan} / ${totalCols} - 4px);`;
  }
</script>

<div
  class={['day-col', { 'with-actual': actualSpans !== null }]}
  data-date={dateKey}
  data-col={colIndex}
  role="gridcell"
  aria-label={dateKey}
  tabindex="-1"
  style={`height: ${24 * hourHeight}px;`}
  onpointerdown={(e) => onColumnPointerDown(e, dateKey, colIndex)}
  ondragover={(e) => onTaskDragOver(e, dateKey)}
  ondrop={(e) => onTaskDrop(e, dateKey)}
  ondragleave={(e) => onTaskDragLeave(e, dateKey)}
>
  {#each hours as h (h)}
    <div class="hour-slot" style={`top: ${h * hourHeight}px; height: ${hourHeight}px;`}></div>
  {/each}

  {#each schedule.projectStrips as strip (`${strip.projectId}:${strip.startMin}:${strip.endMin}`)}
    <div
      class="project-strip"
      style={`top: ${strip.startMin * pxPerMin}px; height: ${Math.max(18, (strip.endMin - strip.startMin) * pxPerMin - 2)}px;`}
      title={strip.label}
    >
      <span class="strip-label tabular">{strip.label}</span>
    </div>
  {/each}

  {#each laidOut as placed (placed.item.id)}
    {#if placed.item.kind === 'event'}
      <button
        type="button"
        class="event-card"
        style={`${itemStyle(placed.startMin, placed.endMin, placed.column, placed.totalColumns)} --ev-color: ${placed.item.color};`}
        title={`${placed.item.event.title} · ${placed.timeLabel} (${placed.item.calendar?.name ?? 'Calendar'})${placed.peopleText ? ` · ${placed.peopleText}` : ''}`}
        onpointerdown={(e) => e.stopPropagation()}
        onclick={(e) => {
          if (placed.item.kind !== 'event') return;
          e.stopPropagation();
          const rect = e.currentTarget.getBoundingClientRect();
          const anchor = e.detail === 0 ? { x: rect.right, y: rect.top } : { x: e.clientX, y: e.clientY };
          onSelectEvent?.(placed.item.event, placed.item.calendar, anchor);
        }}
      >
        <div class="item-title">{placed.item.event.title}</div>
        {#if !placed.isShort}
          <div class="item-time tabular">{placed.timeLabel}{placed.peopleText ? ` · ${placed.peopleText}` : ''}</div>
        {:else if placed.peopleText}
          <div class="item-people-inline">{placed.peopleText}</div>
        {/if}
      </button>
    {:else if placed.item.kind === 'request'}
      <div
        class={['request-card', { failed: placed.reqFailed }]}
        data-request-id={placed.item.request.id}
        style={`${itemStyle(placed.startMin, placed.endMin, placed.column, placed.totalColumns)} --ev-color: ${placed.item.color};`}
        title={`${placed.item.request.title} · ${placed.timeLabel} (${placed.reqStatus})`}
        onpointerdown={(e) => e.stopPropagation()}
        role="group"
        aria-label={`${placed.item.request.title}, ${placed.reqStatus}`}
      >
        <div class="item-title">{placed.item.request.title}</div>
        <div class="req-foot">
          <span class="item-time req-status">{placed.reqStatus}</span>
          {#if !placed.reqFailed && onCancelRequest}
            <button
              type="button"
              class="req-cancel"
              aria-label={`Cancel ${placed.item.request.title}`}
              onclick={(e) => {
                if (placed.item.kind !== 'request') return;
                e.stopPropagation();
                onCancelRequest(placed.item.request);
              }}
            >
              Cancel
            </button>
          {/if}
        </div>
      </div>
    {:else}
      <div
        class={[
          'block-card',
          {
            area: placed.item.isArea && placed.item.colorIndex === null,
            selected: selectedBlockKey === placed.selKey,
            ghosted: draggingBlockKey === placed.selKey,
            compact: placed.isShort,
          },
        ]}
        data-block-id={placed.item.block.id}
        data-proj={placed.item.colorIndex ?? undefined}
        style={itemStyle(placed.startMin, placed.endMin, placed.column, placed.totalColumns)}
        role="button"
        tabindex="0"
        aria-label={`${placed.item.block.title}, ${placed.timeLabel}`}
        onpointerdown={(e) => {
          if (placed.item.kind === 'block') {
            onBlockPointerDown(e, placed.item.block, placed.startMin, placed.endMin, colIndex, 'move');
          }
        }}
        onkeydown={(e) => {
          if (placed.item.kind === 'block' && (e.key === 'Enter' || e.key === ' ')) {
            e.preventDefault();
            const rect = e.currentTarget.getBoundingClientRect();
            onBlockClick(placed.item.block, placed.startMin, placed.endMin, {
              x: rect.right,
              y: rect.top,
            });
          }
        }}
      >
        <div class="block-body">
          <div class="item-title">
            {placed.item.block.title}{#if placed.item.block.repeat}<span class="repeat-dot" title="Repeating">↻</span>{/if}
          </div>
          {#if !placed.isShort}
            <div class="item-time tabular">
              {placed.timeLabel}{#if placed.item.paraLabel} · {placed.item.paraLabel}{/if}
            </div>
          {/if}
        </div>
        <div
          class="resize-handle"
          role="presentation"
          onpointerdown={(e) => {
            if (placed.item.kind === 'block') {
              onBlockPointerDown(e, placed.item.block, placed.startMin, placed.endMin, colIndex, 'resize');
            }
          }}
        ></div>
      </div>
    {/if}
  {/each}

  {#if actualSpans !== null}
    <ActualLane {dateKey} spans={actualSpans} {pxPerMin} onSelect={onSelectActual} />
  {/if}

  {#if ghost && ghost.dateKey === dateKey}
    <div
      class={['drag-ghost', `ghost-${ghost.kind}`]}
      style={`top: ${ghost.startMin * pxPerMin}px; height: ${Math.max(18, (ghost.endMin - ghost.startMin) * pxPerMin - 2)}px;`}
    >
      <div class="item-title">{ghost.title || '(New block)'}</div>
      <div class="item-time tabular">{formatTimeRange(ghost.startMin, ghost.endMin)}</div>
    </div>
  {/if}

  {#if isToday}
    <div class="now-line" style={`top: ${nowMinutes * pxPerMin}px;`} aria-hidden="true">
      <span class="now-dot"></span>
    </div>
  {/if}
</div>

<style>
  .day-col {
    position: relative;
    border-right: 1px solid var(--border-subtle);
    min-width: 0;
    user-select: none;
    touch-action: none;
  }

  .day-col:last-child {
    border-right: none;
  }

  .day-col.with-actual {
    --lane-w: clamp(30px, 30%, 220px);
  }

  .hour-slot {
    position: absolute;
    left: 0;
    right: 0;
    border-top: 1px solid var(--border-subtle);
    pointer-events: none;
  }

  .hour-slot::after {
    content: '';
    position: absolute;
    left: 0;
    right: 0;
    top: 50%;
    border-top: 1px dashed color-mix(in srgb, var(--border-subtle) 55%, transparent);
  }

  .project-strip {
    position: absolute;
    left: 2px;
    right: calc(var(--lane-w, 0px) + 2px);
    border-radius: 6px;
    background: var(--strip-bg);
    border: 1px solid var(--strip-border);
    padding: 2px 6px;
    pointer-events: none;
    overflow: hidden;
    z-index: 1;
  }

  .strip-label {
    font-size: 10px;
    font-weight: 500;
    color: var(--strip-text);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    display: block;
  }

  .event-card {
    position: absolute;
    display: block;
    text-align: left;
    font: inherit;
    border-radius: 6px;
    border: 1.5px solid var(--ev-color);
    background: color-mix(in srgb, var(--ev-color) 8%, var(--surface));
    color: var(--text);
    padding: 3px 6px;
    overflow: hidden;
    z-index: 2;
    pointer-events: auto;
    cursor: pointer;
  }

  .event-card:hover {
    background: color-mix(in srgb, var(--ev-color) 14%, var(--surface));
    z-index: 4;
  }

  .item-people-inline {
    font-size: 10px;
    line-height: 1.1;
    color: var(--text-secondary);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .request-card {
    position: absolute;
    border-radius: 6px;
    border: 1.5px dashed var(--ev-color);
    background: color-mix(in srgb, var(--ev-color) 6%, var(--surface));
    color: var(--text);
    padding: 3px 6px;
    overflow: hidden;
    z-index: 2;
    pointer-events: auto;
  }

  .request-card.failed {
    border-color: var(--danger);
    background: var(--danger-soft);
    color: var(--danger);
  }

  .req-foot {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 4px;
    min-width: 0;
    margin-top: 1px;
  }

  .req-status {
    font-style: italic;
  }

  .req-cancel {
    flex-shrink: 0;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    border-radius: 999px;
    font-size: 10px;
    font-weight: 500;
    line-height: 1;
    padding: 2px 6px;
    cursor: pointer;
  }

  .req-cancel:hover {
    background: var(--danger-soft);
    border-color: var(--danger-border);
    color: var(--danger);
  }

  .block-card {
    position: absolute;
    border-radius: 6px;
    background: var(--block-bg);
    color: var(--block-text);
    border: 1px solid color-mix(in srgb, var(--block-border) 25%, transparent);
    border-left: 3px solid var(--block-border);
    overflow: hidden;
    cursor: grab;
    z-index: 3;
    transition: opacity 80ms ease, box-shadow 80ms ease;
  }

  .block-card:hover {
    border-color: color-mix(in srgb, var(--block-border) 50%, transparent);
    z-index: 4;
  }

  .block-card.selected {
    outline: 2px solid var(--accent);
    outline-offset: -1px;
    z-index: 5;
  }

  .block-card.ghosted {
    opacity: 0.4;
  }

  .block-card.area {
    background: var(--area-bg);
    color: var(--area-text);
    border-left-color: var(--area-border);
  }

  .block-card[data-proj='0'] { background: var(--proj-0-bg); color: var(--proj-0-text); border-left-color: var(--proj-0-border); }
  .block-card[data-proj='1'] { background: var(--proj-1-bg); color: var(--proj-1-text); border-left-color: var(--proj-1-border); }
  .block-card[data-proj='2'] { background: var(--proj-2-bg); color: var(--proj-2-text); border-left-color: var(--proj-2-border); }
  .block-card[data-proj='3'] { background: var(--proj-3-bg); color: var(--proj-3-text); border-left-color: var(--proj-3-border); }
  .block-card[data-proj='4'] { background: var(--proj-4-bg); color: var(--proj-4-text); border-left-color: var(--proj-4-border); }
  .block-card[data-proj='5'] { background: var(--proj-5-bg); color: var(--proj-5-text); border-left-color: var(--proj-5-border); }

  .block-body {
    padding: 3px 6px;
    height: 100%;
    overflow: hidden;
  }

  .block-card.compact .block-body {
    padding: 1px 6px;
  }

  .item-title {
    font-size: 12px;
    font-weight: 600;
    line-height: 1.25;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .repeat-dot {
    margin-left: 4px;
    font-size: 10px;
    opacity: 0.75;
  }

  .item-time {
    font-size: 11px;
    line-height: 1.2;
    opacity: 0.85;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .resize-handle {
    position: absolute;
    left: 0;
    right: 0;
    bottom: 0;
    height: 7px;
    cursor: ns-resize;
  }

  .drag-ghost {
    position: absolute;
    left: 2px;
    right: calc(var(--lane-w, 0px) + 2px);
    border-radius: 6px;
    background: color-mix(in srgb, var(--accent) 22%, var(--surface));
    border: 1.5px solid var(--accent);
    color: var(--accent-text);
    padding: 3px 6px;
    z-index: 10;
    pointer-events: none;
    box-shadow: var(--shadow-sm);
    overflow: hidden;
  }

  .drag-ghost.ghost-task {
    border-style: dashed;
  }

  .now-line {
    position: absolute;
    left: 0;
    right: 0;
    height: 2px;
    background: var(--now-color);
    z-index: 6;
    pointer-events: none;
  }

  .now-dot {
    position: absolute;
    left: -5px;
    top: -4px;
    width: 10px;
    height: 10px;
    border-radius: 50%;
    background: var(--now-color);
  }
</style>
