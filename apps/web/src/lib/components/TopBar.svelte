<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { ALL_SPACE_KEY, PERSONAL_SPACE_KEY, spaceStorageKey } from '$lib/spaces';
  import type { CalendarViewMode, SpaceSelection } from '$lib/types';

  interface Props {
    periodTitle: string;
    view: CalendarViewMode;
    space: SpaceSelection;
    activeProjects: ParaItem[];
    statusLabel: string;
    statusKind: 'unconfigured' | 'syncing' | 'live' | 'offline' | 'error';
    onToday: () => void;
    onPrev: () => void;
    onNext: () => void;
    onChangeView: (view: CalendarViewMode) => void;
    onChangeSpace: (key: string) => void;
    onOpenSettings: () => void;
  }

  let {
    periodTitle,
    view,
    space,
    activeProjects,
    statusLabel,
    statusKind,
    onToday,
    onPrev,
    onNext,
    onChangeView,
    onChangeSpace,
    onOpenSettings,
  }: Props = $props();

  const selectedSpaceKey = $derived(spaceStorageKey(space));
</script>

<header class="topbar">
  <div class="left">
    <div class="brand">
      <div class="brand-mark" aria-hidden="true">e</div>
      <span class="brand-name">everything</span>
    </div>

    <button type="button" class="today-btn" onclick={onToday} title="Today (t)">Today</button>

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
      <span class={`status-pill status-${statusKind}`} title={statusLabel}>{statusLabel}</span>
    {/if}

    <div class="view-switch" role="group" aria-label="Calendar view">
      <button
        type="button"
        class={['view-btn', { active: view === 'day' }]}
        aria-pressed={view === 'day'}
        onclick={() => onChangeView('day')}
        title="Day view (d)"
      >
        Day
      </button>
      <button
        type="button"
        class={['view-btn', { active: view === 'week' }]}
        aria-pressed={view === 'week'}
        onclick={() => onChangeView('week')}
        title="Week view (w)"
      >
        Week
      </button>
      <button
        type="button"
        class={['view-btn', { active: view === 'month' }]}
        aria-pressed={view === 'month'}
        onclick={() => onChangeView('month')}
        title="Month view (m)"
      >
        Month
      </button>
    </div>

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

  .brand {
    display: flex;
    align-items: center;
    gap: 9px;
    margin-right: 20px;
    user-select: none;
  }

  .brand-mark {
    width: 30px;
    height: 30px;
    border-radius: 8px;
    background: var(--accent);
    color: var(--surface);
    font-weight: 700;
    font-size: 16px;
    display: grid;
    place-items: center;
    flex-shrink: 0;
  }

  .brand-name {
    font-size: 18px;
    font-weight: 500;
    letter-spacing: -0.02em;
    color: var(--text);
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
