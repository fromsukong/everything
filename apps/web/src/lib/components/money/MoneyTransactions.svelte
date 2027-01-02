<script lang="ts">
  import { type MoneyTx, formatBaht, formatTxDay, treatmentLabel } from '$lib/money';

  interface Props {
    transactions: MoneyTx[];
    /** Project titles to label rows with; empty outside the "All" space. */
    spaceNames: ReadonlyMap<string, string>;
    onSelect: (tx: MoneyTx) => void;
  }

  let { transactions, spaceNames, onSelect }: Props = $props();

  function detail(tx: MoneyTx): string {
    const parts = [formatTxDay(tx.occurredAt)];
    if (tx.note) parts.unshift(tx.note);
    const spaceName = spaceNames.get(tx.space);
    if (spaceName) parts.push(spaceName);
    if (tx.treatment === 'debt' || tx.treatment === 'not_spending') {
      parts.push(treatmentLabel(tx.treatment));
    }
    return parts.join(' · ');
  }
</script>

<section class="money-card" aria-labelledby="money-transactions">
  <h2 id="money-transactions" class="money-card-title">Transactions</h2>
  {#if transactions.length === 0}
    <p class="empty">No transactions for this month yet.</p>
  {:else}
    <ul>
      {#each transactions as tx (tx.id)}
        <li>
          <button type="button" class="row" onclick={() => onSelect(tx)}>
            <span class="text">
              <span class="name">{tx.name}</span>
              <span class="detail">
                {#if tx.provisional}<span class="estimated">Estimated</span> ·{/if}
                {detail(tx)}
              </span>
            </span>
            <span
              class={[
                'amount',
                'tabular',
                {
                  income: tx.treatment === 'income',
                  muted: tx.treatment === 'debt' || tx.treatment === 'not_spending',
                },
              ]}
            >
              {formatBaht(tx.amountSatang, true)}
            </span>
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  ul {
    list-style: none;
    margin: 0;
    padding: 0 0 6px;
  }

  li + li {
    border-top: 1px solid var(--border-subtle);
  }

  .row {
    width: 100%;
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 9px 18px;
    border: none;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }

  .row:hover {
    background: var(--surface-hover);
  }

  .row:focus-visible {
    outline-offset: -2px;
  }

  .text {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .name,
  .detail {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .name {
    font-size: 14px;
  }

  .detail {
    font-size: 12px;
    color: var(--text-muted);
  }

  .estimated {
    color: var(--warn);
  }

  .amount {
    font-size: 14px;
    white-space: nowrap;
  }

  .amount.income {
    color: var(--area-text);
  }

  .amount.muted {
    color: var(--text-muted);
  }

  .empty {
    margin: 0;
    padding: 6px 18px 18px;
    font-size: 13px;
    color: var(--text-muted);
  }
</style>
