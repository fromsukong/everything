<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { onMount } from 'svelte';
  import { ApiError, createApiClient } from '$lib/api';
  import MoneyBreakdown from '$lib/components/money/MoneyBreakdown.svelte';
  import MoneyBudgetDialog from '$lib/components/money/MoneyBudgetDialog.svelte';
  import MoneySummary from '$lib/components/money/MoneySummary.svelte';
  import MoneyTransactions from '$lib/components/money/MoneyTransactions.svelte';
  import MoneyTxDialog from '$lib/components/money/MoneyTxDialog.svelte';
  import SettingsModal from '$lib/components/SettingsModal.svelte';
  import TopBar from '$lib/components/TopBar.svelte';
  import {
    type ServerConfig,
    clearConfig,
    clearSnapshot,
    loadConfig,
    loadSnapshot,
    loadStoredSpaceKey,
    loadTauriConfig,
    saveConfig,
    saveStoredSpaceKey,
  } from '$lib/config';
  import {
    type MoneyMonth,
    type MoneyTx,
    currentMonthKey,
    formatMonthKeyTitle,
    moneySpaceParam,
    shiftMonthKey,
  } from '$lib/money';
  import {
    type MoneyTxChoice,
    type MoneyWrite,
    moneyErrorMessage,
    planTransactionWrites,
  } from '$lib/money-actions';
  import { activeProjectsOf, decodeStoredSpace } from '$lib/spaces';

  type ConnectionState = 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';
  type Editor = { kind: 'tx'; tx: MoneyTx } | { kind: 'budget'; space: string };

  let config = $state<ServerConfig | null>(null);
  let connectionState = $state<ConnectionState>('unconfigured');
  let settingsOpen = $state(false);
  let monthKey = $state(currentMonthKey());
  let rawSpaceKey = $state<string | null>(null);
  let paraItems = $state<ParaItem[]>([]);
  let data = $state<MoneyMonth | null>(null);
  let loading = $state(false);
  let loadError = $state<string | null>(null);
  let editor = $state<Editor | null>(null);
  let saving = $state(false);
  let saveError = $state<string | null>(null);
  /** Only the newest request may update the page. */
  let latestRequest = 0;

  const activeProjects = $derived(activeProjectsOf(paraItems));
  const space = $derived(decodeStoredSpace(rawSpaceKey, paraItems));
  const spaceParam = $derived(moneySpaceParam(space));
  const spaceNames = $derived(
    new Map(space.kind === 'all' ? activeProjects.map((p) => [p.id, p.title]) : []),
  );
  const editingTx = $derived(editor?.kind === 'tx' ? editor.tx : null);
  const editingBudget = $derived(editor?.kind === 'budget' ? editor.space : null);

  function spaceLabel(key: string): string {
    if (key === 'personal') return 'Personal';
    return activeProjects.find((p) => p.id === key)?.title ?? 'this project';
  }

  const statusLabel = $derived.by(() => {
    switch (connectionState) {
      case 'unconfigured':
        return 'Not connected';
      case 'syncing':
        return 'Syncing…';
      case 'live':
        return 'Live';
      case 'offline':
        return 'Offline';
      case 'error':
        return 'Sync error';
    }
  });

  function errorMessage(error: unknown, action: 'load' | 'save'): string {
    return moneyErrorMessage(error instanceof ApiError ? error : null, action);
  }

  async function loadMonth(): Promise<void> {
    if (!config) return;
    latestRequest += 1;
    const request = latestRequest;
    const wantedMonth = monthKey;
    const wantedSpace = spaceParam;
    // Never leave another month's or space's numbers under the new heading.
    if (data && (data.month !== wantedMonth || data.space !== wantedSpace)) data = null;
    loading = true;
    loadError = null;
    if (connectionState !== 'live') connectionState = 'syncing';
    try {
      const next = await createApiClient(config).getMoneyMonth(wantedMonth, wantedSpace);
      if (request !== latestRequest) return;
      data = next;
      connectionState = 'live';
    } catch (error) {
      if (request !== latestRequest) return;
      loadError = errorMessage(error, 'load');
      if (error instanceof ApiError && error.isAuthError) data = null;
      connectionState = error instanceof ApiError && error.isNetwork ? 'offline' : 'error';
    } finally {
      if (request === latestRequest) loading = false;
    }
  }

  async function connect(next: ServerConfig): Promise<void> {
    config = next;
    data = null;
    loading = true;
    connectionState = 'syncing';
    try {
      paraItems = await createApiClient(next).listPara();
    } catch {
      // The month request below reports connection problems; keep the cached projects.
    }
    await loadMonth();
  }

  function selectMonth(key: string): void {
    monthKey = key;
    void loadMonth();
  }

  function selectSpace(key: string): void {
    rawSpaceKey = key;
    saveStoredSpaceKey(key);
    void loadMonth();
  }

  function openEditor(next: Editor): void {
    saveError = null;
    editor = next;
  }

  function closeEditor(): void {
    editor = null;
    saveError = null;
  }

  /** Runs server writes in order, then reloads so the page shows what the server has. */
  async function write(steps: Array<() => Promise<void>>): Promise<void> {
    saving = true;
    saveError = null;
    let done = 0;
    try {
      for (const step of steps) {
        await step();
        done += 1;
      }
      closeEditor();
    } catch (error) {
      const message = errorMessage(error, 'save');
      saveError =
        done > 0 ? `The payee rule was saved, but not this transaction. ${message}` : message;
    }
    saving = false;
    await loadMonth();
  }

  function saveTransaction(tx: MoneyTx, choice: MoneyTxChoice): void {
    if (!config) return;
    const client = createApiClient(config);
    const run = (step: MoneyWrite): Promise<void> =>
      step.kind === 'rule'
        ? client.setMoneyRule(step.body)
        : client.setMoneyTransaction(step.id, step.body);
    void write(planTransactionWrites(tx, choice).map((step) => () => run(step)));
  }

  function saveBudget(budgetSpace: string, amountSatang: number): void {
    if (!config) return;
    const client = createApiClient(config);
    void write([() => client.setMoneyBudget(budgetSpace, amountSatang)]);
  }

  function showThisMonth(): void {
    selectMonth(currentMonthKey());
  }

  function handleGlobalKeydown(event: KeyboardEvent): void {
    if (event.metaKey || event.ctrlKey || event.altKey) return;
    if (event.key === 'Escape') {
      settingsOpen = false;
      return;
    }
    if (settingsOpen || editor) return;
    const target = event.target;
    if (target instanceof HTMLInputElement || target instanceof HTMLSelectElement) return;
    if (event.key.toLowerCase() === 't') showThisMonth();
    else if (event.key === 'ArrowLeft') selectMonth(shiftMonthKey(monthKey, -1));
    else if (event.key === 'ArrowRight') selectMonth(shiftMonthKey(monthKey, 1));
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
    data = null;
    paraItems = [];
    loading = false;
    loadError = null;
    connectionState = 'unconfigured';
  }

  onMount(() => {
    rawSpaceKey = loadStoredSpaceKey();
    paraItems = loadSnapshot()?.paraItems ?? [];
    void (async () => {
      const active = loadConfig() ?? (await loadTauriConfig());
      if (active) await connect(active);
    })();
  });
