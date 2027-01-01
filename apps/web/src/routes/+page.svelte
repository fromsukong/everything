<script lang="ts">
  import type {
    CalendarEvent,
    CalendarView,
    HealthSummary,
    ParaItem,
    ParaUpsert,
    Task,
    TaskStatus,
    TodaySummary,
  } from '@everything/api-contract';
  import { onMount } from 'svelte';
  import {
    ApiError,
    type CreateTaskInput,
    type LogSleepPayload,
    type LogWeightPayload,
    createApiClient,
  } from '$lib/api';
  import CalendarViewPane from '$lib/components/CalendarView.svelte';
  import HealthView from '$lib/components/HealthView.svelte';
  import ParaView from '$lib/components/ParaView.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import TasksView from '$lib/components/TasksView.svelte';
  import TodayView from '$lib/components/TodayView.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadSnapshot,
    saveConfig,
    saveSnapshot,
  } from '$lib/config';
  import { formatDayHeading, formatSavedTime, isParaStale } from '$lib/format';

  type TabId = 'today' | 'tasks' | 'para' | 'health' | 'calendar';
  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  const navItems: { id: TabId; label: string; subtitle: string }[] = [
    { id: 'today', label: 'Today', subtitle: 'Daily vitals, capture, and focus' },
    { id: 'tasks', label: 'Tasks', subtitle: 'Server-authoritative inbox and workboard' },
    { id: 'para', label: 'PARA', subtitle: 'Projects, areas, resources, and reviews' },
    { id: 'health', label: 'Health', subtitle: '14-day sleep and weight logs' },
    { id: 'calendar', label: 'Calendar', subtitle: 'Macro schedule and micro telemetry' },
  ];

  let activeTab = $state<TabId>('today');
  let calendarView = $state<CalendarView>('macro');
  let config = $state<ServerConfig | null>(null);
  let connectionState = $state<ConnectionState>('unconfigured');
  let settingsOpen = $state(false);
  let syncing = $state(false);
  let calendarLoading = $state(false);
  let busyIds = $state<string[]>([]);

  let today = $state<TodaySummary | null>(null);
  let tasks = $state<Task[]>([]);
  let paraItems = $state<ParaItem[]>([]);
  let health = $state<HealthSummary | null>(null);
  let calendarMacro = $state<CalendarEvent[]>([]);
  let calendarMicro = $state<CalendarEvent[]>([]);
  let snapshotSavedAtIso = $state<string | null>(null);

  let errorBanner = $state<string | null>(null);
  let conflictMessage = $state<string | null>(null);
  let noticeMessage = $state<string | null>(null);
  let noticeTimer: ReturnType<typeof setTimeout> | null = null;

  const canWrite = $derived(config !== null && connectionState === 'live');
  const activeNav = $derived(navItems.find((item) => item.id === activeTab) ?? navItems[0]);
  const currentCalendarEvents = $derived(
    calendarView === 'macro' ? calendarMacro : calendarMicro,
  );
  const inboxCount = $derived(
    today?.inboxCount ?? tasks.filter((task) => task.status === 'inbox').length,
  );
  const staleParaCount = $derived(
    today?.staleParaCount ?? paraItems.filter((item) => isParaStale(item)).length,
  );

  const statusPillLabel = $derived.by(() => {
    switch (connectionState) {
      case 'unconfigured':
        return 'Not configured';
      case 'syncing':
        return snapshotSavedAtIso
          ? `Syncing · as of ${formatSavedTime(snapshotSavedAtIso)}`
          : 'Syncing…';
      case 'live':
        return 'Live';
      case 'offline':
        return snapshotSavedAtIso
          ? `Offline · as of ${formatSavedTime(snapshotSavedAtIso)}`
          : 'Offline';
      case 'error':
        return snapshotSavedAtIso
          ? `Error · as of ${formatSavedTime(snapshotSavedAtIso)}`
          : 'Connection error';
    }
  });

  function showNotice(message: string): void {
    noticeMessage = message;
    if (noticeTimer !== null) {
      globalThis.clearTimeout(noticeTimer);
    }
    noticeTimer = globalThis.setTimeout(() => {
      noticeMessage = null;
      noticeTimer = null;
    }, 3_200);
  }

  function addBusy(id: string): void {
    if (!busyIds.includes(id)) {
      busyIds = [...busyIds, id];
    }
  }

  function removeBusy(id: string): void {
    busyIds = busyIds.filter((entry) => entry !== id);
  }

  function persistSnapshot(): void {
    const savedAtIso = new Date().toISOString();
    snapshotSavedAtIso = savedAtIso;
    saveSnapshot({
      savedAtIso,
      today,
      tasks,
      paraItems,
      health,
      calendarMacro,
      calendarMicro,
    });
  }

  function handleActionError(error: unknown, fallback: string): void {
    if (error instanceof ApiError) {
      if (error.isConflict) {
        conflictMessage = error.message;
        return;
      }
      if (error.isNetwork) {
        connectionState = 'offline';
        errorBanner = `${error.message} Showing read-only snapshot.`;
        return;
      }
      errorBanner = error.message;
      return;
    }
    errorBanner = error instanceof Error ? error.message : fallback;
  }

  async function refreshAll(activeConfig: ServerConfig | null = config): Promise<void> {
    if (!activeConfig) {
      connectionState = 'unconfigured';
      return;
    }
    syncing = true;
    if (connectionState !== 'live') {
      connectionState = 'syncing';
    }
    errorBanner = null;
    conflictMessage = null;

    const client = createApiClient(activeConfig);
    const [todayRes, tasksRes, paraRes, healthRes, calRes] = await Promise.allSettled([
      client.getToday(),
      client.listTasks({ limit: 200 }),
      client.listPara(),
      client.getHealthSummary(),
      client.listCalendar(calendarView),
    ]);

    let successes = 0;
    let allNetworkFailures = true;
    const errors: string[] = [];

    const results = [todayRes, tasksRes, paraRes, healthRes, calRes];
    for (const result of results) {
      if (result.status === 'fulfilled') {
        successes += 1;
        allNetworkFailures = false;
      } else {
        const reason = result.reason;
        if (reason instanceof ApiError) {
          if (!reason.isNetwork) {
            allNetworkFailures = false;
          }
          if (!errors.includes(reason.message)) {
            errors.push(reason.message);
          }
        } else {
          allNetworkFailures = false;
          const msg = reason instanceof Error ? reason.message : 'Unexpected request error.';
          if (!errors.includes(msg)) {
            errors.push(msg);
          }
        }
      }
    }

    if (todayRes.status === 'fulfilled') {
      today = todayRes.value;
    }
    if (tasksRes.status === 'fulfilled') {
      tasks = tasksRes.value;
    }
    if (paraRes.status === 'fulfilled') {
      paraItems = paraRes.value;
    }
    if (healthRes.status === 'fulfilled') {
      health = healthRes.value;
    }
    if (calRes.status === 'fulfilled') {
      if (calendarView === 'macro') {
        calendarMacro = calRes.value;
      } else {
        calendarMicro = calRes.value;
      }
    }

    if (successes > 0) {
      connectionState = 'live';
      persistSnapshot();
      if (errors.length > 0) {
        errorBanner = `Partial sync: ${errors.join(' · ')}`;
      }
    } else if (allNetworkFailures) {
      connectionState = 'offline';
      errorBanner = errors[0] ?? 'Server unreachable.';
    } else {
      connectionState = 'error';
      errorBanner = errors.join(' · ') || 'Failed to sync with server.';
    }
    syncing = false;
  }

  async function refreshCalendarOnly(view: CalendarView): Promise<void> {
    if (!config || connectionState === 'unconfigured') {
      return;
    }
    calendarLoading = true;
    try {
      const client = createApiClient(config);
      const events = await client.listCalendar(view);
      if (view === 'macro') {
        calendarMacro = events;
      } else {
        calendarMicro = events;
      }
      if (connectionState === 'live') {
        persistSnapshot();
      }
    } catch (error) {
      handleActionError(error, 'Failed to load calendar events.');
    } finally {
      calendarLoading = false;
    }
  }

  async function handleSaveConfig(next: ServerConfig): Promise<void> {
    saveConfig(next);
    config = next;
    await refreshAll(next);
    showNotice('Connected and synced.');
  }

  function handleClearConfig(): void {
    clearConfig();
    clearSnapshot();
    config = null;
    today = null;
    tasks = [];
    paraItems = [];
    health = null;
    calendarMacro = [];
    calendarMicro = [];
    snapshotSavedAtIso = null;
    errorBanner = null;
    conflictMessage = null;
    connectionState = 'unconfigured';
    showNotice('Cleared local credentials and snapshot.');
  }

  async function handleCreateTask(input: CreateTaskInput): Promise<boolean> {
    if (!config) {
      return false;
    }
    errorBanner = null;
    conflictMessage = null;
    try {
      const client = createApiClient(config);
      await client.createTask(input);
      await refreshAll(config);
      showNotice(`Added “${input.title}”.`);
      return true;
    } catch (error) {
      handleActionError(error, 'Could not create task.');
      return false;
    }
  }

  async function handleQuickCapture(title: string): Promise<boolean> {
    return handleCreateTask({ title, status: 'inbox', priority: 3 });
  }

  async function handleCompleteTask(task: Task): Promise<void> {
    if (!config) {
      return;
    }
    addBusy(task.id);
    errorBanner = null;
    conflictMessage = null;
    try {
      const client = createApiClient(config);
      await client.completeTask(task.id, task.rev);
      await refreshAll(config);
      showNotice(`Completed “${task.title}”.`);
    } catch (error) {
      handleActionError(error, 'Could not complete task.');
    } finally {
      removeBusy(task.id);
    }
  }

  async function handleReopenTask(task: Task): Promise<void> {
    if (!config) {
      return;
    }
    addBusy(task.id);
    errorBanner = null;
    conflictMessage = null;
    try {
      const client = createApiClient(config);
      await client.reopenTask(task.id, task.rev);
      await refreshAll(config);
      showNotice(`Reopened “${task.title}”.`);
    } catch (error) {
      handleActionError(error, 'Could not reopen task.');
    } finally {
      removeBusy(task.id);
    }
  }

  async function handleMoveStatus(task: Task, nextStatus: TaskStatus): Promise<void> {
    if (!config) {
      return;
    }
    addBusy(task.id);
    errorBanner = null;
    conflictMessage = null;
    try {
      const client = createApiClient(config);
      await client.patchTask(task.id, { expectedRev: task.rev, status: nextStatus });
      await refreshAll(config);
      showNotice(`Moved “${task.title}” to ${nextStatus}.`);
    } catch (error) {
      handleActionError(error, 'Could not update task status.');
    } finally {
      removeBusy(task.id);
    }
  }

  async function handleUpsertPara(input: ParaUpsert): Promise<boolean> {
    if (!config) {
      return false;
    }
    errorBanner = null;
    try {
      const client = createApiClient(config);
      await client.upsertPara(input);
      await refreshAll(config);
      showNotice(`Saved PARA item “${input.title}”.`);
      return true;
    } catch (error) {
      handleActionError(error, 'Could not save PARA item.');
      return false;
    }
  }

  async function handleReviewPara(id: string): Promise<void> {
    if (!config) {
      return;
    }
    addBusy(id);
    errorBanner = null;
    try {
      const client = createApiClient(config);
      await client.reviewPara(id);
      await refreshAll(config);
      showNotice('Marked reviewed.');
    } catch (error) {
      handleActionError(error, 'Could not mark item reviewed.');
    } finally {
      removeBusy(id);
    }
  }

  async function handleArchivePara(id: string): Promise<void> {
    if (!config) {
      return;
    }
    addBusy(id);
    errorBanner = null;
    try {
      const client = createApiClient(config);
      await client.archivePara(id);
      await refreshAll(config);
      showNotice('Archived PARA item.');
    } catch (error) {
      handleActionError(error, 'Could not archive PARA item.');
    } finally {
      removeBusy(id);
    }
  }

  async function handleLogSleep(input: LogSleepPayload): Promise<boolean> {
    if (!config) {
      return false;
    }
    errorBanner = null;
    try {
      const client = createApiClient(config);
      await client.logSleep(input);
      await refreshAll(config);
      showNotice('Logged sleep entry.');
      return true;
    } catch (error) {
      handleActionError(error, 'Could not log sleep.');
      return false;
    }
  }

  async function handleLogWeight(input: LogWeightPayload): Promise<boolean> {
    if (!config) {
      return false;
    }
    errorBanner = null;
    try {
      const client = createApiClient(config);
      await client.logWeight(input);
      await refreshAll(config);
      showNotice('Logged weight entry.');
      return true;
    } catch (error) {
      handleActionError(error, 'Could not log weight.');
      return false;
    }
  }

  function handleChangeCalendarView(nextView: CalendarView): void {
    calendarView = nextView;
    void refreshCalendarOnly(nextView);
  }

  onMount(() => {
    const cached = loadSnapshot();
    if (cached) {
      snapshotSavedAtIso = cached.savedAtIso;
      today = cached.today;
      tasks = cached.tasks;
      paraItems = cached.paraItems;
      health = cached.health;
      calendarMacro = cached.calendarMacro;
      calendarMicro = cached.calendarMicro;
    }
    const saved = loadConfig();
    if (saved) {
      config = saved;
      void refreshAll(saved);
    } else {
      connectionState = 'unconfigured';
    }
    return () => {
      if (noticeTimer !== null) {
        globalThis.clearTimeout(noticeTimer);
      }
    };
  });
