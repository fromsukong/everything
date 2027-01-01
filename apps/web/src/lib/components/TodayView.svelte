<script lang="ts">
  import type { ParaItem, Task, TodaySummary } from '@everything/api-contract';
  import {
    formatMinutes,
    formatShortDate,
    formatWeight,
    isParaStale,
    priorityLabel,
    safeExternalHref,
    shortDayLabel,
  } from '../format';

  interface Props {
    today: TodaySummary | null;
    tasks: Task[];
    paraItems: ParaItem[];
    canWrite: boolean;
    busyIds: string[];
    onQuickCapture: (title: string) => Promise<boolean>;
    onCompleteTask: (task: Task) => Promise<void>;
    onNavigate: (tab: 'tasks' | 'para' | 'health' | 'calendar') => void;
  }

  let {
    today,
    tasks,
    paraItems,
    canWrite,
    busyIds,
    onQuickCapture,
    onCompleteTask,
    onNavigate,
  }: Props = $props();

  let captureTitle = $state('');
  let capturing = $state(false);
  let captureError = $state<string | null>(null);
  let captureInput = $state<HTMLInputElement | null>(null);

  const targetSleepMinutes = $derived(today?.health.targetSleepMinutes ?? 480);
  const latestSleep = $derived(today?.health.latestSleep ?? null);
  const sleepProgressPct = $derived(
    latestSleep
      ? Math.min(100, Math.round((latestSleep.durationMinutes / targetSleepMinutes) * 100))
      : 0,
  );
  const sleepDeltaMinutes = $derived(
    latestSleep ? latestSleep.durationMinutes - targetSleepMinutes : null,
  );
  const recentSleep = $derived.by(() => {
    const nights = today?.health.sleepNights ?? [];
    return [...nights]
      .sort((a, b) => a.sleepDate.localeCompare(b.sleepDate))
      .slice(-7);
  });
  const sleepScaleMax = $derived(
    Math.max(
      targetSleepMinutes + 60,
      ...recentSleep.map((night) => night.durationMinutes),
    ),
  );

  const sortedWeights = $derived.by(() => {
    const history = today?.health.weightHistory ?? [];
    return [...history].sort((a, b) => b.measuredAt.localeCompare(a.measuredAt));
  });
  const latestWeight = $derived(today?.health.latestWeight ?? sortedWeights[0] ?? null);
  const previousWeight = $derived.by(() => {
    if (!latestWeight) {
      return null;
    }
    return sortedWeights.find((entry) => entry.id !== latestWeight.id) ?? null;
  });
  const weightDelta = $derived(
    latestWeight && previousWeight ? latestWeight.valueNum - previousWeight.valueNum : null,
  );

  const topTasks = $derived.by(() => {
    if (today) {
      return today.topTasks;
    }
    return tasks
      .filter((task) => task.status !== 'done' && task.status !== 'archived')
      .slice(0, 6);
  });

  const openTaskCount = $derived(
    today?.openTaskCount ??
      tasks.filter((task) => task.status !== 'done' && task.status !== 'archived').length,
  );
  const inboxCount = $derived(
    today?.inboxCount ?? tasks.filter((task) => task.status === 'inbox').length,
  );

  const activeParaItems = $derived(
    (today?.paraItems ?? paraItems).filter(
      (item) => item.type !== 'archive' && item.status === 'active',
    ),
  );
  const staleParaCount = $derived(
    today?.staleParaCount ??
      (today?.paraItems ?? paraItems).filter((item) => isParaStale(item)).length,
  );

  const paraTitleById = $derived.by(() => {
    const map = new Map<string, string>();
    for (const item of today?.paraItems ?? paraItems) {
      map.set(item.id, item.title);
    }
    return map;
  });

  const topTaskRows = $derived(
    topTasks.map((task) => ({
      task,
      href: safeExternalHref(task.externalUrl),
      busy: busyIds.includes(task.id),
      paraTitle: task.paraItemId ? paraTitleById.get(task.paraItemId) : undefined,
    })),
  );

  function isEditableTarget(target: EventTarget | null): boolean {
    if (!(target instanceof HTMLElement)) {
      return false;
    }
    const tag = target.tagName.toLowerCase();
    return tag === 'input' || tag === 'textarea' || tag === 'select' || target.isContentEditable;
  }

  function handleWindowKeydown(event: KeyboardEvent): void {
    if (event.key === '/' && !event.metaKey && !event.ctrlKey && !event.altKey) {
      if (!isEditableTarget(event.target) && canWrite && captureInput) {
        event.preventDefault();
        captureInput.focus();
      }
    }
  }

  async function handleCaptureSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    captureError = null;
    const trimmed = captureTitle.trim();
    if (!trimmed) {
      return;
    }
    if (!canWrite) {
      captureError = 'Connect to a live server to capture tasks.';
      return;
    }
    capturing = true;
    try {
      const ok = await onQuickCapture(trimmed);
      if (ok) {
        captureTitle = '';
      }
    } finally {
      capturing = false;
    }
  }

  function sleepBarPct(minutes: number): number {
    return Math.min(100, Math.max(4, Math.round((minutes / sleepScaleMax) * 100)));
  }
