<script lang="ts">
  import { onMount } from 'svelte';
  import { ApiError, createApiClient } from '$lib/api';
  import HabitCard from '$lib/components/habits/HabitCard.svelte';
  import HabitDialog from '$lib/components/habits/HabitDialog.svelte';
  import HabitsHeader from '$lib/components/habits/HabitsHeader.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadTauriConfig,
    saveConfig,
  } from '$lib/config';
  import {
    HABITS_DAYS,
    type Habit,
    type UpsertHabitBody,
    habitsErrorMessage,
  } from '$lib/habits';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  const REFRESH_MS = 60_000;
  const STATUS_LABELS: Record<ConnectionState, string> = {
    unconfigured: 'Not connected',
    syncing: 'Syncing…',
    live: 'Live',
    offline: 'Offline',
    error: 'Sync error',
  };

  let config = $state.raw<ServerConfig | null>(null);
  let connectionState = $state<ConnectionState>('unconfigured');
  let settingsOpen = $state(false);
  let habits = $state.raw<Habit[] | null>(null);
  let loadError = $state<string | null>(null);

  let dialogOpen = $state(false);
  let editing = $state.raw<Habit | null>(null);
  let saving = $state(false);
  let saveError = $state<string | null>(null);

  let latestRequest = 0;

  async function load(): Promise<void> {
    if (!config) return;
    latestRequest += 1;
    const request = latestRequest;
    if (connectionState !== 'live') connectionState = 'syncing';
    try {
      const next = await createApiClient(config).listHabits(HABITS_DAYS);
      if (request !== latestRequest) return;
      habits = next;
      loadError = null;
      connectionState = 'live';
    } catch (error) {
      if (request !== latestRequest) return;
      const failure = error instanceof ApiError ? error : null;
      loadError = habitsErrorMessage(failure, 'load');
      if (failure?.isAuthError) habits = null;
      connectionState = failure?.isNetwork ? 'offline' : 'error';
    }
  }

  function openNew(): void {
    editing = null;
    saveError = null;
    dialogOpen = true;
  }

  function openEdit(habit: Habit): void {
    editing = habit;
    saveError = null;
    dialogOpen = true;
  }

  async function handleSave(body: UpsertHabitBody): Promise<void> {
    if (!config || saving) return;
    saving = true;
    saveError = null;
    const id = editing ? editing.id : crypto.randomUUID();
    try {
      await createApiClient(config).putHabit(id, body);
      dialogOpen = false;
      editing = null;
      saving = false;
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      saveError = habitsErrorMessage(failure, 'save');
      saving = false;
    }
  }

  async function handleDelete(id: string): Promise<void> {
    if (!config || saving) return;
    saving = true;
    saveError = null;
    try {
      await createApiClient(config).deleteHabit(id);
      dialogOpen = false;
      editing = null;
      saving = false;
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      saveError = habitsErrorMessage(failure, 'delete');
      saving = false;
    }
  }

  async function connect(next: ServerConfig): Promise<void> {
    config = next;
    habits = null;
    loadError = null;
    saveError = null;
    connectionState = 'syncing';
    await load();
  }

  async function handleSaveConfig(next: ServerConfig): Promise<void> {
    saveConfig(next);
    await connect(next);
  }

  function handleClearConfig(): void {
    clearConfig();
    clearSnapshot();
    latestRequest += 1;
    config = null;
    habits = null;
    loadError = null;
    saveError = null;
    dialogOpen = false;
    editing = null;
    connectionState = 'unconfigured';
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' && !dialogOpen) settingsOpen = false;
  }

  onMount(() => {
    const reload = (): void => {
      if (!document.hidden) void load();
    };
    const timer = globalThis.setInterval(reload, REFRESH_MS);
    window.addEventListener('focus', reload);
    document.addEventListener('visibilitychange', reload);

    void (async () => {
      const active = loadConfig() ?? (await loadTauriConfig());
      if (active) await connect(active);
    })();

    return () => {
      globalThis.clearInterval(timer);
      window.removeEventListener('focus', reload);
      document.removeEventListener('visibilitychange', reload);
    };
  });
