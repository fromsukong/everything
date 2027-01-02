<script lang="ts">
  import type { ParaItem, ParaType } from '@everything/api-contract';
  import { PARA_TABS, itemsOfType, statusLabel } from '$lib/para';
  import { type LifePeriods, projectPeriodSummary } from '$lib/periods';
  import ParaBadge from './ParaBadge.svelte';

  interface Props {
    items: ParaItem[];
    tab: ParaType;
    selectedId: string | null;
    todayKey: string;
    periods: LifePeriods | null;
    /** The list has arrived, so an empty one can be called empty. */
    loaded: boolean;
    onChangeTab: (tab: ParaType) => void;
    onSelect: (id: string) => void;
  }

  let { items, tab, selectedId, todayKey, periods, loaded, onChangeTab, onSelect }: Props = $props();

  const shown = $derived(
    itemsOfType(items, tab).map((item) => ({
      item,
      period: item.type === 'project' ? projectPeriodSummary(item, todayKey, periods) : null,
    })),
  );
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
    {#each shown as { item, period } (item.id)}
      <li>
        <button
          type="button"
          class={{ selected: item.id === selectedId }}
          aria-current={item.id === selectedId ? 'true' : undefined}
          onclick={() => onSelect(item.id)}
        >
          <ParaBadge {item} {items} />
          <span class="row-body">
            <span class="row-top">
              <span class="title">{item.title}</span>
              {#if statusLabel(item)}
                <span class="state">{statusLabel(item)}</span>
              {/if}
            </span>
            {#if period}
              <span class="period-meta tabular">
                <span class="period-text">
                  {period.quarterLabel ?? period.rangeText}
                </span>
                {#if period.daysLeftText}
                  <span class={['period-left', { overdue: period.overdue }]}>
                    {period.daysLeftText}
                  </span>
                {/if}
              </span>
              {#if period.elapsedPercent !== null}
                <span
                  class="period-track"
                  role="progressbar"
                  aria-label={`${item.title} period elapsed`}
                  aria-valuenow={period.elapsedPercent}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <span
                    class={['period-fill', { overdue: period.overdue }]}
                    style={`width: ${period.elapsedPercent}%`}
                  ></span>
                </span>
              {/if}
            {/if}
          </span>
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

  .row-body {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .row-top {
    display: flex;
    align-items: center;
    gap: 8px;
    min-width: 0;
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

  .period-meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 6px;
    font-size: 11px;
    color: var(--text-muted);
  }

  .period-text {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .period-left {
    white-space: nowrap;
    flex-shrink: 0;
  }

  .period-left.overdue {
    color: var(--warn);
    font-weight: 500;
  }

  .period-track {
    display: block;
    width: 100%;
    height: 3px;
    border-radius: 999px;
    background: var(--surface-hover);
    overflow: hidden;
  }

  .period-fill {
    display: block;
    height: 100%;
    border-radius: 999px;
    background: var(--accent);
  }

  .period-fill.overdue {
    background: var(--warn);
  }

  .empty {
    margin: 12px 0;
    text-align: center;
    font-size: 13px;
    color: var(--text-muted);
  }
</style>
