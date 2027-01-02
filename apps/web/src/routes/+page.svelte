<script lang="ts">
  import type { ParaItem, Task } from '@everything/api-contract';
  import { onMount, untrack } from 'svelte';
  import { type ActualSpan, actualDaysToLoad, actualErrorMessage, toDaySpans } from '$lib/actual';
  import { ApiError, createApiClient } from '$lib/api';
  import {
    addDays,
    addMonths,
    bkkPartsFromMs,
    buildMonthGrid,
    formatBkkIsoFromDateAndTime,
    formatIsoClockHHMM,
    formatIsoDateKey,
    formatPeriodTitle,
    minutesToHHMM,
    nowBkkDateKey,
    nowBkkMinutes,
    parseBkkIsoMs,
    startOfWeekMonday,
    visibleRangeForView,
  } from '$lib/bkk';
  import {
    computeBlockLengthMinutes,
    formatClock24,
    lengthFromStartEndStrings,
  } from '$lib/time';
  import ActualPopover from '$lib/components/ActualPopover.svelte';
  import BlockPopover from '$lib/components/BlockPopover.svelte';
  import MonthGrid from '$lib/components/MonthGrid.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import Sidebar from '$lib/components/Sidebar.svelte';
  import TimeGrid from '$lib/components/TimeGrid.svelte';
  import TopBar from '$lib/components/TopBar.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadShowActual,
    loadShowAllCalendars,
    loadSnapshot,
    loadStoredSpaceKey,
    loadTauriConfig,
    saveConfig,
    saveShowActual,
    saveShowAllCalendars,
    saveSnapshot,
    saveStoredSpaceKey,
  } from '$lib/config';
  import { buildBlockRemoveMutations, buildBlockSaveMutations } from '$lib/layout';
  import {
    activeAreasOf,
    activeProjectsOf,
    buildDaySchedule,
    decodeStoredSpace,
    filterOpenTasksForSpace,
  } from '$lib/spaces';
  import type {
    BlockEditScope,
    BlockMutation,
    CalendarViewMode,
    DaySchedule,
    DeviceCalendar,
    DeviceCalendarEvent,
    PlanBlockOccurrence,
    PopoverAnchor,
    PopoverState,
    SpaceSelection,
  } from '$lib/types';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  let config = $state<ServerConfig | null>(null);
  let connectionState = $state<ConnectionState>('unconfigured');
  let settingsOpen = $state(false);
  let view = $state<CalendarViewMode>('week');
  let todayKey = $state(nowBkkDateKey());
  let nowMinutes = $state(nowBkkMinutes());
  let anchorDate = $state(nowBkkDateKey());
  let rawSpaceKey = $state<string | null>(null);
  let showAllCalendars = $state(false);

  let blocks = $state<PlanBlockOccurrence[]>([]);
  let calendars = $state<DeviceCalendar[]>([]);
  let events = $state<DeviceCalendarEvent[]>([]);
  let tasks = $state<Task[]>([]);
  let paraItems = $state<ParaItem[]>([]);

  let selectedBlock = $state<PlanBlockOccurrence | null>(null);
  let popover = $state<PopoverState | null>(null);
  let draggedTask = $state<Task | null>(null);
  let bannerMessage = $state<string | null>(null);
  let bannerTimer: ReturnType<typeof setTimeout> | null = null;
  let lastFetchedRange = $state('');

  // Private activity data: kept in memory only, never in the saved snapshot.
  let showActual = $state(false);
  let actualByDate = $state.raw(new Map<string, ActualSpan[]>());
  let actualNotice = $state<string | null>(null);
  let actualSelection = $state<{ span: ActualSpan; dateKey: string; anchor: PopoverAnchor } | null>(
    null,
  );
  let actualRequest = 0;

  const activeProjects = $derived(activeProjectsOf(paraItems));
  const activeAreas = $derived(activeAreasOf(paraItems));
  const space = $derived<SpaceSelection>(decodeStoredSpace(rawSpaceKey, paraItems));
  const openTasks = $derived(filterOpenTasksForSpace(tasks, space, paraItems));
  const periodTitle = $derived(formatPeriodTitle(view, anchorDate));
  const visibleRange = $derived(visibleRangeForView(view, anchorDate));

  const visibleDays = $derived.by(() => {
    if (view === 'day') return [anchorDate];
    if (view === 'week') {
      const start = startOfWeekMonday(anchorDate);
      return Array.from({ length: 7 }, (_, i) => addDays(start, i));
    }
    return buildMonthGrid(anchorDate).flat();
  });

  const actualOn = $derived(showActual && view !== 'month');
  /** Changes whenever other days need to be loaded for the lane. */
  const actualKey = $derived(
    actualOn ? `${visibleRange.from}:${visibleRange.to}:${todayKey}` : '',
  );

  const schedules = $derived.by(() => {
    const map = new Map<string, DaySchedule>();
    for (const dateKey of visibleDays) {
      map.set(
        dateKey,
        buildDaySchedule({
          dateKey,
          blocks,
          calendars,
          events,
          paraItems,
          space,
          showAllCalendars,
        }),
      );
    }
    return map;
  });

  const statusLabel = $derived.by(() => {
    switch (connectionState) {
      case 'unconfigured':
        return 'Not connected';
      case 'syncing':
        return 'Syncing…';
      case 'live':
        return 'Live';
      case 'offline':
        return 'Offline (read-only)';
      case 'error':
        return 'Sync error';
    }
  });

  const selectedBlockKey = $derived(
    selectedBlock ? `${selectedBlock.id}:${selectedBlock.date}` : null,
  );

  function showError(message: string): void {
    bannerMessage = message;
    if (bannerTimer !== null) globalThis.clearTimeout(bannerTimer);
    bannerTimer = globalThis.setTimeout(() => {
      bannerMessage = null;
      bannerTimer = null;
    }, 6_000);
  }

  function formatWriteError(error: unknown): string {
    if (error instanceof ApiError) {
      if (error.isForbidden) {
        return 'Your token lacks write:plan permission. Changes were rolled back.';
      }
      return `${error.message} Changes were rolled back.`;
    }
    return 'Could not save change. Changes were rolled back.';
  }

  function persistSnapshot(): void {
    saveSnapshot({
      savedAtIso: new Date().toISOString(),
      blocks,
      calendars,
      events,
      tasks,
      paraItems,
    });
  }

  async function refreshRange(
    activeConfig: ServerConfig | null = config,
    includeMeta = true,
    quiet = false,
  ): Promise<void> {
    if (!activeConfig) {
      connectionState = 'unconfigured';
      return;
    }
    const range = visibleRange;
    const rangeKey = `${range.from}:${range.to}`;
    lastFetchedRange = rangeKey;
    if (connectionState !== 'live') connectionState = 'syncing';
    const client = createApiClient(activeConfig);

    const calls = includeMeta
      ? Promise.allSettled([
          client.listBlocks(range.from, range.to),
          client.listDeviceEvents(range.from, range.to),
          client.listTasks({ limit: 200 }),
          client.listPara(),
        ])
      : Promise.allSettled([
          client.listBlocks(range.from, range.to),
          client.listDeviceEvents(range.from, range.to),
        ]);

    const results = await calls;
    // The view moved on while this was loading; the newer request owns the screen.
    if (lastFetchedRange !== rangeKey) return;
    const blocksRes = results[0];
    const eventsRes = results[1];
    let anyOk = false;
    let allNet = true;

    if (blocksRes?.status === 'fulfilled') {
      blocks = blocksRes.value;
      anyOk = true;
      allNet = false;
    } else if (blocksRes?.status === 'rejected') {
      if (!(blocksRes.reason instanceof ApiError && blocksRes.reason.isNetwork)) allNet = false;
      if (!quiet) {
        showError(blocksRes.reason instanceof ApiError ? blocksRes.reason.message : 'Failed to load blocks.');
      }
    }
    if (eventsRes?.status === 'fulfilled') {
      calendars = eventsRes.value.calendars;
      events = eventsRes.value.events;
      anyOk = true;
      allNet = false;
    }
    if (includeMeta) {
      const tasksRes = results[2];
      const paraRes = results[3];
      if (tasksRes?.status === 'fulfilled') {
        tasks = tasksRes.value;
        anyOk = true;
        allNet = false;
      }
      if (paraRes?.status === 'fulfilled') {
        paraItems = paraRes.value;
        anyOk = true;
        allNet = false;
      }
    }

    if (anyOk) {
      connectionState = 'live';
      persistSnapshot();
    } else {
      connectionState = allNet ? 'offline' : 'error';
    }
  }

  async function refreshActual(activeConfig: ServerConfig | null = config): Promise<void> {
    if (!activeConfig || !actualOn) return;
    const days = actualDaysToLoad(visibleDays, todayKey);
    const request = ++actualRequest;
    const client = createApiClient(activeConfig);
    const results = await Promise.allSettled(days.map((day) => client.getTimeline(day)));
    if (request !== actualRequest) return;

    const next = new Map<string, ActualSpan[]>();
    let notice: string | null = null;
    results.forEach((result, i) => {
      const day = days[i] ?? '';
      if (result.status === 'fulfilled') {
        next.set(day, toDaySpans(result.value, day));
        return;
      }
      const error = result.reason instanceof ApiError ? result.reason : null;
      notice = actualErrorMessage(error?.status ?? 0, error?.message ?? '');
      // Offline keeps what was already on screen; any other refusal clears it.
      const kept = error?.isNetwork ? actualByDate.get(day) : undefined;
      if (kept) next.set(day, kept);
    });
    actualByDate = next;
    actualNotice = notice;
  }

  function forgetActual(): void {
    actualRequest += 1;
    actualByDate = new Map();
    actualNotice = null;
    actualSelection = null;
  }

  function applyOptimistic(mutations: readonly BlockMutation[]): PlanBlockOccurrence[] {
    let next = [...blocks];
    for (const mut of mutations) {
      if (mut.kind === 'create') {
        const occ: PlanBlockOccurrence = {
          id: mut.body.id,
          title: mut.body.title,
          taskId: mut.body.taskId ?? null,
          paraItemId: mut.body.paraItemId ?? null,
          startIso: mut.body.startIso,
          endIso: mut.body.endIso,
          repeat: mut.body.repeat ?? null,
          date: mut.body.startIso.slice(0, 10),
          rev: 0,
          seriesStartIso: mut.body.startIso,
        };
        next = [...next, occ];
      } else if (mut.kind === 'patch') {
        next = next.map((b) =>
          b.id === mut.id
            ? {
                ...b,
                title: mut.body.title ?? b.title,
                taskId: mut.body.taskId !== undefined ? mut.body.taskId : b.taskId,
                paraItemId: mut.body.paraItemId !== undefined ? mut.body.paraItemId : b.paraItemId,
                startIso: mut.body.startIso ?? b.startIso,
                endIso: mut.body.endIso ?? b.endIso,
                repeat: mut.body.repeat !== undefined ? mut.body.repeat : b.repeat,
              }
            : b,
        );
      } else if (mut.kind === 'remove') {
        next = next.filter((b) => b.id !== mut.id);
      } else if (mut.kind === 'skip') {
        next = next.filter((b) => !(b.id === mut.id && b.date.slice(0, 10) === mut.date.slice(0, 10)));
      }
    }
    return next;
  }

  async function executeMutations(mutations: readonly BlockMutation[]): Promise<void> {
    if (mutations.length === 0) return;
    if (!config) {
      settingsOpen = true;
      showError('Connect to your server first.');
      return;
    }
    const previous = blocks;
    blocks = applyOptimistic(mutations);
    popover = null;
    const client = createApiClient(config);

    try {
      for (const mut of mutations) {
        if (mut.kind === 'create') {
          await client.createBlock(mut.body);
        } else if (mut.kind === 'patch') {
          await client.patchBlock(mut.id, mut.body);
        } else if (mut.kind === 'remove') {
          await client.removeBlock(mut.id);
        } else {
          await client.skipBlock(mut.id, mut.date);
        }
      }
      await refreshRange(config, false);
    } catch (error) {
      blocks = previous;
      showError(formatWriteError(error));
    }
  }

  function openCreatePopover(
    date: string,
    startTime: string,
    endTime: string,
    anchor: PopoverAnchor,
    prefillTask?: Task,
  ): void {
    const defaultPara =
      prefillTask?.paraItemId ?? (space.kind === 'project' ? space.projectId : null);
    popover = {
      mode: 'create',
      anchor,
      existing: null,
      date,
      startTime,
      durationMinutes: lengthFromStartEndStrings(startTime, endTime),
      title: prefillTask?.title ?? '',
      taskId: prefillTask?.id ?? null,
      paraItemId: defaultPara,
      repeat: 'once',
      scope: 'this',
    };
  }

  function openEditPopoverFromBlock(
    block: PlanBlockOccurrence,
    anchor: PopoverAnchor,
  ): void {
    selectedBlock = block;
    actualSelection = null;
    const startMs = parseBkkIsoMs(block.startIso);
    const startParts = startMs !== null ? bkkPartsFromMs(startMs) : null;
    const date = startParts ? startParts.dateKey : block.date.slice(0, 10);
    const startTime = startParts
      ? formatClock24(startParts.minutesOfDay)
      : formatIsoClockHHMM(block.startIso);
    const durationMinutes = computeBlockLengthMinutes(block.startIso, block.endIso) ?? 60;
    popover = {
      mode: 'edit',
      anchor,
      existing: block,
      date,
      startTime,
      durationMinutes,
      title: block.title,
      taskId: block.taskId,
      paraItemId: block.paraItemId,
      repeat: block.repeat ?? 'once',
      scope: 'this',
    };
  }

  function openEditPopoverProposed(
    block: PlanBlockOccurrence,
    startMin: number,
    endMin: number,
    anchor: PopoverAnchor,
    overrideDate?: string,
  ): void {
    selectedBlock = block;
    actualSelection = null;
    popover = {
      mode: 'edit',
      anchor,
      existing: block,
      date: overrideDate ?? block.date.slice(0, 10),
      startTime: minutesToHHMM(startMin),
      durationMinutes: Math.max(15, endMin - startMin),
      title: block.title,
      taskId: block.taskId,
      paraItemId: block.paraItemId,
      repeat: block.repeat ?? 'once',
      scope: 'this',
    };
  }

  function handlePopoverSave(next: PopoverState): void {
    const repeat = next.repeat === 'once' ? null : next.repeat;
    let preserveExactBounds = false;
    if (next.existing) {
      const origStartMs = parseBkkIsoMs(next.existing.startIso);
      const origStartParts = origStartMs !== null ? bkkPartsFromMs(origStartMs) : null;
      const origDate = origStartParts ? origStartParts.dateKey : next.existing.date.slice(0, 10);
      const origStartTime = origStartParts
        ? formatClock24(origStartParts.minutesOfDay)
        : formatIsoClockHHMM(next.existing.startIso);
      const origDuration = computeBlockLengthMinutes(next.existing.startIso, next.existing.endIso);
      preserveExactBounds =
        next.date === origDate &&
        next.startTime === origStartTime &&
        next.durationMinutes === origDuration;
    }
    const muts = buildBlockSaveMutations(next.existing, next.scope, {
      title: next.title,
      taskId: next.taskId,
      paraItemId: next.paraItemId,
      date: next.date,
      startTime: next.startTime,
      endTime: '',
      durationMinutes: next.durationMinutes,
      preserveExactBounds,
      repeat,
    });
    void executeMutations(muts);
  }

  function handlePopoverDelete(existing: PlanBlockOccurrence, scope: BlockEditScope): void {
    selectedBlock = null;
    void executeMutations(buildBlockRemoveMutations(existing, scope));
  }

  function handleCommitMove(
    block: PlanBlockOccurrence,
    newDate: string,
    startMin: number,
    endMin: number,
    anchor: PopoverAnchor,
  ): void {
    if (block.repeat !== null) {
      openEditPopoverProposed(block, startMin, endMin, anchor, newDate);
      return;
    }
    const startIso = formatBkkIsoFromDateAndTime(newDate, minutesToHHMM(startMin));
    const endIso =
      endMin >= 1440
        ? formatBkkIsoFromDateAndTime(addDays(newDate, 1), '00:00')
        : formatBkkIsoFromDateAndTime(newDate, minutesToHHMM(endMin));
    if (!startIso || !endIso) return;
    void executeMutations([{ kind: 'patch', id: block.id, body: { startIso, endIso } }]);
  }

  function handleCommitResize(
    block: PlanBlockOccurrence,
    startMin: number,
    newEndMin: number,
    anchor: PopoverAnchor,
  ): void {
    if (block.repeat !== null) {
      openEditPopoverProposed(block, startMin, newEndMin, anchor);
      return;
    }
    const dateKey = block.date.slice(0, 10);
    const endIso =
      newEndMin >= 1440
        ? formatBkkIsoFromDateAndTime(addDays(dateKey, 1), '00:00')
        : formatBkkIsoFromDateAndTime(dateKey, minutesToHHMM(newEndMin));
    if (!endIso) return;
    void executeMutations([{ kind: 'patch', id: block.id, body: { endIso } }]);
  }

  function handleDropTask(task: Task, dateKey: string, startMin: number, endMin: number): void {
    draggedTask = null;
    const startTime = minutesToHHMM(startMin);
    const endTime = minutesToHHMM(endMin, true);
    const muts = buildBlockSaveMutations(null, 'this', {
      title: task.title,
      taskId: task.id,
      paraItemId: task.paraItemId ?? (space.kind === 'project' ? space.projectId : null),
      date: dateKey,
      startTime,
      endTime,
      repeat: null,
    });
    void executeMutations(muts);
  }

  function stepPeriod(dir: -1 | 1): void {
    if (view === 'day') anchorDate = addDays(anchorDate, dir);
    else if (view === 'week') anchorDate = addDays(anchorDate, dir * 7);
    else anchorDate = addMonths(anchorDate, dir);
  }

  function handleGlobalKeydown(e: KeyboardEvent): void {
    if (e.key === 'Escape') {
      if (actualSelection) actualSelection = null;
      else if (popover) popover = null;
      else if (settingsOpen) settingsOpen = false;
      else selectedBlock = null;
      return;
    }
    if (e.metaKey || e.ctrlKey || e.altKey || settingsOpen || popover || actualSelection) return;
    const target = e.target as HTMLElement | null;
    if (
      target &&
      (target.tagName === 'INPUT' ||
        target.tagName === 'TEXTAREA' ||
        target.tagName === 'SELECT' ||
        target.isContentEditable)
    ) {
      return;
    }
    const key = e.key.toLowerCase();
    if (key === 't') anchorDate = todayKey;
    else if (key === 'd') view = 'day';
    else if (key === 'w') view = 'week';
    else if (key === 'm') view = 'month';
    else if (e.key === 'ArrowLeft') stepPeriod(-1);
    else if (e.key === 'ArrowRight') stepPeriod(1);
    else if (key === 'c') {
      e.preventDefault();
      openCreatePopover(anchorDate, '09:00', '10:00', {
        x: Math.round(window.innerWidth * 0.32),
        y: 160,
      });
    } else if ((e.key === 'Delete' || e.key === 'Backspace') && selectedBlock) {
      e.preventDefault();
      if (selectedBlock.repeat !== null) {
        popover = {
          mode: 'edit',
          anchor: { x: Math.round(window.innerWidth * 0.4), y: 180 },
          existing: selectedBlock,
          date: formatIsoDateKey(selectedBlock.startIso),
          startTime: formatIsoClockHHMM(selectedBlock.startIso),
          durationMinutes: computeBlockLengthMinutes(selectedBlock.startIso, selectedBlock.endIso) ?? 60,
          title: selectedBlock.title,
          taskId: selectedBlock.taskId,
          paraItemId: selectedBlock.paraItemId,
          repeat: selectedBlock.repeat,
          scope: 'this',
        };
      } else {
        handlePopoverDelete(selectedBlock, 'all');
      }
    }
  }

  async function handleSaveConfig(next: ServerConfig): Promise<void> {
    saveConfig(next);
    forgetActual();
    config = next;
    await refreshRange(next, true);
  }

  function handleClearConfig(): void {
    clearConfig();
    clearSnapshot();
    forgetActual();
    config = null;
    blocks = [];
    calendars = [];
    events = [];
    tasks = [];
    paraItems = [];
    connectionState = 'unconfigured';
  }

  $effect(() => {
    const rangeKey = `${visibleRange.from}:${visibleRange.to}`;
    if (config && lastFetchedRange && rangeKey !== lastFetchedRange) {
      void refreshRange(config, false);
    }
  });

  $effect(() => {
    if (actualKey && config) untrack(() => void refreshActual());
  });

  onMount(() => {
    showActual = loadShowActual();
    rawSpaceKey = loadStoredSpaceKey();
    showAllCalendars = loadShowAllCalendars();
    const cached = loadSnapshot();
    if (cached) {
      blocks = cached.blocks;
      calendars = cached.calendars;
      events = cached.events;
      tasks = cached.tasks;
      paraItems = cached.paraItems;
    }

    const clockTimer = globalThis.setInterval(() => {
      todayKey = nowBkkDateKey();
      nowMinutes = nowBkkMinutes();
    }, 60_000);

    // The phone uploads its calendar on its own schedule, so keep reading while open.
    const reload = () => {
      if (config && !document.hidden && !popover && !draggedTask) {
        void refreshRange(config, true, true);
        void refreshActual(config);
      }
    };
    const reloadTimer = globalThis.setInterval(reload, 60_000);
    globalThis.addEventListener('focus', reload);
    document.addEventListener('visibilitychange', reload);

    void (async () => {
      const saved = loadConfig();
      const active = saved ?? (await loadTauriConfig());
      if (active) {
        config = active;
        await refreshRange(active, true);
      } else {
        connectionState = 'unconfigured';
      }
    })();

    return () => {
      globalThis.clearInterval(clockTimer);
      globalThis.clearInterval(reloadTimer);
      globalThis.removeEventListener('focus', reload);
      document.removeEventListener('visibilitychange', reload);
      if (bannerTimer !== null) globalThis.clearTimeout(bannerTimer);
    };
  });
