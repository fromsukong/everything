<script lang="ts">
  import BrandNav from '$lib/components/BrandNav.svelte';

  interface Props {
    statusLabel: string;
    statusKind: string;
    canCreate: boolean;
    onCreate: () => void;
    onOpenSettings: () => void;
  }

  let { statusLabel, statusKind, canCreate, onCreate, onOpenSettings }: Props = $props();
</script>

<header class="topbar">
  <div class="side">
    <BrandNav />
    <h1>Projects</h1>
  </div>

  <div class="side">
    {#if statusKind !== 'live'}
      <span class={`status status-${statusKind}`} title={statusLabel}>{statusLabel}</span>
    {/if}

    {#if canCreate}
      <button type="button" class="create" onclick={onCreate}>New</button>
    {/if}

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

  h1 {
    margin: 0 0 0 4px;
    font-size: 19px;
    font-weight: 400;
  }

  .create,
  .settings {
    height: 34px;
    padding: 0 14px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .settings:hover {
    background: var(--surface-hover);
  }

  .create {
    border-color: transparent;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
  }

  .create:hover {
    background: var(--primary-btn-hover);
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
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .status-offline,
  .status-error {
    color: var(--danger);
    border-color: var(--danger-border);
    background: var(--danger-soft);
  }

  /* The navigation already names the page. */
  @media (max-width: 759px) {
    h1 {
      display: none;
    }

    .topbar {
      padding: 0 8px;
      gap: 6px;
    }
  }
</style>
