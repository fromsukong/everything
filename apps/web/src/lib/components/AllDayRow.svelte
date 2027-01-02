<script lang="ts">
  import { ALL_DAY_MAX_ROWS, collapseSpanRows, layoutSpanRows } from '$lib/spans';
  import type { SpanEvent } from '$lib/types';
  import SpanBar from './SpanBar.svelte';

  interface Props {
    days: string[];
    /** Per-day spans run together; each is drawn once. */
    spans: SpanEvent[];
    /** Width of the time grid's scrollbar, so the columns line up. */
    gutterPx: number;
  }

  let { days, spans, gutterPx }: Props = $props();

  let expanded = $state(false);

  const segments = $derived(layoutSpanRows(spans, days));
  const overflows = $derived(segments.some((segment) => segment.row >= ALL_DAY_MAX_ROWS));
  const shown = $derived(
    expanded
      ? { visible: segments, more: [] as number[] }
      : collapseSpanRows(segments, days.length),
  );
  const columns = $derived(`grid-template-columns: repeat(${days.length}, minmax(0, 1fr));`);
</script>

<div class="allday-row" style={`padding-right: ${gutterPx}px;`}>
  <div class="allday-label">
    <span>all-day</span>
    {#if overflows && expanded}
      <button type="button" class="less" aria-expanded="true" onclick={() => (expanded = false)}>
        Less
      </button>
    {/if}
  </div>
  <div class="allday-scroll">
    <div class="allday-inner">
      <div class="allday-cols" style={columns} aria-hidden="true">
        {#each days as day (day)}
          <div class="col-line"></div>
        {/each}
      </div>
      <div class="allday-lines" style={columns}>
        {#each shown.visible as segment (segment.span.id)}
          <SpanBar {segment} />
        {/each}
        {#each shown.more as count, col}
          {#if count > 0}
            <button
              type="button"
              class="more tabular"
              style={`grid-column: ${col + 1}; grid-row: ${ALL_DAY_MAX_ROWS + 1};`}
              aria-expanded="false"
              aria-label={`Show ${count} more all-day events on ${days[col]}`}
              onclick={() => (expanded = true)}
            >
              +{count} more
            </button>
          {/if}
        {/each}
      </div>
    </div>
  </div>
</div>

<style>
  .allday-row {
    display: grid;
    grid-template-columns: 56px minmax(0, 1fr);
    border-bottom: 1px solid var(--border-subtle);
    flex-shrink: 0;
  }

  .allday-label {
    font-size: 10px;
    color: var(--text-muted);
    display: flex;
    flex-direction: column;
    align-items: flex-end;
    justify-content: center;
    gap: 4px;
    padding-right: 8px;
  }

  .less,
  .more {
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--text-secondary);
    font-weight: 600;
    cursor: pointer;
  }

  .less {
    font-size: 10px;
    padding: 2px 4px;
    color: var(--accent-text);
  }

  .less:hover,
  .more:hover {
    background: var(--surface-hover);
  }

  .allday-scroll {
    min-width: 0;
    max-height: 40vh;
    overflow-y: auto;
    /* A scrollbar here would push the columns out of line with the ones below. */
    scrollbar-width: none;
  }

  .allday-inner {
    position: relative;
  }

  .allday-cols {
    position: absolute;
    inset: 0;
    display: grid;
  }

  .col-line {
    border-left: 1px solid var(--border-subtle);
  }

  .allday-lines {
    position: relative;
    display: grid;
    grid-auto-rows: 18px;
    align-content: start;
    row-gap: 2px;
    padding: 3px 0;
    min-height: 24px;
  }

  .more {
    margin: 0 3px 0 4px;
    padding: 0 6px;
    min-width: 0;
    font-size: 11px;
    text-align: left;
    white-space: nowrap;
    overflow: hidden;
  }
</style>
