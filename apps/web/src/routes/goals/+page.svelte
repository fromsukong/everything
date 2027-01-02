<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { onMount } from 'svelte';
  import { ApiError, createApiClient } from '$lib/api';
  import { formatIsoDateKey } from '$lib/bkk';
  import GoalCard from '$lib/components/goals/GoalCard.svelte';
  import GoalDialog from '$lib/components/goals/GoalDialog.svelte';
  import GoalsHeader from '$lib/components/goals/GoalsHeader.svelte';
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
    type Goal,
    type UpsertGoalBody,
    goalToPutBody,
    goalsErrorMessage,
  } from '$lib/goals';
  import type { Habit, UpsertHabitBody } from '$lib/habits';
  import { type ProfileView, groupActiveGoals, onTrackSummary } from '$lib/periods';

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
  let goals = $state.raw<Goal[] | null>(null);
  let paraItems = $state.raw<ParaItem[]>([]);
  let habits = $state.raw<Habit[]>([]);
  let profile = $state.raw<ProfileView | null>(null);
  let loadError = $state<string | null>(null);

  let dialogOpen = $state(false);
  let editing = $state.raw<Goal | null>(null);
  let saving = $state(false);
  let saveError = $state<string | null>(null);
  let busyGoalId = $state<string | null>(null);

  let latestRequest = 0;

  const todayIso = $derived(formatIsoDateKey(new Date().toISOString()));
  const areas = $derived(paraItems.filter((i) => i.type === 'area'));
  const projects = $derived(paraItems.filter((i) => i.type === 'project' && i.status === 'active'));
  const areaNames = $derived(new Map(areas.map((a) => [a.id, a.title])));
  const activeGoals = $derived((goals ?? []).filter((g) => g.status === 'active'));
  const finishedGoals = $derived((goals ?? []).filter((g) => g.status !== 'active'));
  const periods = $derived(profile?.periods ?? null);
  const trackSummary = $derived(onTrackSummary(activeGoals));
  const goalGroups = $derived(groupActiveGoals(activeGoals, todayIso, periods));

  async function load(): Promise<void> {
    if (!config) return;
    latestRequest += 1;
    const request = latestRequest;
    if (connectionState !== 'live') connectionState = 'syncing';
    const api = createApiClient(config);
    const [goalsRes, paraRes, habitsRes, profileRes] = await Promise.allSettled([
      api.listGoals(),
      api.listPara(),
      api.listHabits(7),
      api.getProfile(),
    ]);
    if (request !== latestRequest) return;
    if (paraRes.status === 'fulfilled') paraItems = paraRes.value;
    if (habitsRes.status === 'fulfilled') habits = habitsRes.value;
    if (profileRes.status === 'fulfilled') profile = profileRes.value;
    else if (profileRes.reason instanceof ApiError && profileRes.reason.isAuthError) profile = null;

    if (goalsRes.status === 'fulfilled') {
      goals = goalsRes.value;
      loadError = null;
      connectionState = 'live';
    } else {
      const failure = goalsRes.reason instanceof ApiError ? goalsRes.reason : null;
      loadError = goalsErrorMessage(failure, 'load');
      if (failure?.isAuthError) goals = null;
      connectionState = failure?.isNetwork ? 'offline' : 'error';
    }
  }

  function openNew(): void {
    editing = null;
    saveError = null;
    dialogOpen = true;
  }

  function openEdit(goal: Goal): void {
    editing = goal;
    saveError = null;
    dialogOpen = true;
  }

  async function handleSave(body: UpsertGoalBody, newHabit: UpsertHabitBody | null): Promise<void> {
    if (!config || saving) return;
    saving = true;
    saveError = null;
    const api = createApiClient(config);
    try {
      let finalBody = body;
      if (newHabit) {
        const habit = await api.putHabit(crypto.randomUUID(), newHabit);
        finalBody = { ...body, measure: { kind: 'habit', habitId: habit.id } };
      }
      const id = editing ? editing.id : crypto.randomUUID();
      await api.putGoal(id, finalBody);
      dialogOpen = false;
      editing = null;
      saving = false;
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      saveError = goalsErrorMessage(failure, 'save');
      saving = false;
    }
  }

  async function handleDelete(id: string): Promise<void> {
    if (!config || saving) return;
    saving = true;
    saveError = null;
    try {
      await createApiClient(config).deleteGoal(id);
      dialogOpen = false;
      editing = null;
      saving = false;
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      saveError = goalsErrorMessage(failure, 'delete');
      saving = false;
    }
  }

  async function handleToggleStep(goal: Goal, stepId: string): Promise<void> {
    if (!config || busyGoalId) return;
    busyGoalId = goal.id;
    const updatedSteps = goal.steps.map((s) => (s.id === stepId ? { ...s, done: !s.done } : s));
    try {
      await createApiClient(config).putGoal(goal.id, { ...goalToPutBody(goal), steps: updatedSteps });
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      loadError = goalsErrorMessage(failure, 'save');
    } finally {
      busyGoalId = null;
    }
  }

  async function handleStatus(goal: Goal, action: 'complete' | 'drop' | 'reopen'): Promise<void> {
    if (!config || busyGoalId) return;
    busyGoalId = goal.id;
    const api = createApiClient(config);
    try {
      if (action === 'complete') await api.completeGoal(goal.id);
      else if (action === 'drop') await api.dropGoal(goal.id);
      else await api.reopenGoal(goal.id);
      await load();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      loadError = goalsErrorMessage(failure, 'save');
    } finally {
      busyGoalId = null;
    }
  }

  async function connect(next: ServerConfig): Promise<void> {
    config = next;
    goals = null;
    profile = null;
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
    goals = null;
    paraItems = [];
    habits = [];
    profile = null;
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
  <title>Goals · everything</title>
</svelte:head>

<div class="app">
  <GoalsHeader
    statusKind={connectionState}
    statusLabel={STATUS_LABELS[connectionState]}
    canCreate={Boolean(config)}
    onNewGoal={openNew}
    onOpenSettings={() => (settingsOpen = true)}
  />

  <main>
    <div class="content">
      {#if connectionState === 'unconfigured'}
        <div class="notice">
          <span>
            Connect your <span class="mono">everything-server</span> to track goals with live progress.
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

      {#if goals}
        {#if goals.length === 0}
          <div class="empty">
            <p class="empty-title">No goals yet</p>
            <p class="empty-sub">Track a weight target, savings, monthly spending limit, habit, or step-by-step plan.</p>
            {#if config}
              <button type="button" class="empty-cta" onclick={openNew}>Create your first goal</button>
            {/if}
          </div>
        {:else}
          {#if activeGoals.length > 0}
            <p class="track-summary tabular">{trackSummary}</p>
            {#each goalGroups as group (group.key)}
              <section class="goal-group" aria-labelledby={`goal-group-${group.key}`}>
                <header class="group-head">
                  <h2 id={`goal-group-${group.key}`}>{group.title}</h2>
                  {#if group.meta}
                    <span class="group-meta tabular">{group.meta}</span>
                  {/if}
                </header>
                <div class="list">
                  {#each group.goals as goal (goal.id)}
                    <GoalCard
                      {goal}
                      {todayIso}
                      areaName={goal.areaId ? (areaNames.get(goal.areaId) ?? null) : null}
                      busy={busyGoalId === goal.id}
                      onEdit={openEdit}
                      onToggleStep={(g, s) => void handleToggleStep(g, s)}
                      onChangeStatus={(g, a) => void handleStatus(g, a)}
                    />
                  {/each}
                </div>
              </section>
            {/each}
          {/if}

          {#if finishedGoals.length > 0}
            <details class="finished-section">
              <summary>Finished ({finishedGoals.length})</summary>
              <div class="list finished-list">
                {#each finishedGoals as goal (goal.id)}
                  <GoalCard
                    {goal}
                    {todayIso}
                    areaName={goal.areaId ? (areaNames.get(goal.areaId) ?? null) : null}
                    busy={busyGoalId === goal.id}
                    onEdit={openEdit}
                    onToggleStep={(g, s) => void handleToggleStep(g, s)}
                    onChangeStatus={(g, a) => void handleStatus(g, a)}
                  />
                {/each}
              </div>
            </details>
          {/if}
        {/if}
      {:else if connectionState === 'syncing'}
        <p class="loading" role="status">Loading…</p>
      {/if}
    </div>
  </main>
</div>

{#if dialogOpen}
  <GoalDialog
    goal={editing}
    {todayIso}
    {periods}
    {areas}
    {projects}
    {habits}
    {saving}
    error={saveError}
    onSave={(body, nh) => void handleSave(body, nh)}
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

  .track-summary {
    margin: 0 2px;
    font-size: 13px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  .goal-group {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .group-head {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 8px;
    padding: 4px 2px 0;
  }

  .group-head h2 {
    margin: 0;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  .group-meta {
    font-size: 12px;
    color: var(--text-secondary);
  }

  .list {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .finished-section {
    border-top: 1px solid var(--border-subtle);
    padding-top: 10px;
  }

  .finished-section summary {
    cursor: pointer;
    font-size: 13px;
    font-weight: 500;
    color: var(--text-muted);
    padding: 4px 2px;
    user-select: none;
  }

  .finished-list {
    margin-top: 10px;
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
