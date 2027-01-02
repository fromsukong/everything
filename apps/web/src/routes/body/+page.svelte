<script lang="ts">
  import { onMount } from 'svelte';
  import { ApiError, createApiClient } from '$lib/api';
  import {
    type BodySummary,
    INVALID_WEIGHT_MESSAGE,
    parseWeightKg,
    sleepRows,
    weightRows,
  } from '$lib/body';
  import {
    type WeightLogBody,
    bodyErrorMessage,
    isWeightSaved,
    keepsWeightEntry,
    planWeightEntry,
  } from '$lib/body-actions';
  import BodyHeader from '$lib/components/body/BodyHeader.svelte';
  import SleepNights from '$lib/components/body/SleepNights.svelte';
  import WeightHistory from '$lib/components/body/WeightHistory.svelte';
  import WeightLogForm from '$lib/components/body/WeightLogForm.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadTauriConfig,
    saveConfig,
  } from '$lib/config';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';

  const REFRESH_MS = 60_000;
  const SAVED_NOTE_MS = 4_000;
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
  let data = $state.raw<BodySummary | null>(null);
  let loadError = $state<string | null>(null);
  let draft = $state('');
  let saving = $state(false);
  let saved = $state(false);
  let saveError = $state<string | null>(null);

  /** A weight the server has not confirmed; a retry sends it again under the same id. */
  let pending: WeightLogBody | null = null;
  /** Only the newest request may update the page. */
  let latestRequest = 0;
  let savedTimer: ReturnType<typeof setTimeout> | null = null;

  const nights = $derived(data ? sleepRows(data.sleepNights, data.targetSleepMinutes) : []);
  const weights = $derived(data ? weightRows(data.weightHistory) : []);

  function hideSaved(): void {
    if (savedTimer !== null) globalThis.clearTimeout(savedTimer);
    savedTimer = null;
    saved = false;
  }

  function showSaved(): void {
    hideSaved();
    saved = true;
    savedTimer = globalThis.setTimeout(hideSaved, SAVED_NOTE_MS);
  }

  /** A save whose reply was lost is finished once the server lists it. */
  function settlePending(summary: BodySummary): void {
    if (saving || !pending || !isWeightSaved(pending, summary.weightHistory)) return;
    if (parseWeightKg(draft) === pending.valueNum) draft = '';
    pending = null;
    saveError = null;
    showSaved();
  }

  async function load(): Promise<void> {
    if (!config) return;
    latestRequest += 1;
    const request = latestRequest;
    if (connectionState !== 'live') connectionState = 'syncing';
    try {
      const next = await createApiClient(config).getHealthSummary();
      if (request !== latestRequest) return;
      data = next;
      loadError = null;
      connectionState = 'live';
      settlePending(next);
    } catch (error) {
      if (request !== latestRequest) return;
      const failure = error instanceof ApiError ? error : null;
      loadError = bodyErrorMessage(failure, 'load');
      if (failure?.isAuthError) data = null;
      connectionState = failure?.isNetwork ? 'offline' : 'error';
    }
  }

  async function logWeight(): Promise<void> {
    if (!config || saving || draft.trim() === '') return;
    hideSaved();
    const value = parseWeightKg(draft);
    if (value === null) {
      saveError = INVALID_WEIGHT_MESSAGE;
      return;
    }
    const entry = planWeightEntry(pending, value, Date.now(), () => crypto.randomUUID());
    pending = entry;
    saving = true;
    saveError = null;
    try {
      await createApiClient(config).logWeight(entry);
      pending = null;
      draft = '';
      showSaved();
    } catch (error) {
      const failure = error instanceof ApiError ? error : null;
      if (failure && !keepsWeightEntry(failure.status)) pending = null;
      saveError = bodyErrorMessage(failure, 'save');
    }
    saving = false;
    await load();
  }

  function handleWeightInput(): void {
    if (saveError === INVALID_WEIGHT_MESSAGE) saveError = null;
    if (draft.trim() === '') {
      // An emptied field abandons the entry.
      pending = null;
      saveError = null;
    }
  }

  async function connect(next: ServerConfig): Promise<void> {
    config = next;
    data = null;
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
    hideSaved();
    latestRequest += 1;
    config = null;
    data = null;
    loadError = null;
    saveError = null;
    pending = null;
    draft = '';
    connectionState = 'unconfigured';
  }

  function handleKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') settingsOpen = false;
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
      hideSaved();
    };
  });
</script>

<svelte:window onkeydown={handleKeydown} />

<svelte:head>
  <title>Body · everything</title>
</svelte:head>

<div class="app">
  <BodyHeader
    statusKind={connectionState}
    statusLabel={STATUS_LABELS[connectionState]}
    onOpenSettings={() => (settingsOpen = true)}
  />

  <main>
    <div class="content">
      {#if connectionState === 'unconfigured'}
        <div class="notice">
          <span>
            Connect your <span class="mono">everything-server</span> to see your sleep and weight.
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

      <!-- Hidden until connected, so there is nowhere to type a weight that cannot be sent. -->
      {#if config}
        <WeightLogForm
          bind:value={draft}
          {saving}
          {saved}
          error={saveError}
          onInput={handleWeightInput}
          onSubmit={() => void logWeight()}
        />
      {/if}

      {#if data}
        <SleepNights rows={nights} />
        <WeightHistory rows={weights} />
      {:else if connectionState === 'syncing'}
        <p class="loading" role="status">Loading…</p>
      {/if}
    </div>
  </main>
</div>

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
    padding: 14px 14px 24px;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  :global(.body-card) {
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
  }

  :global(.body-card-title) {
    margin: 0;
    padding: 14px 18px 6px;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  :global(.body-rows) {
    list-style: none;
    margin: 0;
    padding: 0 0 6px;
  }

  :global(.body-rows li) {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 10px 18px;
  }

  :global(.body-rows li + li) {
    border-top: 1px solid var(--border-subtle);
  }

  :global(.body-empty) {
    margin: 0;
    padding: 6px 18px 18px;
    font-size: 13px;
    color: var(--text-muted);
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