</script>

<svelte:window onkeydown={handleWindowKeydown} />

<div class="today-stack">
  <section class="metrics-grid" aria-label="Daily vitals and focus summary">
    <article class="card metric-card">
      <div class="card-head">
        <h2>Sleep last night</h2>
        <button type="button" class="text-link" onclick={() => onNavigate('health')}>
          14-day view
        </button>
      </div>
      {#if latestSleep}
        <div class="metric-row">
          <strong class="metric-value tabular">{formatMinutes(latestSleep.durationMinutes)}</strong>
          <span
            class={[
              'delta-pill tabular',
              {
                'delta-ok': sleepDeltaMinutes !== null && sleepDeltaMinutes >= 0,
                'delta-warn': sleepDeltaMinutes !== null && sleepDeltaMinutes < 0,
              },
            ]}
          >
            {#if sleepDeltaMinutes !== null}
              {sleepDeltaMinutes >= 0 ? '+' : '−'}{formatMinutes(Math.abs(sleepDeltaMinutes))} vs
              {formatMinutes(targetSleepMinutes)}
            {/if}
          </span>
        </div>
        <div
          class="progress-track"
          role="progressbar"
          aria-valuenow={latestSleep.durationMinutes}
          aria-valuemin={0}
          aria-valuemax={targetSleepMinutes}
          aria-label="Sleep duration versus target"
        >
          <div
            class={[
              'progress-fill',
              {
                'fill-ok': latestSleep.durationMinutes >= targetSleepMinutes,
                'fill-warn': latestSleep.durationMinutes < targetSleepMinutes,
              },
            ]}
            style={`width: ${sleepProgressPct}%`}
          ></div>
        </div>
        <div class="sleep-meta muted tabular">
          <span>{formatShortDate(latestSleep.sleepDate)}</span>
          <span>{sleepProgressPct}% of {formatMinutes(targetSleepMinutes)} goal</span>
        </div>
      {:else}
        <p class="empty-metric">No sleep logged yet.</p>
      {/if}

      {#if recentSleep.length > 0}
        <div class="mini-strip" aria-label="Last 7 nights of sleep">
          <div
            class="mini-bars-area"
            style={`grid-template-columns: repeat(${recentSleep.length}, minmax(0, 1fr))`}
          >
            <div
              class="mini-target-line"
              style={`bottom: ${Math.round((targetSleepMinutes / sleepScaleMax) * 100)}%`}
            ></div>
            {#each recentSleep as night (night.id)}
              <div
                class="mini-bar-slot"
                title={`${night.sleepDate}: ${formatMinutes(night.durationMinutes)}`}
              >
                <div
                  class={[
                    'mini-bar',
                    {
                      'bar-ok': night.durationMinutes >= targetSleepMinutes,
                      'bar-warn': night.durationMinutes < targetSleepMinutes,
                    },
                  ]}
                  style={`height: ${sleepBarPct(night.durationMinutes)}%`}
                ></div>
              </div>
            {/each}
          </div>
          <div
            class="mini-labels-row"
            style={`grid-template-columns: repeat(${recentSleep.length}, minmax(0, 1fr))`}
          >
            {#each recentSleep as night (night.id)}
              <span class="mini-label">{shortDayLabel(night.sleepDate)}</span>
            {/each}
          </div>
        </div>
      {/if}
    </article>

    <article class="card metric-card">
      <div class="card-head">
        <h2>Latest weight</h2>
        <button type="button" class="text-link" onclick={() => onNavigate('health')}>
          Log weight
        </button>
      </div>
      {#if latestWeight}
        <div class="metric-row">
          <strong class="metric-value tabular">
            {formatWeight(latestWeight.valueNum)}
            <span class="unit">{latestWeight.unit}</span>
          </strong>
          {#if weightDelta !== null}
            <span class="delta-pill delta-neutral tabular">
              {weightDelta > 0 ? '+' : weightDelta < 0 ? '−' : ''}{Math.abs(weightDelta).toFixed(1)}
              {latestWeight.unit}
            </span>
          {/if}
        </div>
        <p class="muted tabular">
          Measured {formatShortDate(latestWeight.measuredAt)}
          {#if previousWeight}
            · prev {formatWeight(previousWeight.valueNum)} {previousWeight.unit}
          {/if}
        </p>
      {:else}
        <p class="empty-metric">No weight entries yet.</p>
      {/if}
      <div class="divider"></div>
      <div class="summary-pair">
        <div>
          <span class="summary-num tabular">{openTaskCount}</span>
          <span class="summary-label">Open tasks ({inboxCount} inbox)</span>
        </div>
        <button type="button" class="text-link" onclick={() => onNavigate('tasks')}>
          Open board
        </button>
      </div>
    </article>

    <article class="card metric-card">
      <div class="card-head">
        <h2>PARA focus</h2>
        <button type="button" class="text-link" onclick={() => onNavigate('para')}>
          Review PARA
        </button>
      </div>
      <div class="metric-row">
        <strong class="metric-value tabular">{activeParaItems.length}</strong>
        <span class="muted">active items</span>
      </div>
      {#if staleParaCount > 0}
        <div class="stale-banner">
          <span class="stale-dot" aria-hidden="true"></span>
          <span>
            <strong class="tabular">{staleParaCount}</strong>
            {staleParaCount === 1 ? ' item is' : ' items are'} past review cadence.
          </span>
        </div>
      {:else if activeParaItems.length > 0}
        <p class="fresh-note">All active PARA items are within review cadence.</p>
      {:else}
        <p class="empty-metric">No active PARA items yet.</p>
      {/if}
      <div class="divider"></div>
      <button type="button" class="outline-btn" onclick={() => onNavigate('calendar')}>
        Open macro / micro calendar
      </button>
    </article>
  </section>

  <section class="card capture-card" aria-label="Quick capture to inbox">
    <form class="capture-form" onsubmit={handleCaptureSubmit}>
      <label class="sr-only" for="quick-capture-input">Quick capture task to inbox</label>
      <input
        id="quick-capture-input"
        bind:this={captureInput}
        bind:value={captureTitle}
        type="text"
        maxlength={300}
        placeholder={canWrite
          ? 'Quick capture to Inbox… (press Enter, or / to focus)'
          : 'Connect to server to capture tasks…'}
        disabled={!canWrite || capturing}
      />
      <button type="submit" class="primary-btn" disabled={!canWrite || capturing || !captureTitle.trim()}>
        {capturing ? 'Adding…' : 'Add'}
      </button>
    </form>
    {#if captureError}
      <p class="inline-error" role="alert">{captureError}</p>
    {/if}
  </section>

  <section class="card tasks-card" aria-label="Top tasks">
    <div class="card-head">
      <h2>Top tasks</h2>
      <button type="button" class="text-link" onclick={() => onNavigate('tasks')}>
        View all ({openTaskCount})
      </button>
    </div>

    {#if topTasks.length === 0}
      <p class="empty-list">No open tasks right now. Capture one above to start your day.</p>
    {:else}
      <ul class="task-list">
        {#each topTaskRows as row (row.task.id)}
          <li class="task-row">
            <button
              type="button"
              class="check-btn"
              aria-label={`Complete task ${row.task.title}`}
              disabled={!canWrite || row.busy || row.task.status === 'done'}
              onclick={() => onCompleteTask(row.task)}
            >
              <span class={['check-box', { checked: row.task.status === 'done' }]}></span>
            </button>
            <span
              class={`priority-dot p${row.task.priority}`}
              title={priorityLabel(row.task.priority)}
            ></span>
            <div class="task-main">
              <span class={['task-title', { 'done-text': row.task.status === 'done' }]}>
                {row.task.title}
              </span>
              <div class="task-meta">
                <span class="meta-pill">{priorityLabel(row.task.priority)}</span>
                {#if row.paraTitle}
                  <span class="meta-pill">{row.paraTitle}</span>
                {/if}
                {#if row.task.dueDate}
                  <span class="meta-pill tabular">Due {formatShortDate(row.task.dueDate)}</span>
                {/if}
                {#if row.href}
                  <a
                    class="issue-link mono"
                    href={row.href}
                    target="_blank"
                    rel="noopener noreferrer"
                  >
                    {row.task.externalId ?? 'Issue'}
                  </a>
                {/if}
              </div>
            </div>
            <span class="status-tag">{row.task.status}</span>
          </li>
        {/each}
      </ul>
    {/if}
  </section>
</div>

<style>
  .today-stack {
    display: flex;
    flex-direction: column;
    gap: 16px;
  }

  .metrics-grid {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 14px;
  }

  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 18px;
    box-shadow: var(--shadow-sm);
  }

  .metric-card {
    display: flex;
    flex-direction: column;
    gap: 10px;
    min-width: 0;
  }

  .card-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  h2 {
    margin: 0;
    font-size: 13px;
    font-weight: 600;
    color: var(--text-secondary);
    letter-spacing: 0.01em;
  }

  .text-link {
    border: none;
    background: transparent;
    padding: 0;
    font-size: 12px;
    font-weight: 600;
    color: var(--accent);
    cursor: pointer;
  }

  .text-link:hover {
    text-decoration: underline;
  }

  .metric-row {
    display: flex;
    align-items: baseline;
    flex-wrap: wrap;
    gap: 8px;
  }

  .metric-value {
    font-size: 26px;
    line-height: 1.1;
    font-weight: 700;
    color: var(--text);
  }

  .unit {
    font-size: 14px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  .delta-pill {
    font-size: 11px;
    font-weight: 600;
    padding: 2px 7px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface-muted);
    color: var(--text-secondary);
    white-space: nowrap;
  }

  .delta-ok {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .delta-warn {
    background: var(--amber-soft);
    border-color: var(--amber-border);
    color: var(--amber);
  }

  .delta-neutral {
    background: var(--surface-muted);
  }

  .progress-track {
    height: 8px;
    background: var(--surface-muted);
    border-radius: 999px;
    overflow: hidden;
  }

  .progress-fill {
    height: 100%;
    border-radius: 999px;
    transition: width 180ms ease;
  }

  .fill-ok {
    background: var(--accent-bar);
  }

  .fill-warn {
    background: var(--amber-bar);
  }

  .sleep-meta {
    display: flex;
    justify-content: space-between;
    font-size: 12px;
  }

  .muted {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .empty-metric {
    margin: 4px 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .mini-strip {
    margin-top: auto;
    padding-top: 8px;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .mini-bars-area {
    position: relative;
    height: 44px;
    display: grid;
    grid-template-columns: repeat(7, minmax(0, 1fr));
    gap: 6px;
    align-items: end;
  }

  .mini-labels-row {
    display: grid;
    grid-template-columns: repeat(7, minmax(0, 1fr));
    gap: 6px;
    text-align: center;
  }

  .mini-target-line {
    position: absolute;
    left: 0;
    right: 0;
    border-top: 1px dashed var(--border-strong);
    pointer-events: none;
  }

  .mini-bar-slot {
    height: 100%;
    width: 100%;
    display: flex;
    align-items: flex-end;
    justify-content: center;
    z-index: 1;
  }

  .mini-bar {
    width: 72%;
    max-width: 18px;
    border-radius: 3px 3px 1px 1px;
  }

  .bar-ok {
    background: var(--accent-bar);
  }

  .bar-warn {
    background: var(--amber-bar);
  }

  .mini-label {
    font-size: 10px;
    color: var(--text-muted);
  }

  .divider {
    height: 1px;
    background: var(--border);
    margin: auto 0 2px;
  }

  .summary-pair {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  .summary-num {
    font-size: 16px;
    font-weight: 700;
    margin-right: 6px;
  }

  .summary-label {
    font-size: 12px;
    color: var(--text-secondary);
  }

  .stale-banner {
    display: flex;
    align-items: center;
    gap: 8px;
    background: var(--amber-soft);
    border: 1px solid var(--amber-border);
    color: var(--amber);
    border-radius: var(--radius-sm);
    padding: 8px 10px;
    font-size: 12px;
  }

  .stale-dot {
    width: 7px;
    height: 7px;
    border-radius: 999px;
    background: var(--amber-bar);
    flex-shrink: 0;
  }

  .fresh-note {
    margin: 0;
    font-size: 12px;
    color: var(--accent);
    background: var(--accent-soft);
    border: 1px solid var(--accent-border);
    border-radius: var(--radius-sm);
    padding: 8px 10px;
  }

  .outline-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    color: var(--text);
    border-radius: var(--radius-sm);
    padding: 7px 10px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
    text-align: center;
  }

  .outline-btn:hover {
    background: var(--surface-muted);
  }

  .capture-card {
    padding: 12px 14px;
  }

  .capture-form {
    display: flex;
    gap: 8px;
    align-items: center;
  }

  .capture-form input {
    flex: 1;
    min-width: 0;
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 9px 12px;
    font-size: 14px;
  }

  .capture-form input:disabled {
    opacity: 0.65;
    cursor: not-allowed;
  }

  .primary-btn {
    border: 1px solid var(--accent);
    background: var(--accent);
    color: #ffffff;
    border-radius: var(--radius-sm);
    padding: 9px 16px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    white-space: nowrap;
  }

  .primary-btn:hover:not(:disabled) {
    background: var(--accent-hover);
  }

  .primary-btn:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }

  .inline-error {
    margin: 8px 0 0;
    font-size: 12px;
    color: var(--danger);
  }

  .tasks-card {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .empty-list {
    margin: 8px 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .task-list {
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
  }

  .task-row {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    padding: 10px 4px;
    border-top: 1px solid var(--border);
  }

  .task-row:first-child {
    border-top: none;
    padding-top: 4px;
  }

  .check-btn {
    border: none;
    background: transparent;
    padding: 2px;
    cursor: pointer;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex-shrink: 0;
  }

  .check-btn:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }

  .check-box {
    width: 17px;
    height: 17px;
    border-radius: 5px;
    border: 1.5px solid var(--border-strong);
    background: var(--surface);
    display: inline-block;
  }

  .check-btn:hover:not(:disabled) .check-box {
    border-color: var(--accent);
    background: var(--accent-soft);
  }

  .check-box.checked {
    background: var(--accent);
    border-color: var(--accent);
  }

  .priority-dot {
    width: 8px;
    height: 8px;
    border-radius: 999px;
    margin-top: 7px;
    flex-shrink: 0;
  }

  .p1 {
    background: #dc2626;
  }

  .p2 {
    background: #d97706;
  }

  .p3 {
    background: #059669;
  }

  .p4 {
    background: #a8a29e;
  }

  .task-main {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .task-title {
    font-size: 14px;
    font-weight: 500;
    color: var(--text);
    word-break: break-word;
  }

  .done-text {
    text-decoration: line-through;
    color: var(--text-muted);
  }

  .task-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
  }

  .meta-pill {
    font-size: 11px;
    color: var(--text-secondary);
    background: var(--surface-muted);
    padding: 1px 7px;
    border-radius: 999px;
  }

  .issue-link {
    font-size: 11px;
    font-weight: 600;
    color: var(--accent);
    background: var(--accent-soft);
    border: 1px solid var(--accent-border);
    padding: 1px 7px;
    border-radius: 999px;
    text-decoration: none;
  }

  .issue-link:hover {
    text-decoration: underline;
  }

  .status-tag {
    font-size: 11px;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    color: var(--text-muted);
    padding: 2px 6px;
    border-radius: var(--radius-sm);
    background: var(--surface-subtle);
    border: 1px solid var(--border);
    flex-shrink: 0;
  }

  .sr-only {
    position: absolute;
    width: 1px;
    height: 1px;
    padding: 0;
    margin: -1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
    border: 0;
  }

  @media (max-width: 960px) {
    .metrics-grid {
      grid-template-columns: repeat(2, minmax(0, 1fr));
    }
  }

  @media (max-width: 640px) {
    .metrics-grid {
      grid-template-columns: 1fr;
    }

    .capture-form {
      flex-direction: column;
      align-items: stretch;
    }
  }
</style>
