<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { ALL_SPACE_KEY, PERSONAL_SPACE_KEY, spaceStorageKey } from '$lib/spaces';
  import type { SpaceSelection } from '$lib/types';

  interface Props {
    view: 'open' | 'done';
    space: SpaceSelection;
    activeProjects: ParaItem[];
    statusLabel: string;
    statusKind: string;
    onChangeView: (view: 'open' | 'done') => void;
    onChangeSpace: (key: string) => void;
    onOpenSettings: () => void;
  }

  let {
    view,
    space,
    activeProjects,
    statusLabel,
    statusKind,
    onChangeView,
    onChangeSpace,
    onOpenSettings,
  }: Props = $props();
</script>

<header class="topbar">
  <div class="side">
    <div class="brand">
      <div class="brand-mark" aria-hidden="true">e</div>
      <span class="brand-name">everything</span>
    </div>
    <a class="back" href="/">Calendar</a>
    <h1>Tasks</h1>
  </div>

  <div class="side">
    {#if statusKind !== 'live'}
      <span class={`status status-${statusKind}`} title={statusLabel}>{statusLabel}</span>
    {/if}

    <div class="view-switch" role="group" aria-label="Task view">
      <button
        type="button"
        class={{ active: view === 'open' }}
        aria-pressed={view === 'open'}
        onclick={() => onChangeView('open')}
      >
        Open
      </button>
      <button
        type="button"
        class={{ active: view === 'done' }}
        aria-pressed={view === 'done'}
        onclick={() => onChangeView('done')}
      >
        Done
      </button>
    </div>

    <select
      class="space-select"
      aria-label="Space switcher"
      value={spaceStorageKey(space)}
      onchange={(e) => onChangeSpace(e.currentTarget.value)}
    >
      <option value={PERSONAL_SPACE_KEY}>Personal</option>
      {#each activeProjects as project (project.id)}
        <option value={project.id}>{project.title}</option>
      {/each}
      <option value={ALL_SPACE_KEY}>All</option>
    </select>

    <button type="button" class="settings" onclick={onOpenSettings} title="Server connection">
      Server
    </button>
  </div>
</header>

<style>
  .topbar {
    height: 58px;
    padding: 0 16px;
    border-bottom: 1px solid var(--border-subtle);
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    flex-shrink: 0;
  }

  .side {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }

  .brand {
    display: flex;
    align-items: center;
    gap: 9px;
    margin-right: 12px;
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
  }

  .brand-name {
    font-size: 18px;
    font-weight: 500;
    letter-spacing: -0.02em;
  }

  .back,
  .settings,
  .space-select {
    height: 34px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .back {
    display: inline-flex;
    align-items: center;
    padding: 0 16px;
    text-decoration: none;
  }

  .settings {
    padding: 0 14px;
  }

  .back:hover,
  .settings:hover,
  .space-select:hover {
    background: var(--surface-hover);
  }

  h1 {
    margin: 0 0 0 4px;
    font-size: 19px;
    font-weight: 400;
  }

  .status {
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
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    padding: 2px;
    flex-shrink: 0;
  }

  .view-switch button {
    height: 28px;
    padding: 0 14px;
    border: none;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .view-switch button.active {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  .space-select {
    padding: 0 28px 0 12px;
    max-width: 170px;
  }
</style>
