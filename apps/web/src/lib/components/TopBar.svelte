<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import BrandNav from '$lib/components/BrandNav.svelte';
  import { ALL_SPACE_KEY, PERSONAL_SPACE_KEY, spaceStorageKey } from '$lib/spaces';
  import type { CalendarViewMode, SpaceSelection } from '$lib/types';

  interface Props {
    periodTitle: string;
    /** Calendar only: omit to hide the Day | Week | Month switch. */
    view?: CalendarViewMode;
    todayLabel?: string;
    todayTitle?: string;
    space: SpaceSelection;
    activeProjects: ParaItem[];
    statusLabel: string;
    statusKind: 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';
    /** Calendar only: omit to hide the Refresh button. */
    onRefresh?: () => void;
    refreshing?: boolean;
    /** When the phone last sent its calendars, already formatted; `null` hides it. */
    phoneSentAt?: string | null;
    onToday: () => void;
    onPrev: () => void;
    onNext: () => void;
    onChangeView?: (view: CalendarViewMode) => void;
    showActual?: boolean;
    /** Calendar day and week only: omit to hide the Actual toggle. */
    onToggleActual?: () => void;
    onChangeSpace: (key: string) => void;
    onOpenSettings: () => void;
  }

  let {
    periodTitle,
    view,
    todayLabel = 'Today',
    todayTitle = 'Today (t)',
    space,
    activeProjects,
    statusLabel,
    statusKind,
    onRefresh,
    refreshing = false,
    phoneSentAt = null,
    onToday,
    onPrev,
    onNext,
    onChangeView,
    showActual = false,
    onToggleActual,
    onChangeSpace,
    onOpenSettings,
  }: Props = $props();

  const selectedSpaceKey = $derived(spaceStorageKey(space));
  /** "Offline (read-only)" becomes "Offline" in a narrow window; the tooltip keeps all of it. */
  const shortStatusLabel = $derived(statusLabel.replace(/\s*\(.*\)$/, ''));
</script>

