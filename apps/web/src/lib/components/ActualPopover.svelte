<script lang="ts">
  import { ACTUAL_CATEGORY_NAMES, type ActualSpan } from '$lib/actual';
  import { formatShortDateLabel, formatTimeRange } from '$lib/bkk';
  import type { PopoverAnchor } from '$lib/types';

  interface Props {
    span: ActualSpan;
    dateKey: string;
    anchor: PopoverAnchor;
    onClose: () => void;
  }

  let { span, dateKey, anchor, onClose }: Props = $props();

  const WIDTH = 260;
  let closeButton = $state<HTMLButtonElement | null>(null);

  const position = $derived.by(() => {
    const vw = typeof window !== 'undefined' ? window.innerWidth : 1280;
    const vh = typeof window !== 'undefined' ? window.innerHeight : 800;
    const left = anchor.x + 12 + WIDTH > vw - 12 ? anchor.x - WIDTH - 12 : anchor.x + 12;
    const top = Math.max(66, Math.min(vh - 220, anchor.y - 24));
    return `left: ${Math.round(Math.max(12, left))}px; top: ${Math.round(top)}px;`;
  });

  $effect(() => {
    closeButton?.focus();
  });
</script>

<div
  class="backdrop"
  role="presentation"
  onclick={(e) => {
    if (e.target === e.currentTarget) onClose();
  }}
>
  <div class="card" style={position} role="dialog" aria-modal="true" aria-label="Actual activity">
    <div class="head">
      <h2>{span.label}</h2>
      <button type="button" aria-label="Close" bind:this={closeButton} onclick={onClose}>×</button>
    </div>
    <p class="when tabular">
      {formatShortDateLabel(dateKey)} · {formatTimeRange(span.startMin, span.endMin)}
    </p>
    <p class="kind">{ACTUAL_CATEGORY_NAMES[span.category]}</p>
    {#if span.likely}
      <p class="likely">Likely: taken from your plan, with the phone idle.</p>
    {/if}
    {#if span.evidence.length > 0}
      <ul>
        {#each span.evidence as line, i (i)}
          <li>{line}</li>
        {/each}
      </ul>
    {:else}
      <p class="none">Nothing recorded for this time.</p>
    {/if}
  </div>
</div>

<style>
  .backdrop {
    position: fixed;
    inset: 0;
    z-index: 60;
  }

  .card {
    position: fixed;
    width: 260px;
    padding: 12px 14px;
    border-radius: 12px;
    border: 1px solid var(--border-subtle);
    background: var(--surface);
    box-shadow: var(--shadow-popover);
    font-size: 13px;
  }

  .head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 8px;
  }

  h2 {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
    overflow-wrap: anywhere;
  }

  .head button {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 18px;
    line-height: 1;
    cursor: pointer;
  }

  p {
    margin: 4px 0 0;
  }

  .when,
  .kind,
  .none,
  .likely {
    color: var(--text-muted);
    font-size: 12px;
  }

  ul {
    margin: 8px 0 0;
    padding-left: 18px;
    overflow-wrap: anywhere;
  }
</style>