</script>

<svelte:window onkeydown={handleGlobalKeydown} />

<div class="app">
  <TopBar
    periodTitle={formatMonthKeyTitle(monthKey)}
    todayLabel="This month"
    todayTitle="This month (t)"
    {space}
    {activeProjects}
    {statusLabel}
    statusKind={connectionState}
    onToday={showThisMonth}
    onPrev={() => selectMonth(shiftMonthKey(monthKey, -1))}
    onNext={() => selectMonth(shiftMonthKey(monthKey, 1))}
    onChangeSpace={selectSpace}
    onOpenSettings={() => (settingsOpen = true)}
  />

  <main>
    <div class="content">
      {#if connectionState === 'unconfigured'}
        <div class="notice">
          <span>Connect your <span class="mono">everything-server</span> to see your money.</span>
          <button type="button" onclick={() => (settingsOpen = true)}>Connect server</button>
        </div>
      {/if}

      {#if loadError}
        <div class="notice error" role="alert">
          <span>{loadError}</span>
          <button type="button" onclick={() => void loadMonth()}>Try again</button>
        </div>
      {/if}

      {#if data}
        <div class="columns">
          <div class="column">
            <MoneySummary
              {data}
              canEditBudget={data.space !== 'all'}
              onEditBudget={() => openEditor({ kind: 'budget', space: spaceParam })}
              onSelectMonth={selectMonth}
            />
            <MoneyBreakdown {data} />
          </div>
          <div class="column">
            <MoneyTransactions
              transactions={data.transactions}
              {spaceNames}
              onSelect={(tx) => openEditor({ kind: 'tx', tx })}
            />
          </div>
        </div>
      {:else if loading}
        <p class="loading" role="status">Loading…</p>
      {/if}
    </div>
  </main>
</div>

{#if editingTx}
  {#key editingTx.id}
    <MoneyTxDialog
      tx={editingTx}
      projects={activeProjects}
      {saving}
      error={saveError}
      onSave={(choice) => saveTransaction(editingTx, choice)}
      onClose={closeEditor}
    />
  {/key}
{:else if editingBudget !== null && data}
  <MoneyBudgetDialog
    spaceLabel={spaceLabel(editingBudget)}
    budgetSatang={data.budgetSatang}
    {saving}
    error={saveError}
    onSave={(amountSatang) => saveBudget(editingBudget, amountSatang)}
    onClose={closeEditor}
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
    max-width: 1120px;
    margin: 0 auto;
    padding: 14px 16px 24px;
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .columns {
    display: grid;
    grid-template-columns: minmax(0, 2fr) minmax(0, 3fr);
    align-items: start;
    gap: 14px;
  }

  .column {
    display: flex;
    flex-direction: column;
    gap: 14px;
    min-width: 0;
  }

  @media (max-width: 759px) {
    .columns {
      grid-template-columns: minmax(0, 1fr);
    }
  }

  :global(.money-card) {
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    overflow: hidden;
  }

  :global(.money-card-title) {
    margin: 0;
    padding: 14px 18px 6px;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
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
    background: var(--accent);
    color: var(--surface);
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