</script>

<svelte:window onkeydown={handleGlobalKeydown} />

<div class="app">
  <TopBar
    {periodTitle}
    {view}
    {space}
    {activeProjects}
    {statusLabel}
    statusKind={connectionState}
    onToday={() => (anchorDate = todayKey)}
    onPrev={() => stepPeriod(-1)}
    onNext={() => stepPeriod(1)}
    onChangeView={(next) => (view = next)}
    {showActual}
    onToggleActual={view === 'month'
      ? undefined
      : () => {
          showActual = !showActual;
          saveShowActual(showActual);
          actualSelection = null;
        }}
    onChangeSpace={(key) => {
      rawSpaceKey = key;
      saveStoredSpaceKey(key);
    }}
    onOpenSettings={() => (settingsOpen = true)}
  />

  {#if bannerMessage}
    <div class="toast-error" role="alert">
      <span>{bannerMessage}</span>
      <button type="button" aria-label="Dismiss" onclick={() => (bannerMessage = null)}>×</button>
    </div>
  {/if}

  <div class="workspace">
    <Sidebar
      {anchorDate}
      {todayKey}
      {view}
      tasks={openTasks}
      {showAllCalendars}
      hasAnyCalendars={calendars.length > 0}
      onCreate={() => openCreatePopover(anchorDate, '09:00', '10:00', { x: 268, y: 120 })}
      onSelectDate={(d) => (anchorDate = d)}
      onToggleAllCalendars={(next) => {
        showAllCalendars = next;
        saveShowAllCalendars(next);
      }}
      onTaskDragStart={(t) => (draggedTask = t)}
      onTaskClick={(t) => openCreatePopover(anchorDate, '09:00', '10:00', { x: 268, y: 180 }, t)}
    />

    <main class="main-pane">
      {#if connectionState === 'unconfigured'}
        <div class="setup-bar">
          <span>Connect your <span class="mono">everything-server</span> to load and edit time blocks.</span>
          <button type="button" onclick={() => (settingsOpen = true)}>Connect server</button>
        </div>
      {/if}

      {#if actualOn && actualNotice}
        <div class="actual-notice" role="status">{actualNotice}</div>
      {/if}

      {#if view === 'month'}
        <MonthGrid
          {anchorDate}
          {todayKey}
          {schedules}
          onOpenDay={(dateKey) => {
            anchorDate = dateKey;
            view = 'day';
          }}
        />
      {:else}
        <TimeGrid
          days={visibleDays}
          {todayKey}
          {nowMinutes}
          {schedules}
          {selectedBlockKey}
          {draggedTask}
          onRequestCreate={openCreatePopover}
          onSelectBlock={(block, _startMin, _endMin, anchor) =>
            openEditPopoverFromBlock(block, anchor)}
          onCommitMove={handleCommitMove}
          onCommitResize={handleCommitResize}
          onDropTask={handleDropTask}
          actual={actualOn && !(actualNotice && actualByDate.size === 0) ? actualByDate : null}
          onSelectActual={(span, dateKey, anchor) => {
            popover = null;
            actualSelection = { span, dateKey, anchor };
          }}
        />
      {/if}
    </main>
  </div>
</div>

{#if popover}
  <BlockPopover
    {popover}
    {openTasks}
    projects={activeProjects}
    areas={activeAreas}
    onClose={() => (popover = null)}
    onSave={handlePopoverSave}
    onDelete={handlePopoverDelete}
  />
{/if}

{#if actualSelection && actualOn}
  <ActualPopover
    span={actualSelection.span}
    dateKey={actualSelection.dateKey}
    anchor={actualSelection.anchor}
    onClose={() => (actualSelection = null)}
  />
{/if}

<SettingsModal
  open={settingsOpen}
  {config}
  onClose={() => (settingsOpen = false)}
  onSave={handleSaveConfig}
  onClear={handleClearConfig}
/>

<style>
  .app {
    height: 100vh;
    display: flex;
    flex-direction: column;
    overflow: hidden;
    background: var(--bg);
  }

  .workspace {
    flex: 1;
    min-height: 0;
    display: flex;
    overflow: hidden;
  }

  .main-pane {
    flex: 1;
    min-width: 0;
    min-height: 0;
    padding: 0 14px 14px 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .setup-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    padding: 8px 14px;
    border-radius: 12px;
    background: var(--accent-soft);
    color: var(--accent-text);
    font-size: 13px;
    flex-shrink: 0;
  }

  .setup-bar button {
    height: 30px;
    padding: 0 12px;
    border: none;
    border-radius: 999px;
    background: var(--accent);
    color: var(--surface);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .actual-notice {
    padding: 8px 14px;
    border-radius: 12px;
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
    font-size: 13px;
    flex-shrink: 0;
  }

  .toast-error {
    position: fixed;
    bottom: 20px;
    left: 50%;
    transform: translateX(-50%);
    z-index: 70;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 16px;
    border-radius: 10px;
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    color: var(--danger);
    font-size: 13px;
    font-weight: 500;
    box-shadow: var(--shadow-popover);
    max-width: min(540px, calc(100vw - 32px));
  }

  .toast-error button {
    border: none;
    background: transparent;
    color: inherit;
    font-size: 18px;
    line-height: 1;
    cursor: pointer;
    padding: 0 2px;
  }
</style>
