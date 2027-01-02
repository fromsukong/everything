<script lang="ts">
  import { saveStoredSpaceKey } from '$lib/config';
  import { formatBaht } from '$lib/money';

  interface Props {
    spaceId: string;
    budgetSatang: number;
    spentSatang: number;
    /** The Money page only has spaces for active projects. */
    linkToMoney: boolean;
  }

  let { spaceId, budgetSatang, spentSatang, linkToMoney }: Props = $props();

  const leftSatang = $derived(budgetSatang - spentSatang);
</script>

<section class="card" aria-label="Budget">
  <div class="head">
    <h3>Budget this month</h3>
    {#if linkToMoney}
      <!-- Money opens on the space stored last, so store this one before going there. -->
      <a href="/money" onclick={() => saveStoredSpaceKey(spaceId)}>Open in Money</a>
    {/if}
  </div>
  <p class="tabular">
    <strong>{formatBaht(spentSatang)}</strong> of {formatBaht(budgetSatang)} spent ·
    <span class={{ over: leftSatang < 0 }}>
      {leftSatang < 0 ? `${formatBaht(-leftSatang)} over` : `${formatBaht(leftSatang)} left`}
    </span>
  </p>
</section>

<style>
  .card {
    padding: 14px 18px;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
  }

  .head {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 10px;
  }

  h3 {
    margin: 0;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  a {
    font-size: 12px;
    color: var(--accent-text);
    white-space: nowrap;
  }

  p {
    margin: 6px 0 0;
    font-size: 13px;
  }

  strong {
    font-size: 18px;
    font-weight: 500;
  }

  .over {
    color: var(--danger);
  }
</style>
