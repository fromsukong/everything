<script lang="ts">
  import { type MoneyMonth, formatBaht } from '$lib/money';

  interface Props {
    data: MoneyMonth;
  }

  let { data }: Props = $props();

  const MAX_PAYEES = 8;
  const payees = $derived(data.payees.slice(0, MAX_PAYEES));
</script>

{#if payees.length > 0}
  <section class="money-card" aria-labelledby="money-where">
    <h2 id="money-where" class="money-card-title">Where it went</h2>
    <ul>
      {#each payees as payee (payee.name)}
        <li>
          <span class="name" title={payee.name}>{payee.name}</span>
          {#if payee.count > 1}
            <span class="count">{payee.count}×</span>
          {/if}
          <span class="tabular">{formatBaht(payee.spentSatang)}</span>
        </li>
      {/each}
    </ul>
  </section>
{/if}

{#if data.debtPaidSatang > 0 || data.ownTransferSatang > 0}
  <section class="money-card" aria-labelledby="money-not-spending">
    <h2 id="money-not-spending" class="money-card-title">Not spending</h2>
    <ul>
      {#if data.debtPaidSatang > 0}
        <li>
          <span class="name muted">Card paid off</span>
          <span class="tabular">{formatBaht(data.debtPaidSatang)}</span>
        </li>
      {/if}
      {#if data.ownTransferSatang > 0}
        <li>
          <span class="name muted">Moved between own accounts</span>
          <span class="tabular">{formatBaht(data.ownTransferSatang)}</span>
        </li>
      {/if}
    </ul>
  </section>
{/if}

<style>
  ul {
    list-style: none;
    margin: 0;
    padding: 0 0 6px;
  }

  li {
    display: flex;
    align-items: baseline;
    gap: 10px;
    padding: 8px 18px;
    font-size: 13px;
  }

  .name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .muted,
  .count {
    color: var(--text-muted);
  }
</style>
