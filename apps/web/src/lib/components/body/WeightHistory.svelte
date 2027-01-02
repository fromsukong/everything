<script lang="ts">
  import type { WeightRow } from '$lib/body';

  interface Props {
    rows: WeightRow[];
  }

  let { rows }: Props = $props();
</script>

<section class="body-card" aria-labelledby="body-weights">
  <h2 id="body-weights" class="body-card-title">Weight</h2>
  {#if rows.length === 0}
    <p class="body-empty">No weight entries yet.</p>
  {:else}
    <ul class="body-rows">
      {#each rows as row (row.id)}
        <li>
          <span class="day">{row.day}</span>
          <span class="tabular">{row.weight}</span>
          <span class="delta tabular">{row.delta}</span>
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .day {
    flex: 1;
    min-width: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .delta {
    width: 42px;
    flex-shrink: 0;
    font-size: 12px;
    color: var(--text-muted);
  }
</style>