</script>

<div class="app-shell">
  <aside class="sidebar" aria-label="Primary navigation">
    <div class="brand">
      <div class="brand-mark" aria-hidden="true">e</div>
      <div>
        <div class="brand-name">everything</div>
        <div class="brand-sub">Personal OS</div>
      </div>
    </div>

    <nav class="nav-list">
      {#each navItems as item (item.id)}
        <button
          type="button"
          class={['nav-item', { active: activeTab === item.id }]}
          aria-current={activeTab === item.id ? 'page' : undefined}
          onclick={() => (activeTab = item.id)}
        >
          <span class="nav-icon" aria-hidden="true">
            {#if item.id === 'today'}
              <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7">
                <circle cx="10" cy="10" r="3.5" />
                <path d="M10 2.5v2M10 15.5v2M2.5 10h2M15.5 10h2M4.7 4.7l1.4 1.4M13.9 13.9l1.4 1.4M15.3 4.7l-1.4 1.4M6.1 13.9l-1.4 1.4" stroke-linecap="round" />
              </svg>
            {:else if item.id === 'tasks'}
              <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7">
                <rect x="3" y="3.5" width="14" height="13" rx="2.5" />
                <path d="m6.5 10 2.3 2.3 4.7-4.7" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
            {:else if item.id === 'para'}
              <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7">
                <path d="M3 6.5a2 2 0 0 1 2-2h3.4l1.6 1.8H15a2 2 0 0 1 2 2v5.7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6.5Z" stroke-linejoin="round" />
              </svg>
            {:else if item.id === 'health'}
              <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7">
                <path d="M2.5 10.5h3l2-4.5 3.2 8 2.2-3.5h4.6" stroke-linecap="round" stroke-linejoin="round" />
              </svg>
            {:else}
              <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7">
                <rect x="3" y="4.5" width="14" height="12.5" rx="2" />
                <path d="M6.5 3v3M13.5 3v3M3 8.5h14" stroke-linecap="round" />
              </svg>
            {/if}
          </span>
          <span class="nav-label">{item.label}</span>
          {#if item.id === 'tasks' && inboxCount > 0}
            <span class="nav-badge tabular">{inboxCount}</span>
          {:else if item.id === 'para' && staleParaCount > 0}
            <span class="nav-badge badge-warn tabular">{staleParaCount}</span>
          {/if}
        </button>
      {/each}
    </nav>

    <div class="sidebar-footer">
      <div class="server-meta">
        <span class={`status-dot dot-${connectionState}`} aria-hidden="true"></span>
        <span class="server-label">{statusPillLabel}</span>
      </div>
      {#if config}
        <div class="server-url mono" title={config.baseUrl}>{config.baseUrl}</div>
      {/if}
      <button type="button" class="sidebar-btn" onclick={() => (settingsOpen = true)}>
        Settings
      </button>
    </div>
  </aside>

  <div class="main-col">
    <header class="topbar">
      <div class="title-area">
        <div class="title-row">
          <h1>{activeNav?.label ?? 'Today'}</h1>
          {#if today?.todayDateBkk}
            <span class="date-chip tabular">{formatDayHeading(today.todayDateBkk)}</span>
          {/if}
        </div>
        <p class="subtitle">{activeNav?.subtitle ?? ''}</p>
      </div>

      <div class="topbar-actions">
        <span class={`status-pill pill-${connectionState}`}>
          <span class={`status-dot dot-${connectionState}`} aria-hidden="true"></span>
          <span>{statusPillLabel}</span>
        </span>
        <button
          type="button"
          class="toolbar-btn"
          disabled={!config || syncing}
          onclick={() => void refreshAll(config)}
        >
          {syncing ? 'Refreshing…' : 'Refresh'}
        </button>
        <button type="button" class="toolbar-btn" onclick={() => (settingsOpen = true)}>
          Settings
        </button>
      </div>
    </header>

    <nav class="mobile-nav" aria-label="Mobile navigation">
      {#each navItems as item (item.id)}
        <button
          type="button"
          class={['mobile-tab', { active: activeTab === item.id }]}
          onclick={() => (activeTab = item.id)}
        >
          {item.label}
        </button>
      {/each}
    </nav>

    <main class="content">
      {#if connectionState === 'unconfigured'}
        <section class="banner banner-setup" aria-label="Server setup required">
          <div>
            <strong>Connect your everything-server</strong>
            <p>
              This dashboard has zero demo data. Point it at your local
              <span class="mono">http://127.0.0.1:8788</span> or Tailscale HTTPS endpoint with a
              scoped bearer token.
            </p>
          </div>
          <button type="button" class="banner-btn" onclick={() => (settingsOpen = true)}>
            Connect server
          </button>
        </section>
      {:else if connectionState === 'offline'}
        <section class="banner banner-offline" role="status">
          <div>
            <strong>Offline mode (read-only)</strong>
            <p>
              {#if snapshotSavedAtIso}
                Showing last snapshot as of <strong class="tabular">{formatSavedTime(snapshotSavedAtIso)}</strong>.
                Writes stay disabled until the server is reachable.
              {:else}
                Unable to reach the server and no cached snapshot exists yet.
              {/if}
            </p>
          </div>
          <button type="button" class="banner-outline-btn" onclick={() => void refreshAll(config)}>
            Retry
          </button>
        </section>
      {/if}

      {#if conflictMessage}
        <div class="banner banner-conflict" role="alert">
          <div>
            <strong>Revision conflict (409)</strong>
            <p>{conflictMessage}</p>
          </div>
          <button type="button" class="banner-outline-btn" onclick={() => void refreshAll(config)}>
            Refresh state
          </button>
        </div>
      {/if}

      {#if errorBanner && connectionState !== 'offline'}
        <div class="banner banner-error" role="alert">
          <div>
            <strong>Sync warning</strong>
            <p>{errorBanner}</p>
          </div>
          <button type="button" class="banner-outline-btn" onclick={() => (settingsOpen = true)}>
            Check Settings
          </button>
        </div>
      {/if}

      {#if noticeMessage}
        <div class="notice-bar" role="status">{noticeMessage}</div>
      {/if}

      {#if activeTab === 'today'}
        <TodayView
          {today}
          {tasks}
          {paraItems}
          {canWrite}
          {busyIds}
          onQuickCapture={handleQuickCapture}
          onCompleteTask={handleCompleteTask}
          onNavigate={(tab) => (activeTab = tab)}
        />
      {:else if activeTab === 'tasks'}
        <TasksView
          {tasks}
          {paraItems}
          {canWrite}
          {busyIds}
          onCreateTask={handleCreateTask}
          onCompleteTask={handleCompleteTask}
          onReopenTask={handleReopenTask}
          onMoveStatus={handleMoveStatus}
        />
      {:else if activeTab === 'para'}
        <ParaView
          items={paraItems}
          {canWrite}
          {busyIds}
          onUpsert={handleUpsertPara}
          onReview={handleReviewPara}
          onArchive={handleArchivePara}
        />
      {:else if activeTab === 'health'}
        <HealthView
          {health}
          {canWrite}
          onLogSleep={handleLogSleep}
          onLogWeight={handleLogWeight}
        />
      {:else}
        <CalendarViewPane
          view={calendarView}
          events={currentCalendarEvents}
          {paraItems}
          loading={calendarLoading}
          onChangeView={handleChangeCalendarView}
        />
      {/if}
    </main>
  </div>
</div>

<SettingsModal
  open={settingsOpen}
  {config}
  onClose={() => (settingsOpen = false)}
  onSave={handleSaveConfig}
  onClear={handleClearConfig}
/>

<style>
  .app-shell {
    min-height: 100vh;
    display: grid;
    grid-template-columns: 228px minmax(0, 1fr);
  }

  .sidebar {
    background: var(--surface);
    border-right: 1px solid var(--border);
    padding: 18px 14px;
    display: flex;
    flex-direction: column;
    gap: 20px;
    position: sticky;
    top: 0;
    height: 100vh;
  }

  .brand {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 0 6px;
  }

  .brand-mark {
    width: 30px;
    height: 30px;
    border-radius: 8px;
    background: var(--text);
    color: #ffffff;
    font-weight: 700;
    font-size: 16px;
    display: flex;
    align-items: center;
    justify-content: center;
    flex-shrink: 0;
  }

  .brand-name {
    font-size: 15px;
    font-weight: 700;
    line-height: 1.15;
  }

  .brand-sub {
    font-size: 11px;
    color: var(--text-muted);
  }

  .nav-list {
    display: flex;
    flex-direction: column;
    gap: 3px;
  }

  .nav-item {
    border: 1px solid transparent;
    background: transparent;
    border-radius: var(--radius-sm);
    padding: 8px 10px;
    display: flex;
    align-items: center;
    gap: 10px;
    font-size: 13px;
    font-weight: 500;
    color: var(--text-secondary);
    cursor: pointer;
    text-align: left;
  }

  .nav-item:hover {
    background: var(--surface-subtle);
    color: var(--text);
  }

  .nav-item.active {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
    font-weight: 600;
  }

  .nav-icon {
    width: 17px;
    height: 17px;
    display: inline-flex;
    flex-shrink: 0;
  }

  .nav-icon svg {
    width: 17px;
    height: 17px;
  }

  .nav-label {
    flex: 1;
  }

  .nav-badge {
    font-size: 11px;
    font-weight: 700;
    padding: 1px 6px;
    border-radius: 999px;
    background: var(--surface-muted);
    color: var(--text-secondary);
  }

  .badge-warn {
    background: var(--amber-soft);
    color: var(--amber);
    border: 1px solid var(--amber-border);
  }

  .sidebar-footer {
    margin-top: auto;
    border-top: 1px solid var(--border);
    padding: 12px 6px 0;
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .server-meta {
    display: flex;
    align-items: center;
    gap: 7px;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
  }

  .server-url {
    font-size: 10px;
    color: var(--text-muted);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .sidebar-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 7px 10px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    margin-top: 2px;
  }

  .sidebar-btn:hover {
    background: var(--surface-muted);
  }

  .main-col {
    display: flex;
    flex-direction: column;
    min-width: 0;
  }

  .topbar {
    position: sticky;
    top: 0;
    z-index: 20;
    background: rgba(246, 245, 242, 0.92);
    backdrop-filter: blur(8px);
    border-bottom: 1px solid var(--border);
    padding: 14px 24px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
  }

  .title-area {
    min-width: 0;
  }

  .title-row {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  h1 {
    margin: 0;
    font-size: 20px;
    font-weight: 700;
    letter-spacing: -0.01em;
  }

  .date-chip {
    font-size: 11px;
    font-weight: 600;
    color: var(--text-secondary);
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 999px;
    padding: 2px 8px;
  }

  .subtitle {
    margin: 2px 0 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .topbar-actions {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  .status-pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 12px;
    font-weight: 600;
    padding: 5px 10px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    white-space: nowrap;
  }

  .pill-live {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .pill-offline,
  .pill-syncing {
    background: var(--amber-soft);
    border-color: var(--amber-border);
    color: var(--amber);
  }

  .pill-error {
    background: var(--danger-soft);
    border-color: var(--danger-border);
    color: var(--danger);
  }

  .status-dot {
    width: 7px;
    height: 7px;
    border-radius: 999px;
    background: #a8a29e;
    flex-shrink: 0;
  }

  .dot-live {
    background: var(--accent-bar);
  }

  .dot-offline,
  .dot-syncing {
    background: var(--amber-bar);
  }

  .dot-error {
    background: #dc2626;
  }

  .toolbar-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface);
    border-radius: var(--radius-sm);
    padding: 6px 11px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }

  .toolbar-btn:hover:not(:disabled) {
    background: var(--surface-subtle);
  }

  .toolbar-btn:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }

  .mobile-nav {
    display: none;
    overflow-x: auto;
    padding: 8px 16px;
    gap: 6px;
    background: var(--surface);
    border-bottom: 1px solid var(--border);
  }

  .mobile-tab {
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    border-radius: 999px;
    padding: 6px 12px;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
    cursor: pointer;
    white-space: nowrap;
  }

  .mobile-tab.active {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .content {
    width: 100%;
    max-width: 1120px;
    margin: 0 auto;
    padding: 20px 24px 36px;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .banner {
    border-radius: var(--radius-md);
    padding: 13px 16px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
    border: 1px solid var(--border);
    background: var(--surface);
  }

  .banner strong {
    font-size: 13px;
  }

  .banner p {
    margin: 2px 0 0;
    font-size: 12px;
    color: var(--text-secondary);
  }

  .banner-setup {
    border-color: var(--border-strong);
    background: var(--surface);
  }

  .banner-offline {
    border-color: var(--amber-border);
    background: var(--amber-soft);
    color: var(--amber);
  }

  .banner-offline p {
    color: var(--amber);
  }

  .banner-conflict,
  .banner-error {
    border-color: var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
  }

  .banner-conflict p,
  .banner-error p {
    color: var(--danger);
  }

  .banner-btn {
    border: 1px solid var(--accent);
    background: var(--accent);
    color: #ffffff;
    border-radius: var(--radius-sm);
    padding: 8px 14px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    white-space: nowrap;
  }

  .banner-outline-btn {
    border: 1px solid currentColor;
    background: transparent;
    color: inherit;
    border-radius: var(--radius-sm);
    padding: 6px 12px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    white-space: nowrap;
  }

  .notice-bar {
    background: var(--accent-soft);
    border: 1px solid var(--accent-border);
    color: var(--accent);
    border-radius: var(--radius-sm);
    padding: 8px 12px;
    font-size: 12px;
    font-weight: 600;
  }

  @media (max-width: 860px) {
    .app-shell {
      grid-template-columns: 1fr;
    }

    .sidebar {
      display: none;
    }

    .mobile-nav {
      display: flex;
    }

    .topbar {
      padding: 12px 16px;
    }

    .content {
      padding: 14px 16px 28px;
    }
  }
</style>
