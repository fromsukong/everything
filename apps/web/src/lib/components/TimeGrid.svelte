<script lang="ts">
  import type { Task } from '@everything/api-contract';
  import { onMount } from 'svelte';
  import type { ActualSpan } from '$lib/actual';
  import { formatDayHeaderParts, formatHourLabel, minutesToHHMM } from '$lib/bkk';
  import { computeDragCreate, computeDragMove, computeDragResize, snapMinutesTo15 } from '$lib/layout';
  import type { DaySchedule, PlanBlockOccurrence, PopoverAnchor } from '$lib/types';
  import TimeGridColumn from './TimeGridColumn.svelte';

  const HOUR_HEIGHT = 48;
  const DEFAULT_SCROLL_HOUR = 7;

  interface Props {
    days: string[];
    todayKey: string;
    nowMinutes: number;
    schedules: Map<string, DaySchedule>;
    selectedBlockKey: string | null;
    draggedTask: Task | null;
    onRequestCreate: (dateKey: string, startTime: string, endTime: string, anchor: PopoverAnchor) => void;
    onSelectBlock: (block: PlanBlockOccurrence, startMin: number, endMin: number, anchor: PopoverAnchor) => void;
    onCommitMove: (block: PlanBlockOccurrence, newDate: string, startMin: number, endMin: number, anchor: PopoverAnchor) => void;
    onCommitResize: (block: PlanBlockOccurrence, startMin: number, newEndMin: number, anchor: PopoverAnchor) => void;
    onDropTask: (task: Task, dateKey: string, startMin: number, endMin: number) => void;
    /** What happened per date; `null` hides the Actual lane. */
    actual: Map<string, ActualSpan[]> | null;
    onSelectActual: (span: ActualSpan, dateKey: string, anchor: PopoverAnchor) => void;
  }

  let {
    days,
    todayKey,
    nowMinutes,
    schedules,
    selectedBlockKey,
    draggedTask,
    onRequestCreate,
    onSelectBlock,
    onCommitMove,
    onCommitResize,
    onDropTask,
    actual,
    onSelectActual,
  }: Props = $props();

  type ActiveDrag =
    | {
        kind: 'create';
        dateKey: string;
        colIndex: number;
        startClientY: number;
        anchorMin: number;
        curStartMin: number;
        curEndMin: number;
      }
    | {
        kind: 'move';
        block: PlanBlockOccurrence;
        origDateKey: string;
        origColIndex: number;
        origStartMin: number;
        durationMin: number;
        startClientX: number;
        startClientY: number;
        moved: boolean;
        curDateKey: string;
        curStartMin: number;
        curEndMin: number;
      }
    | {
        kind: 'resize';
        block: PlanBlockOccurrence;
        dateKey: string;
        startMin: number;
        origEndMin: number;
        startClientY: number;
        moved: boolean;
        curEndMin: number;
      };

  let scrollEl = $state<HTMLDivElement | null>(null);
  let columnsWrapEl = $state<HTMLDivElement | null>(null);
  let activeDrag = $state<ActiveDrag | null>(null);
  let taskGhost = $state<{ dateKey: string; startMin: number; endMin: number; title: string } | null>(null);

  const hours = Array.from({ length: 24 }, (_, i) => i);
  const dayHeaders = $derived(
    days.map((dateKey) => ({
      dateKey,
      ...formatDayHeaderParts(dateKey),
      isToday: dateKey === todayKey,
      allDayItems: schedules.get(dateKey)?.allDayEvents ?? [],
      schedule: schedules.get(dateKey) ?? {
        dateKey,
        allDayEvents: [],
        timedItems: [],
        projectStrips: [],
      },
    })),
  );

  const dragGhost = $derived.by(() => {
    if (taskGhost) {
      return {
        dateKey: taskGhost.dateKey,
        startMin: taskGhost.startMin,
        endMin: taskGhost.endMin,
        title: taskGhost.title,
        kind: 'task' as const,
      };
    }
    if (!activeDrag) return null;
    if (activeDrag.kind === 'create') {
      return {
        dateKey: activeDrag.dateKey,
        startMin: activeDrag.curStartMin,
        endMin: activeDrag.curEndMin,
        title: '(New block)',
        kind: 'create' as const,
      };
    }
    if (activeDrag.kind === 'move' && activeDrag.moved) {
      return {
        dateKey: activeDrag.curDateKey,
        startMin: activeDrag.curStartMin,
        endMin: activeDrag.curEndMin,
        title: activeDrag.block.title,
        kind: 'move' as const,
      };
    }
    if (activeDrag.kind === 'resize' && activeDrag.moved) {
      return {
        dateKey: activeDrag.dateKey,
        startMin: activeDrag.startMin,
        endMin: activeDrag.curEndMin,
        title: activeDrag.block.title,
        kind: 'resize' as const,
      };
    }
    return null;
  });

  const draggingBlockKey = $derived(
    activeDrag && activeDrag.kind !== 'create' && activeDrag.moved
      ? `${activeDrag.block.id}:${activeDrag.block.date}`
      : null,
  );

  function minutesAtClientY(clientY: number): number {
    if (!columnsWrapEl) return 0;
    const rect = columnsWrapEl.getBoundingClientRect();
    const y = Math.max(0, Math.min(24 * HOUR_HEIGHT, clientY - rect.top));
    return (y / HOUR_HEIGHT) * 60;
  }

  function colIndexAtClientX(clientX: number): number {
    if (!columnsWrapEl || days.length <= 1) return 0;
    const rect = columnsWrapEl.getBoundingClientRect();
    const relX = Math.max(0, Math.min(rect.width - 1, clientX - rect.left));
    return Math.min(days.length - 1, Math.floor((relX / rect.width) * days.length));
  }

  function handleColumnPointerDown(e: PointerEvent, dateKey: string, colIndex: number): void {
    if (e.button !== 0) return;
    if ((e.target as HTMLElement | null)?.closest('.block-card')) return;
    const anchorMin = minutesAtClientY(e.clientY);
    const span = computeDragCreate(anchorMin, anchorMin);
    activeDrag = {
      kind: 'create',
      dateKey,
      colIndex,
      startClientY: e.clientY,
      anchorMin,
      curStartMin: span.startMin,
      curEndMin: span.endMin,
    };
  }

  function handleBlockPointerDown(
    e: PointerEvent,
    block: PlanBlockOccurrence,
    startMin: number,
    endMin: number,
    colIndex: number,
    mode: 'move' | 'resize',
  ): void {
    if (e.button !== 0) return;
    e.stopPropagation();
    const dateKey = days[colIndex] ?? block.date;
    if (mode === 'resize') {
      activeDrag = {
        kind: 'resize',
        block,
        dateKey,
        startMin,
        origEndMin: endMin,
        startClientY: e.clientY,
        moved: false,
        curEndMin: endMin,
      };
    } else {
      activeDrag = {
        kind: 'move',
        block,
        origDateKey: dateKey,
        origColIndex: colIndex,
        origStartMin: startMin,
        durationMin: Math.max(15, endMin - startMin),
        startClientX: e.clientX,
        startClientY: e.clientY,
        moved: false,
        curDateKey: dateKey,
        curStartMin: startMin,
        curEndMin: endMin,
      };
    }
  }

  function handleWindowPointerMove(e: PointerEvent): void {
    if (!activeDrag) return;
    if (activeDrag.kind === 'create') {
      const curMin = minutesAtClientY(e.clientY);
      const span = computeDragCreate(activeDrag.anchorMin, curMin);
      activeDrag = { ...activeDrag, curStartMin: span.startMin, curEndMin: span.endMin };
      return;
    }
    if (activeDrag.kind === 'move') {
      const dist = Math.hypot(e.clientX - activeDrag.startClientX, e.clientY - activeDrag.startClientY);
      const moved = activeDrag.moved || dist >= 4;
      if (!moved) return;
      const deltaMin = ((e.clientY - activeDrag.startClientY) / HOUR_HEIGHT) * 60;
      const colIdx = colIndexAtClientX(e.clientX);
      const dayOffset = colIdx - activeDrag.origColIndex;
      const next = computeDragMove(
        activeDrag.origStartMin,
        activeDrag.durationMin,
        deltaMin,
        activeDrag.origDateKey,
        dayOffset,
      );
      activeDrag = {
        ...activeDrag,
        moved: true,
        curDateKey: next.dateKey,
        curStartMin: next.startMin,
        curEndMin: next.endMin,
      };
      return;
    }
    if (activeDrag.kind === 'resize') {
      const dist = Math.abs(e.clientY - activeDrag.startClientY);
      const moved = activeDrag.moved || dist >= 3;
      if (!moved) return;
      const deltaMin = ((e.clientY - activeDrag.startClientY) / HOUR_HEIGHT) * 60;
      const curEndMin = computeDragResize(activeDrag.startMin, activeDrag.origEndMin, deltaMin);
      activeDrag = { ...activeDrag, moved: true, curEndMin };
    }
  }

  function handleWindowPointerUp(e: PointerEvent): void {
    const drag = activeDrag;
    activeDrag = null;
    if (!drag) return;
    const anchor: PopoverAnchor = { x: e.clientX, y: e.clientY };

    if (drag.kind === 'create') {
      onRequestCreate(
        drag.dateKey,
        minutesToHHMM(drag.curStartMin),
        minutesToHHMM(drag.curEndMin, true),
        anchor,
      );
      return;
    }
    if (drag.kind === 'move') {
      if (!drag.moved) {
        onSelectBlock(drag.block, drag.origStartMin, drag.origStartMin + drag.durationMin, anchor);
      } else {
        onCommitMove(drag.block, drag.curDateKey, drag.curStartMin, drag.curEndMin, anchor);
      }
      return;
    }
    if (drag.kind === 'resize') {
      if (!drag.moved) {
        onSelectBlock(drag.block, drag.startMin, drag.origEndMin, anchor);
      } else {
        onCommitResize(drag.block, drag.startMin, drag.curEndMin, anchor);
      }
    }
  }

  function taskDurationMin(task: Task): number {
    const raw = task.estimateMinutes && task.estimateMinutes > 0 ? task.estimateMinutes : 60;
    return Math.max(15, Math.min(480, snapMinutesTo15(raw, 'round')));
  }

  function handleTaskDragOver(e: DragEvent, dateKey: string): void {
    if (!draggedTask && !e.dataTransfer?.types.includes('application/x-everything-task')) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy';
    const rawMin = minutesAtClientY(e.clientY);
    const startMin = Math.max(0, Math.min(1440 - 15, snapMinutesTo15(rawMin, 'floor')));
    const dur = draggedTask ? taskDurationMin(draggedTask) : 60;
    const safeStart = Math.min(startMin, 1440 - dur);
    taskGhost = {
      dateKey,
      startMin: Math.max(0, safeStart),
      endMin: Math.min(1440, Math.max(0, safeStart) + dur),
      title: draggedTask?.title ?? 'Task',
    };
  }

  function handleTaskDragLeave(e: DragEvent, dateKey: string): void {
    if (taskGhost?.dateKey === dateKey) {
      const related = e.relatedTarget as Node | null;
      if (!related || !(e.currentTarget as HTMLElement).contains(related)) {
        taskGhost = null;
      }
    }
  }

  function handleTaskDrop(e: DragEvent, dateKey: string): void {
    if (!draggedTask) {
      taskGhost = null;
      return;
    }
    e.preventDefault();
    const rawMin = minutesAtClientY(e.clientY);
    const dur = taskDurationMin(draggedTask);
    const snapped = Math.max(0, Math.min(1440 - dur, snapMinutesTo15(rawMin, 'floor')));
    const task = draggedTask;
    taskGhost = null;
    onDropTask(task, dateKey, snapped, snapped + dur);
  }

  onMount(() => {
    if (scrollEl) {
      scrollEl.scrollTop = Math.max(0, DEFAULT_SCROLL_HOUR * HOUR_HEIGHT - 12);
    }
  });
