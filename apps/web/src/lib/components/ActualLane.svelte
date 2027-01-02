<script lang="ts">
  import type { ActualSpan } from '$lib/actual';
  import { formatTimeRange } from '$lib/bkk';
  import type { PopoverAnchor } from '$lib/types';

  interface Props {
    dateKey: string;
    spans: ActualSpan[];
    pxPerMin: number;
    onSelect: (span: ActualSpan, dateKey: string, anchor: PopoverAnchor) => void;
  }

  let { dateKey, spans, pxPerMin, onSelect }: Props = $props();

  function describe(span: ActualSpan): string {
    const likely = span.likely ? ' (likely)' : '';
    return `${span.label}${likely} · ${formatTimeRange(span.startMin, span.endMin)}`;
  }

  function select(e: MouseEvent & { currentTarget: HTMLButtonElement }, span: ActualSpan): void {
    // A keyboard activation has no pointer position.
    const rect = e.currentTarget.getBoundingClientRect();
    const anchor = e.detail === 0 ? { x: rect.left, y: rect.top } : { x: e.clientX, y: e.clientY };
    onSelect(span, dateKey, anchor);
  }
</script>

<div
  class="actual-lane"
  role="group"
  aria-label={`Actual, ${dateKey}`}
  onpointerdown={(e) => e.stopPropagation()}
>
  {#each spans as span (span.startIso)}
    <button
      type="button"
      class={['actual', `cat-${span.category}`, { likely: span.likely }]}
      style={`top: ${span.startMin * pxPerMin}px; height: ${Math.max(6, (span.endMin - span.startMin) * pxPerMin - 1)}px;`}
      title={describe(span)}
      aria-label={`Actual: ${describe(span)}`}
      onclick={(e) => select(e, span)}
    >
      {#if span.category !== 'unknown' && (span.endMin - span.startMin) * pxPerMin >= 12}
        <span class="label">{span.label}</span>
      {/if}
    </button>
  {/each}
</div>

<style>
  .actual-lane {
    position: absolute;
    top: 0;
    bottom: 0;
    right: 0;
    width: var(--lane-w);
    border-left: 1px solid var(--border-subtle);
    z-index: 2;
  }

  .actual {
    position: absolute;
    left: 2px;
    right: 2px;
    display: flex;
    align-items: flex-start;
    padding: 0 3px;
    border: none;
    border-left: 2px solid color-mix(in srgb, var(--tone) 65%, var(--surface));
    border-radius: 3px;
    background: color-mix(in srgb, var(--tone) 16%, var(--surface));
    color: var(--text-secondary);
    text-align: left;
    overflow: hidden;
    cursor: pointer;
  }

  .actual:hover {
    background: color-mix(in srgb, var(--tone) 28%, var(--surface));
  }

  .label {
    font-size: 10px;
    line-height: 12px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    min-width: 0;
  }

  .actual.likely {
    border: 1px dashed color-mix(in srgb, var(--tone) 70%, var(--surface));
    background: transparent;
    font-style: italic;
  }

  .cat-sleep { --tone: #5c6bc0; }
  .cat-social { --tone: #c2458a; }
  .cat-video { --tone: #d0503f; }
  .cat-chat { --tone: #3c9a5f; }
  .cat-work { --tone: #3b78c2; }
  .cat-browser { --tone: #1f97a6; }
  .cat-maps { --tone: #8d6e63; }
  .cat-other { --tone: #8a8f98; }
  .cat-computer { --tone: #607d8b; }
  .cat-travel { --tone: #d9822b; }
  .cat-planned { --tone: #7a86a8; }

  .actual.cat-unknown {
    border: none;
    background: repeating-linear-gradient(
      135deg,
      transparent 0 5px,
      color-mix(in srgb, var(--text-muted) 12%, transparent) 5px 6px
    );
  }
</style>
