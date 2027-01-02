<script lang="ts">
  import type { SleepRow } from '$lib/body';

  interface Props {
    rows: SleepRow[];
  }

  let { rows }: Props = $props();
</script>

<section class="body-card" aria-labelledby="body-nights">
  <h2 id="body-nights" class="body-card-title">Last 14 nights</h2>
  {#if rows.length === 0}
    <p class="body-empty">No sleep entries yet.</p>
  {:else}
    <ul class="body-rows">
      {#each rows as row}
        <li>
          <span class="date tabular">{row.date}</span>
          <span class="sleep tabular">
            <span>{row.duration}</span>
            {#if row.nap}<span class="nap">{row.nap}</span>{/if}
            {#if row.estimated}<span class="estimated">estimated from phone</span>{/if}
          </span>
          <span class="track" aria-hidden="true">
            <span
              class={['bar', { short: !row.reachedTarget }]}
              style:width={`${row.fraction * 100}%`}
            ></span>
          </span>
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .date {
    width: 96px;
    flex-shrink: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .sleep {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .nap,
  .estimated {
    font-size: 12px;
    color: var(--text-muted);
  }

  .track {
    width: 120px;
    height: 6px;
    flex-shrink: 0;
    border-radius: 999px;
    background: var(--border-subtle);
    overflow: hidden;
  }

  .bar {
    display: block;
    height: 100%;
    border-radius: 999px;
    background: var(--accent);
  }

  .bar.short {
    opacity: 0.55;
  }
</style>