</script>

<svelte:window onkeydown={handleKeydown} />

<svelte:head>
  <title>Habits · everything</title>
</svelte:head>

<div class="app">
  <HabitsHeader
    statusKind={connectionState}
    statusLabel={STATUS_LABELS[connectionState]}
    canCreate={Boolean(config)}
    onNewHabit={openNew}
    onOpenSettings={() => (settingsOpen = true)}
  />

  <main>
    <div class="content">
      {#if connectionState === 'unconfigured'}
        <div class="notice">
          <span>
            Connect your <span class="mono">everything-server</span> to track habits from your phone and activity.
          </span>
          <button type="button" onclick={() => (settingsOpen = true)}>Connect server</button>
        </div>
      {/if}

      {#if loadError}
        <div class="notice error" role="alert">
          <span>{loadError}</span>
          <button type="button" onclick={() => void load()}>Try again</button>
        </div>
      {/if}

      {#if habits}
        {#if habits.length === 0}
          <div class="empty">
            <p class="empty-title">No habits yet</p>
            <p class="empty-sub">Habits are measured automatically from NFC tags, workouts, sleep, and steps.</p>
            {#if config}
              <button type="button" class="empty-cta" onclick={openNew}>Create your first habit</button>
            {/if}
          </div>
        {:else}
          <div class="list">
            {#each habits as habit (habit.id)}
              <HabitCard {habit} onEdit={openEdit} />
            {/each}
          </div>
          <div class="legend" aria-hidden="true">
            <span><i class="sq sq-done"></i>Done</span>
            <span><i class="sq sq-pending"></i>Today</span>
            <span><i class="sq sq-missed"></i>Missed</span>
            <span><i class="sq sq-unknown"></i>No phone data</span>
            <span><i class="sq sq-before"></i>Before created</span>
          </div>
        {/if}
      {:else if connectionState === 'syncing'}
        <p class="loading" role="status">Loading…</p>
      {/if}
    </div>
  </main>
</div>

{#if dialogOpen}
  <HabitDialog
    habit={editing}
    {saving}
    error={saveError}
    onSave={(body) => void handleSave(body)}
    onDelete={(id) => void handleDelete(id)}
    onClose={() => {
      if (!saving) {
        dialogOpen = false;
        editing = null;
      }
    }}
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

  main {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  .content {
    max-width: 760px;
    margin: 0 auto;
    padding: 14px 14px 28px;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .list {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .legend {
    display: flex;
    flex-wrap: wrap;
    gap: 14px;
    padding: 2px 4px;
    font-size: 11px;
    color: var(--text-muted);
  }

  .legend span {
    display: inline-flex;
    align-items: center;
    gap: 6px;
  }

  .sq {
    width: 10px;
    height: 10px;
    border-radius: 2px;
    display: inline-block;
  }

  .sq-done {
    background: var(--area-border);
  }

  .sq-missed {
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
  }

  .sq-pending {
    background: var(--surface);
    border: 1.5px solid var(--accent);
  }

  .sq-unknown {
    background: var(--strip-bg);
    border: 1px dashed var(--strip-border);
  }

  .sq-before {
    background: var(--border-subtle);
    opacity: 0.45;
  }

  .empty {
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    padding: 36px 20px;
    text-align: center;
  }

  .empty-title {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
  }

  .empty-sub {
    margin: 6px 0 16px;
    font-size: 13px;
    color: var(--text-muted);
  }

  .empty-cta {
    height: 34px;
    padding: 0 16px;
    border: none;
    border-radius: 999px;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .notice {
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

  .notice > span {
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .notice.error {
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    color: var(--danger);
  }

  .notice button {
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

  .loading {
    margin: 24px 0;
    text-align: center;
    color: var(--text-muted);
  }
</style>
