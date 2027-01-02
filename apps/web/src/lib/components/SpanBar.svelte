<script lang="ts">
  import { type SpanSegment, spanTooltip } from '$lib/spans';

  interface Props {
    /** Placed in the parent grid by its columns and row. */
    segment: SpanSegment;
    /** When given, the bar is clickable and reports the column under the pointer. */
    onOpen?: (col: number) => void;
  }

  let { segment, onOpen }: Props = $props();

  const tooltip = $derived(spanTooltip(segment.span));
  const place = $derived(
    `grid-column: ${segment.startCol + 1} / ${segment.endCol + 2}; grid-row: ${segment.row + 1}; --ev-color: ${segment.span.color};`,
  );
  const classes = $derived([
    'span-bar',
    { before: segment.continuesBefore, after: segment.continuesAfter },
  ]);

  function open(e: MouseEvent & { currentTarget: HTMLButtonElement }): void {
    const rect = e.currentTarget.getBoundingClientRect();
    const width = segment.endCol - segment.startCol + 1;
    const offset = rect.width > 0 ? Math.floor(((e.clientX - rect.left) / rect.width) * width) : 0;
    onOpen?.(segment.startCol + Math.max(0, Math.min(width - 1, offset)));
  }
</script>

{#snippet content()}
  {#if segment.continuesBefore}<span class="cont" aria-hidden="true">‹</span>{/if}
  <span class="title">{segment.span.event.title}</span>
  {#if segment.continuesAfter}<span class="cont end" aria-hidden="true">›</span>{/if}
{/snippet}

{#if onOpen}
  <button type="button" tabindex="-1" class={classes} style={place} title={tooltip} onclick={open}>
    {@render content()}
  </button>
{:else}
  <div class={classes} style={place} title={tooltip}>{@render content()}</div>
{/if}

<style>
  .span-bar {
    display: flex;
    align-items: center;
    gap: 4px;
    height: 18px;
    min-width: 0;
    margin: 0 3px 0 4px;
    padding: 0 6px;
    border: 1.5px solid var(--ev-color);
    border-radius: var(--radius-sm);
    background: color-mix(in srgb, var(--ev-color) 16%, var(--surface));
    color: var(--text);
    font-size: 11px;
    font-weight: 500;
    line-height: 15px;
    text-align: left;
    white-space: nowrap;
    overflow: hidden;
    pointer-events: auto;
  }

  button.span-bar {
    cursor: pointer;
  }

  /* A side that carries on past the shown days is open and flush with the edge. */
  .span-bar.before {
    margin-left: 0;
    padding-left: 3px;
    border-left: none;
    border-top-left-radius: 0;
    border-bottom-left-radius: 0;
  }

  .span-bar.after {
    margin-right: 0;
    padding-right: 3px;
    border-right: none;
    border-top-right-radius: 0;
    border-bottom-right-radius: 0;
  }

  .title {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .cont {
    flex-shrink: 0;
    font-size: 15px;
    font-weight: 700;
    line-height: 13px;
    color: color-mix(in srgb, var(--ev-color) 70%, var(--text));
  }

  .cont.end {
    margin-left: auto;
  }
</style>
