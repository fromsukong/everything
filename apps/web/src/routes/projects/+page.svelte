<script lang="ts">
  import {
    type ParaItem,
    ParaItemSchema,
    type ParaType,
    type Task,
    TaskSchema,
    type TaskStatus,
  } from '@everything/api-contract';
  import { onMount } from 'svelte';
  import { ApiError, type EverythingApi, createApiClient } from '$lib/api';
  import { nowBkkDateKey } from '$lib/bkk';
  import ParaBudget from '$lib/components/projects/ParaBudget.svelte';
  import ParaFormDialog from '$lib/components/projects/ParaFormDialog.svelte';
  import ParaInfo from '$lib/components/projects/ParaInfo.svelte';
  import ParaList from '$lib/components/projects/ParaList.svelte';
  import ParaTasks from '$lib/components/projects/ParaTasks.svelte';
  import ProjectsHeader from '$lib/components/projects/ProjectsHeader.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import Notices from '$lib/components/tasks/Notices.svelte';
  import TaskDetail from '$lib/components/tasks/TaskDetail.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadSnapshot,
    loadTauriConfig,
    saveConfig,
    saveSnapshot,
  } from '$lib/config';
  import { currentMonthKey } from '$lib/money';
  import {
    PARA_TABS,
    type ParaDraft,
    canAddTask,
    createRequest,
    draftFromItem,
    editRequest,
    itemTasksError,
    newDraft,
    paraReadError,
    paraWriteError,
    periodEditRequest,
  } from '$lib/para';
  import type { ProfileView } from '$lib/periods';
  import { filterTasksForSpace, isTaskOpen } from '$lib/spaces';
  import { type Failure, createTaskActions } from '$lib/tasks/actions';
  import { taskSections } from '$lib/tasks/rules';
  import { type TaskStore, createTaskStore } from '$lib/tasks/store';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  interface TaskLoad {
    id: string;
    loading: boolean;
    loaded: boolean;
    error: string | null;
    forbidden: boolean;
    truncated: boolean;
  }

  interface Budget {
    id: string;
    budgetSatang: number | null;
    spentSatang: number;
    note: string | null;
  }

  interface FormState {
    id: string;
    item: ParaItem | null;
    initial: ParaDraft;
  }

  const PAGE_LIMIT = 200;
  const REFRESH_MS = 60_000;
  const STATUSES: TaskStatus[] = ['inbox', 'todo', 'doing', 'done'];
  const STATUS_LABELS: Record<ConnectionState, string> = {
    unconfigured: 'Not connected',
    syncing: 'Syncing…',
    live: 'Live',
    offline: 'Offline (read-only)',
    error: 'Sync error',
  };

  let config = $state<ServerConfig | null>(null);
  let api = $state.raw<EverythingApi | null>(null);
  let store: TaskStore | null = null;
  let tasks = $state.raw<Task[]>([]);
  let paraItems = $state.raw<ParaItem[]>([]);
  let profile = $state.raw<ProfileView | null>(null);
  let suggestions = $state.raw<{ title: string }[]>([]);
  let connectionState = $state<ConnectionState>('unconfigured');
  let paraLoaded = $state(false);
  let paraProblem = $state<string | null>(null);
  let tab = $state<ParaType>('project');
  let selectedId = $state<string | null>(null);
  let selectedTaskId = $state<string | null>(null);
  let view = $state<'open' | 'done'>('open');
  let todayKey = $state(nowBkkDateKey());
  let taskLoad = $state.raw<TaskLoad | null>(null);
  let budget = $state.raw<Budget | null>(null);
  let form = $state.raw<FormState | null>(null);
  let saving = $state(false);
  let saveError = $state<string | null>(null);
  let periodSaving = $state(false);
  let periodError = $state<string | null>(null);
  let busy = $state(false);
  let settingsOpen = $state(false);
  let failures = $state.raw<Failure[]>([]);
  let completed = $state<{ id: string; title: string } | null>(null);
  let paraTasks = $state<ParaTasks | null>(null);

  // Only the newest request of each kind may update the page.
  let paraRequest = 0;
  let taskRequest = 0;

  const actions = createTaskActions({
    api: () => api,
    store: () => store,
    onChange: (next) => {
      failures = next.failures;
      completed = next.completed;
    },
  });

  const selected = $derived(paraItems.find((item) => item.id === selectedId) ?? null);
  const periods = $derived(profile?.periods ?? null);
  const itemLoad = $derived(taskLoad?.id === selectedId ? taskLoad : null);
  const itemTasks = $derived(
    selectedId && !itemLoad?.forbidden
      ? filterTasksForSpace(tasks, { kind: 'project', projectId: selectedId }, paraItems)
      : [],
  );
  const sections = $derived(taskSections(itemTasks, view, todayKey));
  const selectedTask = $derived(itemTasks.find((task) => task.id === selectedTaskId) ?? null);
  const itemBudget = $derived(budget?.id === selectedId ? budget : null);
  // Offline, the banner says why; only a list with nothing to show needs its own word.
  const tasksProblem = $derived(
    connectionState !== 'offline'
      ? (itemLoad?.error ?? null)
      : sections.length > 0 || itemLoad?.loaded
        ? null
        : 'There is no saved copy of these tasks to show offline.',
  );
  const tabLabel = $derived(PARA_TABS.find((entry) => entry.type === tab)?.label ?? 'List');

  /** Keeps the projects for an instant or offline start, leaving the rest of the copy alone. */
  function rememberPara(items: ParaItem[]): void {
    const snapshot = loadSnapshot();
    saveSnapshot({
      blocks: snapshot?.blocks ?? [],
      calendars: snapshot?.calendars ?? [],
      events: snapshot?.events ?? [],
      lastSyncedAt: snapshot?.lastSyncedAt ?? null,
      tasks: snapshot?.tasks ?? [],
      paraItems: items,
      savedAtIso: snapshot?.savedAtIso ?? new Date().toISOString(),
    });
  }

  async function loadPara(): Promise<void> {
    const client = api;
    if (!client) return;
    paraRequest += 1;
    const request = paraRequest;
    if (connectionState !== 'live') connectionState = 'syncing';
    const [paraRes, profileRes] = await Promise.allSettled([
      client.listPara(),
      client.getProfile(),
    ]);
    if (request !== paraRequest || api !== client) return;
    if (profileRes.status === 'fulfilled') profile = profileRes.value;
    else if (profileRes.reason instanceof ApiError && profileRes.reason.isAuthError) profile = null;

    if (paraRes.status === 'fulfilled') {
      const items = paraRes.value;
      paraItems = items;
      paraLoaded = true;
      paraProblem = null;
      connectionState = 'live';
      rememberPara(items);
      if (selectedId && !items.some((item) => item.id === selectedId)) selectedId = null;
    } else {
      const error = paraRes.reason;
      connectionState = error instanceof ApiError && error.isNetwork ? 'offline' : 'error';
      paraProblem = paraReadError(error);
      // A token that may not read them must not keep showing an old copy.
      if (error instanceof ApiError && error.isAuthError) {
        paraItems = [];
        selectedId = null;
        paraLoaded = false;
      }
    }
  }

  async function loadBudget(client: EverythingApi, id: string, request: number): Promise<void> {
    if (paraItems.find((item) => item.id === id)?.type !== 'project') {
      budget = null;
      return;
    }
    try {
      const month = await client.getMoneyMonth(currentMonthKey(), id);
      if (request !== taskRequest) return;
      const { budgetSatang, spentSatang } = month;
      budget = { id, budgetSatang, spentSatang, note: null };
    } catch (error) {
      if (request !== taskRequest) return;
      // The banner already says the server is unreachable.
      if (error instanceof ApiError && error.isNetwork) return;
      const forbidden = error instanceof ApiError && error.isForbidden;
      // Keep the figures already shown through a passing failure.
      if (!forbidden && budget?.id === id && budget.note === null) return;
      budget = {
        id,
        budgetSatang: null,
        spentSatang: 0,
        note: forbidden
          ? 'Budget not shown: this token lacks read:money.'
          : 'The budget could not be loaded.',
      };
    }
  }

  /** The selected item's tasks and budget. */
  async function loadItem(): Promise<void> {
    const client = api;
    const target = store;
    const id = selectedId;
    if (!client || !target || !id) return;
    taskRequest += 1;
    const request = taskRequest;
    const previous = taskLoad?.id === id ? taskLoad : null;
    taskLoad = {
      id,
      loading: true,
      loaded: previous?.loaded ?? false,
      error: previous?.error ?? null,
      forbidden: previous?.forbidden ?? false,
      truncated: previous?.truncated ?? false,
    };
    void loadBudget(client, id, request);
    const since = target.beginFetch();
    try {
      const rows = await Promise.all(
        STATUSES.map((status) => client.listTasks({ status, paraItemId: id, limit: PAGE_LIMIT })),
      );
      if (request !== taskRequest || store !== target) return;
      const truncated = rows.some((list) => list.length >= PAGE_LIMIT);
      target.applyFetched(rows.flat(), {
        since,
        truncated,
        inScope: (task) => STATUSES.includes(task.status) && task.paraItemId === id,
      });
      taskLoad = { id, loading: false, loaded: true, error: null, forbidden: false, truncated };
    } catch (error) {
      if (request !== taskRequest || store !== target) return;
      taskLoad = {
        id,
        loading: false,
        loaded: previous?.loaded ?? false,
        error: itemTasksError(error),
        forbidden: error instanceof ApiError && error.isForbidden,
        truncated: previous?.truncated ?? false,
      };
    }
  }

  async function loadSuggestions(): Promise<void> {
    const client = api;
    if (!client) return;
    try {
      const next = await client.listItemSuggestions();
      if (api === client) suggestions = next;
    } catch {
      // Checklist suggestions are a convenience; the lists above report connection problems.
    }
  }

  async function refresh(): Promise<void> {
    await loadPara();
    await Promise.all([loadItem(), loadSuggestions()]);
  }

  function select(id: string): void {
    const item = paraItems.find((other) => other.id === id);
    if (!item) return;
    tab = item.type;
    if (id === selectedId) return;
    selectedId = id;
    selectedTaskId = null;
    periodError = null;
    view = 'open';
    void loadItem();
  }

  function closeItem(): void {
    selectedId = null;
    selectedTaskId = null;
  }

  function openForm(item: ParaItem | null): void {
    saveError = null;
    form = item
      ? { id: item.id, item, initial: draftFromItem(item) }
      : { id: crypto.randomUUID(), item: null, initial: newDraft(tab) };
  }

  async function save(draft: ParaDraft): Promise<void> {
    const client = api;
    const current = form;
    if (!client || !current) return;
    saving = true;
    saveError = null;
    try {
      const latest = current.item
        ? (paraItems.find((item) => item.id === current.id) ?? current.item)
        : null;
      const saved = await client.upsertPara(
        latest ? editRequest(latest, current.initial, draft) : createRequest(current.id, draft),
      );
      if (api !== client) return;
      form = null;
      paraItems = paraItems.some((item) => item.id === saved.id)
        ? paraItems.map((item) => (item.id === saved.id ? saved : item))
        : [...paraItems, saved];
      select(saved.id);
      await loadPara();
      await loadItem();
    } catch (error) {
      if (api === client) saveError = paraWriteError(error);
    } finally {
      saving = false;
    }
  }

  async function savePeriod(
    item: ParaItem,
    next: { startDate: string; targetDate: string },
  ): Promise<boolean> {
    const client = api;
    if (!client) return false;
    periodSaving = true;
    periodError = null;
    try {
      const latest = paraItems.find((other) => other.id === item.id) ?? item;
      const saved = await client.upsertPara(periodEditRequest(latest, next));
      if (api !== client) return false;
      paraItems = paraItems.map((other) => (other.id === saved.id ? saved : other));
      rememberPara(paraItems);
      await loadPara();
      return true;
    } catch (error) {
      if (api === client) periodError = paraWriteError(error);
      return false;
    } finally {
      periodSaving = false;
    }
  }

  async function markReviewed(item: ParaItem): Promise<void> {
    const client = api;
    if (!client) return;
    busy = true;
    try {
      await client.reviewPara(item.id);
      await loadPara();
    } catch (error) {
      actions.addFailure(
        `Could not mark “${item.title}” reviewed. ${paraWriteError(error)}`,
        () => void markReviewed(item),
      );
    } finally {
      busy = false;
    }
  }

  async function archive(item: ParaItem): Promise<void> {
    const client = api;
    if (!client) return;
    busy = true;
    try {
      await client.archivePara(item.id);
      // Follow the item to its new tab.
      if (selectedId === item.id) tab = 'archive';
      await loadPara();
      await loadItem();
    } catch (error) {
      actions.addFailure(
        `Could not archive “${item.title}”. ${paraWriteError(error)}`,
        () => void archive(item),
      );
    } finally {
      busy = false;
    }
  }

  function connect(next: ServerConfig): void {
    const client = createApiClient(next);
    const created: TaskStore = createTaskStore({
      fetchOne: async (id) => {
        try {
          return await client.getTask(id);
        } catch (error) {
          if (error instanceof ApiError && error.isNotFound) return null;
          throw error;
        }
      },
      onChange: () => {
        if (store === created) tasks = created.tasks();
      },
    });
    config = next;
    api = client;
    store = created;
    actions.reset();
  }

  function forget(): void {
    paraRequest += 1;
    taskRequest += 1;
    tasks = [];
    paraItems = [];
    profile = null;
    suggestions = [];
    paraLoaded = false;
    paraProblem = null;
    periodError = null;
    taskLoad = null;
    budget = null;
    form = null;
    closeItem();
  }

  async function handleSaveConfig(next: ServerConfig): Promise<void> {
    saveConfig(next);
    connect(next);
    forget();
    connectionState = 'syncing';
    await refresh();
  }

  function handleClearConfig(): void {
    clearConfig();
    clearSnapshot();
    actions.reset();
    config = null;
    api = null;
    store = null;
    forget();
    connectionState = 'unconfigured';
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.defaultPrevented || form) return;
    if (settingsOpen) {
      if (event.key === 'Escape') settingsOpen = false;
      return;
    }
    const target = event.target as HTMLElement | null;
    const typing =
      target !== null &&
      (['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) || target.isContentEditable);
    if (event.key === 'Escape') {
      if (typing) target.blur();
      else if (selectedTaskId) selectedTaskId = null;
      else closeItem();
      return;
    }
    if (typing || event.metaKey || event.ctrlKey || event.altKey) return;
    if (event.key === 'c' || event.key === 'n') {
      event.preventDefault();
      paraTasks?.focus();
    }
  }

  onMount(() => {
    const onFocus = (): void => {
      todayKey = nowBkkDateKey();
      if (document.visibilityState === 'visible') void refresh();
    };
    const clock = globalThis.setInterval(onFocus, REFRESH_MS);
    window.addEventListener('focus', onFocus);

    void (async () => {
      const active = loadConfig() ?? (await loadTauriConfig());
      if (!active) return;
      connect(active);
      const snapshot = loadSnapshot();
      if (snapshot) {
        paraItems = snapshot.paraItems.flatMap((row) => {
          const parsed = ParaItemSchema.safeParse(row);
          return parsed.success ? [parsed.data] : [];
        });
        const cached = snapshot.tasks.flatMap((row) => {
          const parsed = TaskSchema.safeParse(row);
          return parsed.success && isTaskOpen(parsed.data) ? [parsed.data] : [];
        });
        store?.applyFetched(cached, { since: 0, truncated: true, inScope: () => false });
      }
      await refresh();
    })();

    return () => {
      globalThis.clearInterval(clock);
      window.removeEventListener('focus', onFocus);
      actions.clearCompleted();
    };
  });
</script>

<svelte:window onkeydown={handleKeydown} />

<svelte:head>
  <title>Projects · everything</title>
</svelte:head>

<div class="app">
  <ProjectsHeader
    statusKind={connectionState}
    statusLabel={STATUS_LABELS[connectionState]}
    canCreate={api !== null}
    onCreate={() => openForm(null)}
    onOpenSettings={() => (settingsOpen = true)}
  />

  {#if connectionState === 'unconfigured'}
    <div class="banner">
      <span>Connect your <span class="mono">everything-server</span> to see your projects.</span>
      <button type="button" onclick={() => (settingsOpen = true)}>Connect server</button>
    </div>
  {:else if paraProblem}
    <div class="banner problem" role="alert">
      <span>
        {paraProblem}
        {#if connectionState === 'offline' && paraItems.length > 0}Showing the last copy.{/if}
      </span>
      <button type="button" onclick={() => void refresh()}>Try again</button>
    </div>
  {/if}

  <div class={['workspace', { 'has-item': selected, 'has-task': selectedTask }]}>
    <div class="list-pane">
      <ParaList
        items={paraItems}
        {tab}
        {selectedId}
        {todayKey}
        {periods}
        loaded={paraLoaded}
        onChangeTab={(next) => (tab = next)}
        onSelect={select}
      />
      {#if !paraLoaded && paraItems.length === 0 && connectionState === 'syncing'}
        <p class="empty" role="status">Loading…</p>
      {/if}
    </div>

    <main class="detail-pane">
      <div class="column">
        {#if selected}
          <button type="button" class="back" onclick={closeItem}>‹ {tabLabel}</button>
          {#key selected.id}
            <ParaInfo
              item={selected}
              items={paraItems}
              {todayKey}
              {periods}
              {busy}
              {periodSaving}
              {periodError}
              onSelect={select}
              onEdit={() => selected && openForm(selected)}
              onSavePeriod={(next) => (selected ? savePeriod(selected, next) : Promise.resolve(false))}
              onClearPeriodError={() => (periodError = null)}
              onReview={() => selected && void markReviewed(selected)}
              onArchive={() => selected && void archive(selected)}
            />
            {#if selected.type !== 'project'}
              <!-- Budgets are per project space; areas share Personal's. -->
            {:else if itemBudget?.note}
              <p class="empty">{itemBudget.note}</p>
            {:else if itemBudget && itemBudget.budgetSatang !== null}
              <ParaBudget
                spaceId={selected.id}
                budgetSatang={itemBudget.budgetSatang}
                spentSatang={itemBudget.spentSatang}
                linkToMoney={selected.status === 'active'}
              />
            {/if}
            <ParaTasks
              bind:this={paraTasks}
              item={selected}
              {sections}
              {view}
              {todayKey}
              {selectedTaskId}
              onAdd={canAddTask(selected) ? (body) => void actions.addTask(body) : null}
              loaded={itemLoad?.loaded ?? false}
              loading={itemLoad?.loading ?? false}
              problem={tasksProblem}
              truncated={itemLoad?.truncated ?? false}
              onChangeView={(next) => {
                view = next;
                selectedTaskId = null;
              }}
              onSelect={(id) => (selectedTaskId = id)}
              onToggleDone={(task) => void actions.toggleDone(task)}
            />
          {/key}
        {:else if paraItems.length > 0}
          <p class="empty">Select an item to see its details and tasks.</p>
        {/if}
      </div>
    </main>

    {#if selectedTask && api}
      <div class="task-pane">
        {#key selectedTask.id}
          <TaskDetail
            task={selectedTask}
            {api}
            {todayKey}
            {suggestions}
            spaceLabel={selected?.title ?? null}
            version={(id) => store?.version(id) ?? { rev: 0, external: 0 }}
            submit={actions.submit}
            onToggleDone={() => selectedTask && void actions.toggleDone(selectedTask)}
            onClose={() => (selectedTaskId = null)}
          />
        {/key}
      </div>
    {/if}
  </div>
</div>

<Notices
  {failures}
  completedTitle={completed?.title ?? null}
  onUndo={actions.undoComplete}
  onDismiss={actions.dismiss}
  onDismissAll={actions.dismissAll}
/>

{#if form}
  {#key form.id}
    <ParaFormDialog
      id={form.id}
      item={form.item}
      initial={form.initial}
      items={paraItems}
      {todayKey}
      {periods}
      {saving}
      error={saveError}
      onSave={(draft) => void save(draft)}
      onClose={() => (form = null)}
    />
  {/key}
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

  .banner {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin: 12px 14px 0;
    padding: 8px 14px;
    border-radius: 12px;
    background: var(--accent-soft);
    color: var(--accent-text);
    font-size: 13px;
  }

  .banner.problem {
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    color: var(--danger);
  }

  .banner button {
    flex-shrink: 0;
    height: 30px;
    padding: 0 12px;
    border: none;
    border-radius: 999px;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .workspace {
    flex: 1;
    min-height: 0;
    display: flex;
    overflow: hidden;
  }

  .list-pane {
    width: 292px;
    flex-shrink: 0;
    display: flex;
    flex-direction: column;
    gap: 10px;
    overflow-y: auto;
    padding: 12px 0 80px 14px;
  }

  .detail-pane {
    flex: 1;
    min-width: 0;
    overflow-y: auto;
    padding: 12px 14px 80px;
  }

  .column {
    max-width: 760px;
    margin: 0 auto;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .task-pane {
    display: flex;
    min-height: 0;
  }

  .back {
    display: none;
    align-self: flex-start;
    height: 30px;
    padding: 0 12px;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    font-size: 13px;
    cursor: pointer;
  }

  .empty {
    margin: 12px 0;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
  }

  /* Too narrow for three panes: the open task takes the details' place. */
  @media (max-width: 1119px) {
    .has-task .detail-pane {
      display: none;
    }

    .has-task .task-pane {
      flex: 1;
      min-width: 0;
      padding-left: 14px;
    }

    .has-task .task-pane :global(.detail) {
      flex: 1;
      width: auto;
    }
  }

  /* Too narrow for two: the list, then the item on top of it. */
  @media (max-width: 759px) {
    .list-pane {
      width: 100%;
      padding-right: 14px;
    }

    .workspace:not(.has-item) .detail-pane,
    .has-item .list-pane {
      display: none;
    }

    .back {
      display: block;
    }
  }
</style>
