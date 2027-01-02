<script lang="ts">
  import type { ParaItem, Task, TaskStatus } from '@everything/api-contract';
  import { TaskSchema } from '@everything/api-contract';
  import { onMount, untrack } from 'svelte';
  import { ApiError, type EverythingApi, createApiClient } from '$lib/api';
  import { nowBkkDateKey } from '$lib/bkk';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import Notices from '$lib/components/tasks/Notices.svelte';
  import QuickAdd from '$lib/components/tasks/QuickAdd.svelte';
  import TaskDetail from '$lib/components/tasks/TaskDetail.svelte';
  import TaskRow from '$lib/components/tasks/TaskRow.svelte';
  import TasksHeader from '$lib/components/tasks/TasksHeader.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadSnapshot,
    loadStoredSpaceKey,
    loadTauriConfig,
    saveConfig,
    saveSnapshot,
    saveStoredSpaceKey,
  } from '$lib/config';
  import {
    activeProjectsOf,
    decodeStoredSpace,
    filterTasksForSpace,
    isTaskOpen,
    spaceStorageKey,
  } from '$lib/spaces';
  import { type Failure, createTaskActions } from '$lib/tasks/actions';
  import { taskSections } from '$lib/tasks/rules';
  import { type TaskStore, createTaskStore } from '$lib/tasks/store';
  import type { SpaceSelection } from '$lib/types';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  const PAGE_LIMIT = 200;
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
  let suggestions = $state.raw<{ title: string }[]>([]);
  let connectionState = $state<ConnectionState>('unconfigured');
  let settingsOpen = $state(false);
  let view = $state<'open' | 'done'>('open');
  let todayKey = $state(nowBkkDateKey());
  let rawSpaceKey = $state<string | null>(null);
  let selectedId = $state<string | null>(null);
  let truncated = $state(false);
  /** The view and space whose list has arrived; only then can it be called empty. */
  let fetchedKey = $state<string | null>(null);
  let failures = $state.raw<Failure[]>([]);
  let completed = $state<{ id: string; title: string } | null>(null);
  let quickAdd = $state<QuickAdd | null>(null);

  let refreshGeneration = 0;
  let loadedKey: string | null = null;

  const actions = createTaskActions({
    api: () => api,
    store: () => store,
    onChange: (next) => {
      failures = next.failures;
      completed = next.completed;
    },
  });

  const activeProjects = $derived(activeProjectsOf(paraItems));
  const space = $derived<SpaceSelection>(decodeStoredSpace(rawSpaceKey, paraItems));
  const queryKey = $derived(`${view}:${spaceStorageKey(space)}`);
  const spaceProjectId = $derived(space.kind === 'project' ? space.projectId : null);
  const spaceTasks = $derived(filterTasksForSpace(tasks, space, paraItems));
  const sections = $derived(taskSections(spaceTasks, view, todayKey));
  const selected = $derived(spaceTasks.find((task) => task.id === selectedId) ?? null);
  const emptyText = $derived.by(() => {
    const where =
      space.kind === 'personal'
        ? ' in Life'
        : space.kind === 'project'
          ? ` in ${activeProjects.find((p) => p.id === space.projectId)?.title ?? 'this project'}`
          : '';
    return view === 'done' ? `Nothing done yet${where}.` : `No open tasks${where}.`;
  });

  function spaceLabel(task: Task): string | null {
    const paraId = task.paraItemId;
    if (!paraId || paraId === spaceProjectId) return null;
    return paraItems.find((item) => item.id === paraId)?.title ?? null;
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

  function rememberSnapshot(): void {
    const snapshot = loadSnapshot();
    saveSnapshot({
      blocks: snapshot?.blocks ?? [],
      calendars: snapshot?.calendars ?? [],
      events: snapshot?.events ?? [],
      lastSyncedAt: snapshot?.lastSyncedAt ?? null,
      tasks: tasks.filter(isTaskOpen),
      paraItems,
      savedAtIso: new Date().toISOString(),
    });
  }

  async function refresh(): Promise<void> {
    const client = api;
    const target = store;
    if (!client || !target) {
      connectionState = 'unconfigured';
      return;
    }
    refreshGeneration += 1;
    const generation = refreshGeneration;
    const key = queryKey;
    loadedKey = key;
    if (connectionState !== 'live') connectionState = 'syncing';
    const paraItemId = spaceProjectId ?? undefined;
    const showingDone = view === 'done';
    // One request per status, so a pile of synced issues cannot crowd inbox tasks out of the page.
    const statuses: TaskStatus[] = showingDone ? ['done'] : ['inbox', 'todo', 'doing'];
    const since = target.beginFetch();
    const [paraResult, suggestionResult, taskResult] = await Promise.allSettled([
      client.listPara(),
      client.listItemSuggestions(),
      Promise.all(
        statuses.map((status) => client.listTasks({ status, paraItemId, limit: PAGE_LIMIT })),
      ),
    ]);
    if (generation !== refreshGeneration || store !== target) return;

    if (paraResult.status === 'fulfilled') paraItems = paraResult.value;
    if (suggestionResult.status === 'fulfilled') suggestions = suggestionResult.value;
    if (taskResult.status === 'rejected') {
      const reason: unknown = taskResult.reason;
      const offline = reason instanceof ApiError && reason.isNetwork;
      connectionState = offline ? 'offline' : 'error';
      if (!offline) {
        actions.addFailure(reason instanceof ApiError ? reason.message : 'Failed to load tasks.');
      }
      return;
    }
    truncated = taskResult.value.some((rows) => rows.length >= PAGE_LIMIT);
    target.applyFetched(taskResult.value.flat(), {
      since,
      truncated,
      inScope: (task) =>
        statuses.includes(task.status) && (!paraItemId || task.paraItemId === paraItemId),
    });
    connectionState = 'live';
    fetchedKey = key;
    if (!showingDone && !paraItemId && !truncated) rememberSnapshot();
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.defaultPrevented || settingsOpen) {
      if (event.key === 'Escape') settingsOpen = false;
      return;
    }
    const target = event.target as HTMLElement | null;
    const typing =
      target !== null &&
      (['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) || target.isContentEditable);
    if (event.key === 'Escape') {
      if (typing) target.blur();
      else selectedId = null;
      return;
    }
    if (typing || event.metaKey || event.ctrlKey || event.altKey) return;
    if (event.key === 'c' || event.key === 'n') {
      event.preventDefault();
      quickAdd?.focus();
    }
  }

  async function handleSaveConfig(next: ServerConfig): Promise<void> {
    saveConfig(next);
    connect(next);
    tasks = [];
    fetchedKey = null;
    await refresh();
  }

  function handleClearConfig(): void {
    clearConfig();
    clearSnapshot();
    actions.reset();
    config = null;
    api = null;
    store = null;
    tasks = [];
    paraItems = [];
    suggestions = [];
    selectedId = null;
    fetchedKey = null;
    connectionState = 'unconfigured';
  }

  $effect(() => {
    const key = queryKey;
    if (api && loadedKey !== null && key !== loadedKey) {
      truncated = false;
      untrack(() => void refresh());
    }
  });

  onMount(() => {
    rawSpaceKey = loadStoredSpaceKey();

    const clock = globalThis.setInterval(() => (todayKey = nowBkkDateKey()), 60_000);
    const onFocus = (): void => {
      todayKey = nowBkkDateKey();
      if (document.visibilityState === 'visible') void refresh();
    };
    window.addEventListener('focus', onFocus);

    void (async () => {
      const active = loadConfig() ?? (await loadTauriConfig());
      if (!active) return;
      connect(active);
      const snapshot = loadSnapshot();
      if (snapshot) {
        paraItems = snapshot.paraItems;
        const cached = snapshot.tasks.flatMap((row) => {
          const parsed = TaskSchema.safeParse(row);
          return parsed.success ? [parsed.data] : [];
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
  <title>Tasks · everything</title>
</svelte:head>

<div class="app">
  <TasksHeader
    {view}
    {space}
    {activeProjects}
    statusKind={connectionState}
    statusLabel={STATUS_LABELS[connectionState]}
    onChangeView={(next) => {
      view = next;
      selectedId = null;
    }}
    onChangeSpace={(key) => {
      rawSpaceKey = key;
      saveStoredSpaceKey(key);
      selectedId = null;
    }}
    onOpenSettings={() => (settingsOpen = true)}
  />

  <div class="workspace">
    <main class="list-pane">
      <div class="column">
        {#if connectionState === 'unconfigured'}
          <div class="setup-bar">
            <span>Connect your <span class="mono">everything-server</span> to load your tasks.</span>
            <button type="button" onclick={() => (settingsOpen = true)}>Connect server</button>
          </div>
        {/if}

        <!-- Hidden until connected, so there is nowhere to type a task that cannot be sent. -->
        {#if view === 'open' && api}
          <QuickAdd
            bind:this={quickAdd}
            {todayKey}
            projects={activeProjects}
            {spaceProjectId}
            onAdd={(body) => void actions.addTask(body)}
          />
        {/if}

        {#if sections.length === 0}
          {#if fetchedKey === queryKey}
            <p class="empty">{emptyText}</p>
          {/if}
        {:else}
          {#each sections as section (section.key)}
            <section aria-label={section.title}>
              <h2 class={{ late: section.key === 'overdue' }}>
                {section.title}
                <span class="count tabular">{section.tasks.length}</span>
              </h2>
              <ul>
                {#each section.tasks as task (task.id)}
                  <TaskRow
                    {task}
                    {todayKey}
                    spaceLabel={spaceLabel(task)}
                    selected={task.id === selectedId}
                    onSelect={() => (selectedId = task.id)}
                    onToggleDone={() => void actions.toggleDone(task)}
                  />
                {/each}
              </ul>
            </section>
          {/each}
        {/if}

        {#if truncated}
          <p class="empty">
            The server returns at most {PAGE_LIMIT} tasks per status, so some are not shown here.
          </p>
        {/if}
      </div>
    </main>

    {#if selected && api}
      {#key selected.id}
        <TaskDetail
          task={selected}
          {api}
          {todayKey}
          {suggestions}
          spaceLabel={spaceLabel(selected)}
          version={(id) => store?.version(id) ?? { rev: 0, external: 0 }}
          submit={actions.submit}
          onToggleDone={() => selected && void actions.toggleDone(selected)}
          onClose={() => (selectedId = null)}
        />
      {/key}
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

  .list-pane {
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
    gap: 16px;
  }

  h2 {
    display: flex;
    align-items: baseline;
    gap: 8px;
    margin: 0 0 6px;
    padding: 0 14px;
    font-size: 12px;
    font-weight: 600;
    letter-spacing: 0.02em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  h2.late {
    color: var(--danger);
  }

  .count {
    font-size: 11px;
    font-weight: 500;
  }

  ul {
    list-style: none;
    margin: 0;
    padding: 0;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    overflow: hidden;
  }

  .empty {
    margin: 12px 0;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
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
  }

  .setup-bar button {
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
</style>