</script>

<svelte:window onpointermove={handleWindowPointerMove} onpointerup={handleWindowPointerUp} />

<div class="grid-shell" role="grid" aria-label="Time grid">
  <div class="grid-header">
    <div class="tz-cell tabular">ICT<br />+07</div>
    <div class="header-days" style={`grid-template-columns: repeat(${days.length}, minmax(0, 1fr));`}>
      {#each dayHeaders as dh (dh.dateKey)}
        <div class={['day-head', { today: dh.isToday }]}>
          <span class="wd">{dh.weekday}</span>
          <span class="dn tabular">{dh.dayNum}</span>
        </div>
      {/each}
    </div>
  </div>

  <div class="allday-row">
    <div class="allday-label">all-day</div>
    <div class="allday-days" style={`grid-template-columns: repeat(${days.length}, minmax(0, 1fr));`}>
      {#each dayHeaders as dh (dh.dateKey)}
        <div class="allday-cell">
          {#each dh.allDayItems as ad (`${ad.event.calendarKey}:${ad.event.eventId}`)}
            <div class="allday-pill" style={`--ev-color: ${ad.color};`} title={ad.event.title}>
              {ad.event.title}
            </div>
          {/each}
        </div>
      {/each}
    </div>
  </div>

  <div class="grid-scroll" bind:this={scrollEl}>
    <div class="grid-body">
      <div class="hour-gutter" style={`height: ${24 * HOUR_HEIGHT}px;`}>
        {#each hours as h (h)}
          <div class="hour-label tabular" style={`top: ${h * HOUR_HEIGHT}px;`}>
            {formatHourLabel(h)}
          </div>
        {/each}
      </div>

      <div
        class="columns-wrap"
        bind:this={columnsWrapEl}
        style={`grid-template-columns: repeat(${days.length}, minmax(0, 1fr));`}
      >
        {#each dayHeaders as dh, idx (dh.dateKey)}
          <TimeGridColumn
            dateKey={dh.dateKey}
            colIndex={idx}
            hourHeight={HOUR_HEIGHT}
            isToday={dh.isToday}
            {nowMinutes}
            schedule={dh.schedule}
            {selectedBlockKey}
            {draggingBlockKey}
            ghost={dragGhost}
            actualSpans={actual && dh.dateKey <= todayKey ? (actual.get(dh.dateKey) ?? []) : null}
            {onSelectActual}
            onColumnPointerDown={handleColumnPointerDown}
            onBlockPointerDown={handleBlockPointerDown}
            onBlockClick={onSelectBlock}
            onTaskDragOver={handleTaskDragOver}
            onTaskDrop={handleTaskDrop}
            onTaskDragLeave={handleTaskDragLeave}
          />
        {/each}
      </div>
    </div>
  </div>
</div>

<style>
  .grid-shell {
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

  .grid-header {
    display: grid;
    grid-template-columns: 56px minmax(0, 1fr);
    border-bottom: 1px solid var(--border-subtle);
    flex-shrink: 0;
    padding-right: 12px;
  }

  .tz-cell {
    font-size: 10px;
    line-height: 1.25;
    color: var(--text-muted);
    display: flex;
    align-items: flex-end;
    justify-content: flex-end;
    padding: 0 8px 8px 0;
  }

  .header-days,
  .allday-days {
    display: grid;
    min-width: 0;
  }

  .day-head {
    padding: 8px 4px 6px;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    border-left: 1px solid var(--border-subtle);
  }

  .wd {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    letter-spacing: 0.04em;
  }

  .dn {
    width: 36px;
    height: 36px;
    border-radius: 50%;
    display: grid;
    place-items: center;
    font-size: 20px;
    font-weight: 400;
    color: var(--text);
  }

  .day-head.today .wd {
    color: var(--accent-text);
  }

  .day-head.today .dn {
    background: var(--accent);
    color: var(--surface);
    font-weight: 500;
  }

  .allday-row {
    display: grid;
    grid-template-columns: 56px minmax(0, 1fr);
    border-bottom: 1px solid var(--border-subtle);
    flex-shrink: 0;
    padding-right: 12px;
  }

  .allday-label {
    font-size: 10px;
    color: var(--text-muted);
    display: flex;
    align-items: center;
    justify-content: flex-end;
    padding-right: 8px;
  }

  .allday-cell {
    border-left: 1px solid var(--border-subtle);
    padding: 3px 4px;
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
    min-height: 24px;
    max-height: 84px;
    overflow-y: auto;
  }

  .allday-pill {
    font-size: 11px;
    font-weight: 500;
    padding: 2px 6px;
    border-radius: 4px;
    border: 1.5px solid var(--ev-color);
    background: color-mix(in srgb, var(--ev-color) 10%, var(--surface));
    color: var(--text);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .grid-scroll {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    overflow-x: hidden;
  }

  .grid-body {
    display: grid;
    grid-template-columns: 56px minmax(0, 1fr);
    min-height: 0;
  }

  .hour-gutter {
    position: relative;
    border-right: 1px solid var(--border-subtle);
  }

  .hour-label {
    position: absolute;
    right: 8px;
    transform: translateY(-50%);
    font-size: 10px;
    color: var(--text-muted);
    user-select: none;
  }

  .columns-wrap {
    display: grid;
    min-width: 0;
  }
</style>
