<script lang="ts">
  import type { ParaItem, ParaType } from '@everything/api-contract';
  import { PARA_TABS, itemsOfType, statusLabel } from '$lib/para';
  import ParaBadge from './ParaBadge.svelte';

  interface Props {
    items: ParaItem[];
    tab: ParaType;
    selectedId: string | null;
    /** The list has arrived, so an empty one can be called empty. */
    loaded: boolean;
    onChangeTab: (tab: ParaType) => void;
    onSelect: (id: string) => void;
  }

  let { items, tab, selectedId, loaded, onChangeTab, onSelect }: Props = $props();

  const shown = $derived(itemsOfType(items, tab));
  const label = $derived(PARA_TABS.find((entry) => entry.type === tab)?.label ?? tab);
</script>

<div class="tabs" role="group" aria-label="PARA type">
  {#each PARA_TABS as entry (entry.type)}
    <button
      type="button"
      class={{ active: tab === entry.type }}
      aria-pressed={tab === entry.type}
      onclick={() => onChangeTab(entry.type)}
    >
      {entry.label}
    </button>
  {/each}
</div>

{#if shown.length > 0}
  <ul aria-label={label}>
    {#each shown as item (item.id)}
      <li>
        <button
          type="button"
          class={{ selected: item.id === selectedId }}
          aria-current={item.id === selectedId ? 'true' : undefined}
          onclick={() => onSelect(item.id)}
        >
          <ParaBadge {item} {items} />
          <span class="title">{item.title}</span>
          {#if statusLabel(item)}
            <span class="state">{statusLabel(item)}</span>
          {/if}
        </button>
      </li>
    {/each}
  </ul>
{:else if loaded}
  <p class="empty">
    {items.length === 0 ? 'No PARA items synced yet.' : `Nothing in ${label} yet.`}
  </p>
{/if}

<style>
  .tabs {
    display: flex;
    justify-content: space-between;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    padding: 2px;
    flex-shrink: 0;
  }

  .tabs button {
    flex: 1 0 auto;
    height: 28px;
    padding: 0 6px;
    border: none;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .tabs button.active {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  ul {
    list-style: none;
    margin: 0;
    padding: 0;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    overflow: hidden;
    flex-shrink: 0;
  }

  li {
    border-bottom: 1px solid var(--border-subtle);
  }

  li:last-child {
    border-bottom: none;
  }

  li button {
    width: 100%;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 11px 14px;
    border: none;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }

  li button:hover {
    background: var(--surface-hover);
  }

  li button.selected {
    background: var(--accent-soft);
  }

  li button:focus-visible {
    outline-offset: -2px;
  }

  .title {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .state {
    font-size: 12px;
    color: var(--text-muted);
    flex-shrink: 0;
  }

  .empty {
    margin: 12px 0;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
  }
</style>