<header class={['topbar', { 'has-refresh': onRefresh }]}>
  <div class="left">
    <BrandNav />

    <button type="button" class="today-btn" onclick={onToday} title={todayTitle}>{todayLabel}</button>

    <div class="nav-arrows">
      <button type="button" class="icon-btn" onclick={onPrev} aria-label="Previous" title="Previous (←)">
        <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8">
          <path d="M12.5 4.5 7 10l5.5 5.5" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </button>
      <button type="button" class="icon-btn" onclick={onNext} aria-label="Next" title="Next (→)">
        <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8">
          <path d="M7.5 4.5 13 10l-5.5 5.5" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </button>
    </div>

    <h1 class="period-title">{periodTitle}</h1>
  </div>

  <div class="right">
    {#if statusKind !== 'live'}
      <span class={`status-pill status-${statusKind}`} title={statusLabel}>
        <span class="status-full">{statusLabel}</span>
        <span class="status-short">{shortStatusLabel}</span>
      </span>
    {/if}

    {#if onRefresh}
      <div class="refresh-group">
        {#if phoneSentAt}
          <span class="phone-sent tabular" title="When the phone last sent its calendars to the server">
            <span class="sent-who">Phone </span>sent {phoneSentAt}
          </span>
        {/if}
        <button
          type="button"
          class="refresh-btn"
          aria-busy={refreshing}
          onclick={onRefresh}
          title="Reload everything from the server"
        >
          <svg
            class={{ spin: refreshing }}
            viewBox="0 0 20 20"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M16 10a6 6 0 1 1-1.8-4.3M16 3.5v3.2h-3.2" />
          </svg>
          <span class="refresh-label">Refresh</span>
        </button>
      </div>
    {/if}

    {#if onToggleActual}
      <button
        type="button"
        class={['actual-btn', { active: showActual }]}
        aria-pressed={showActual}
        onclick={onToggleActual}
        title="Show what actually happened beside the plan"
      >
        Actual
      </button>
    {/if}

    {#if view !== undefined}
      <div class="view-switch" role="group" aria-label="Calendar view">
        <button
          type="button"
          class={['view-btn', { active: view === 'day' }]}
          aria-pressed={view === 'day'}
          onclick={() => onChangeView?.('day')}
          title="Day view (d)"
        >
          Day
        </button>
        <button
          type="button"
          class={['view-btn', { active: view === 'week' }]}
          aria-pressed={view === 'week'}
          onclick={() => onChangeView?.('week')}
          title="Week view (w)"
        >
          Week
        </button>
        <button
          type="button"
          class={['view-btn', { active: view === 'month' }]}
          aria-pressed={view === 'month'}
          onclick={() => onChangeView?.('month')}
          title="Month view (m)"
        >
          Month
        </button>
      </div>
    {/if}

    <label class="space-wrap">
      <span class="sr-only">Space</span>
      <select
        class="space-select"
        aria-label="Space switcher"
        value={selectedSpaceKey}
        onchange={(e) => onChangeSpace(e.currentTarget.value)}
      >
        <option value={PERSONAL_SPACE_KEY}>Personal</option>
        {#each activeProjects as project (project.id)}
          <option value={project.id}>{project.title}</option>
        {/each}
        <option value={ALL_SPACE_KEY}>All</option>
      </select>
    </label>

    <button
      type="button"
      class="icon-btn"
      onclick={onOpenSettings}
      aria-label="Settings"
      title="Settings"
    >
      <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.6">
        <circle cx="10" cy="10" r="2.75" />
        <path
          d="M16.2 12.1a1.2 1.2 0 0 0 .24 1.32l.04.04a1.45 1.45 0 1 1-2.05 2.05l-.04-.04a1.2 1.2 0 0 0-1.32-.24 1.2 1.2 0 0 0-.73 1.1v.12a1.45 1.45 0 1 1-2.9 0v-.06a1.2 1.2 0 0 0-.78-1.1 1.2 1.2 0 0 0-1.32.24l-.04.04a1.45 1.45 0 1 1-2.05-2.05l.04-.04a1.2 1.2 0 0 0 .24-1.32 1.2 1.2 0 0 0-1.1-.73h-.12a1.45 1.45 0 1 1 0-2.9h.06a1.2 1.2 0 0 0 1.1-.78 1.2 1.2 0 0 0-.24-1.32l-.04-.04a1.45 1.45 0 1 1 2.05-2.05l.04.04a1.2 1.2 0 0 0 1.32.24h.06a1.2 1.2 0 0 0 .73-1.1v-.12a1.45 1.45 0 1 1 2.9 0v.06a1.2 1.2 0 0 0 .73 1.1 1.2 1.2 0 0 0 1.32-.24l.04-.04a1.45 1.45 0 1 1 2.05 2.05l-.04.04a1.2 1.2 0 0 0-.24 1.32v.06a1.2 1.2 0 0 0 1.1.73h.12a1.45 1.45 0 1 1 0 2.9h-.06a1.2 1.2 0 0 0-1.1.73Z"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </svg>
    </button>
  </div>
</header>

<style>
  .topbar {
    height: 58px;
    padding: 0 16px;
    background: var(--bg);
    border-bottom: 1px solid var(--border-subtle);
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    flex-shrink: 0;
  }

  .left,
  .right {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }

  /* When space runs out the title truncates; the controls on the right stay on screen. */
  .right {
    flex-shrink: 0;
  }

  .today-btn {
    height: 34px;
    padding: 0 16px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
    flex-shrink: 0;
  }

  .today-btn:hover {
    background: var(--surface-hover);
  }

  .nav-arrows {
    display: flex;
    align-items: center;
    gap: 2px;
  }

  .icon-btn {
    width: 34px;
    height: 34px;
    border-radius: 50%;
    border: none;
    background: transparent;
    color: var(--text-secondary);
    display: grid;
    place-items: center;
    cursor: pointer;
    flex-shrink: 0;
  }

  .icon-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .icon-btn svg {
    width: 18px;
    height: 18px;
  }

  .period-title {
    margin: 0 0 0 4px;
    font-size: 19px;
    font-weight: 400;
    color: var(--text);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .status-pill {
    font-size: 11px;
    font-weight: 500;
    padding: 4px 10px;
    border-radius: 999px;
    border: 1px solid var(--border);
    color: var(--text-muted);
    background: var(--surface);
    white-space: nowrap;
  }

  .status-offline,
  .status-error {
    color: var(--danger);
    border-color: var(--danger-border);
    background: var(--danger-soft);
  }

  .view-switch {
    display: inline-flex;
    align-items: center;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    padding: 2px;
    flex-shrink: 0;
  }

  .view-btn {
    height: 28px;
    padding: 0 12px;
    border: none;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .view-btn:hover:not(.active) {
    background: var(--surface-hover);
  }

  .view-btn.active {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  .actual-btn {
    height: 34px;
    padding: 0 14px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
    flex-shrink: 0;
  }

  .actual-btn:hover:not(.active) {
    background: var(--surface-hover);
  }

  .actual-btn.active {
    border-color: transparent;
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  .refresh-group {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
  }

  .phone-sent {
    font-size: 11px;
    color: var(--text-muted);
    white-space: nowrap;
  }

  .refresh-btn {
    height: 34px;
    padding: 0 12px;
    display: inline-flex;
    align-items: center;
    gap: 6px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
    flex-shrink: 0;
  }

  .refresh-btn:hover {
    background: var(--surface-hover);
  }

  .refresh-btn[aria-busy='true'] {
    color: var(--accent-text);
    border-color: var(--accent);
  }

  .refresh-btn svg {
    width: 15px;
    height: 15px;
    flex-shrink: 0;
  }

  .spin {
    animation: spin 0.8s linear infinite;
  }

  @keyframes spin {
    to {
      transform: rotate(360deg);
    }
  }

  .space-wrap {
    display: inline-flex;
    align-items: center;
    flex-shrink: 0;
  }

  .space-select {
    height: 34px;
    padding: 0 28px 0 12px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
    max-width: 170px;
  }

  .space-select:hover {
    background: var(--surface-hover);
  }

  .status-short {
    display: none;
  }

  /* The desktop window opens at 1160px and can be as narrow as 820px. */
  @media (max-width: 1159px) {
    .status-full {
      display: none;
    }

    .status-short {
      display: inline;
    }

    .view-btn {
      padding-left: 9px;
      padding-right: 9px;
    }

    .today-btn,
    .actual-btn {
      padding: 0 12px;
    }


    .space-select {
      max-width: 130px;
    }
  }

  @media (max-width: 959px) {
    .topbar {
      padding: 0 10px;
      gap: 8px;
    }

    .left,
    .right {
      gap: 4px;
    }

    .period-title {
      font-size: 16px;
    }

    .nav-arrows .icon-btn {
      width: 30px;
    }

    .today-btn {
      padding: 0 8px;
    }

    .view-btn {
      padding-left: 7px;
      padding-right: 7px;
    }

    .space-select {
      max-width: 112px;
    }
  }

  /* The calendar bar carries Refresh too, so it compacts earlier than the other pages'. */
  @media (max-width: 1599px) {
    /* The sync time moves under the button, taking no width from the title. */
    .refresh-group {
      flex-direction: column-reverse;
      gap: 1px;
    }

    .phone-sent {
      font-size: 10px;
      line-height: 12px;
    }

    .phone-sent + .refresh-btn {
      height: 30px;
    }

    .has-refresh .status-full {
      display: none;
    }

    .has-refresh .status-short {
      display: inline;
    }
  }

  @media (max-width: 1279px) {
    .topbar.has-refresh :global(.brand-name) {
      display: none;
    }

    .topbar.has-refresh :global(.brand),
    .topbar.has-refresh :global(.app-nav) {
      margin-right: 0;
    }

    .topbar.has-refresh :global(.nav-link) {
      padding-left: 8px;
      padding-right: 8px;
    }

    .has-refresh .right {
      gap: 6px;
    }

    .has-refresh .view-btn {
      padding-left: 8px;
      padding-right: 8px;
    }

    .has-refresh .today-btn,
    .has-refresh .actual-btn {
      padding: 0 12px;
    }

    .has-refresh .space-select {
      max-width: 120px;
    }

    .has-refresh .period-title {
      margin-left: 0;
      font-size: 17px;
    }
  }

  /* One row at the default window size: the button keeps its icon and name for screen readers,
     and the labels give their width back to the date title. */
  @media (min-width: 1140px) and (max-width: 1279px) {
    .has-refresh .refresh-label {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    .has-refresh .refresh-btn {
      position: relative;
      padding: 0 10px;
    }

    .has-refresh .sent-who {
      display: none;
    }
  }

  /* Too narrow for one row: the controls go under the dates, and the time beside the button. */
  @media (max-width: 1139px) {
    .topbar.has-refresh {
      height: auto;
      flex-wrap: wrap;
      row-gap: 6px;
      padding-top: 8px;
      padding-bottom: 8px;
    }

    .has-refresh .left,
    .has-refresh .right {
      flex: 1 1 100%;
    }

    .has-refresh .right {
      justify-content: flex-end;
    }

    .has-refresh .refresh-group {
      flex-direction: row;
      gap: 8px;
    }

    .has-refresh .phone-sent {
      font-size: 11px;
    }

    .has-refresh .phone-sent + .refresh-btn {
      height: 34px;
    }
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
</style>
