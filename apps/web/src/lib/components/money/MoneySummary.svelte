<script lang="ts">
  import {
    type MoneyHistoryPoint,
    type MoneyMonth,
    formatBaht,
    formatDayMonth,
    formatMonthKeyShort,
    formatMonthKeyTitle,
    historyBarFraction,
  } from '$lib/money';

  interface Props {
    data: MoneyMonth;
    /** "All" has no budget of its own, so it cannot be edited there. */
    canEditBudget: boolean;
    onEditBudget: () => void;
    onSelectMonth: (monthKey: string) => void;
  }

  let { data, canEditBudget, onEditBudget, onSelectMonth }: Props = $props();

  const maxSpent = $derived(Math.max(0, ...data.history.map((point) => point.spentSatang)));
  const over = $derived(data.leftSatang !== null && data.leftSatang < 0);

  function barLabel(point: MoneyHistoryPoint): string {
    return `${formatMonthKeyTitle(point.month)}: ${formatBaht(point.spentSatang)} spent`;
  }
</script>

<section class="money-card" aria-label="Month summary">
  <div class="hero">
    {#if data.budgetSatang !== null && data.leftSatang !== null}
      <p class={['headline', 'tabular', { over }]}>
        {formatBaht(Math.abs(data.leftSatang))}
        <span>{over ? 'over' : 'left'}</span>
      </p>
      <p class="sub tabular">
        {formatBaht(data.spentSatang)} spent of {formatBaht(data.budgetSatang)}
      </p>
    {:else}
      <p class="headline tabular">{formatBaht(data.spentSatang)} <span>spent</span></p>
    {/if}

    {#if canEditBudget}
      <button type="button" class="budget-btn" onclick={onEditBudget}>
        {data.budgetSatang === null ? 'Set a budget' : 'Edit budget'}
      </button>
    {/if}

    {#if data.provisionalSatang > 0}
      <p class="estimated tabular">
        includes {formatBaht(data.provisionalSatang)} estimated from alerts
      </p>
    {/if}
    {#if data.statementThrough}
      <p class="sub">Statement to {formatDayMonth(data.statementThrough)}</p>
    {/if}
  </div>

  {#if data.history.length > 0}
    <div class="bars" role="group" aria-label="Spending over six months">
      {#each data.history as point (point.month)}
        <button
          type="button"
          class={['bar-col', { selected: point.month === data.month }]}
          aria-label={barLabel(point)}
          aria-current={point.month === data.month ? 'true' : undefined}
          title={barLabel(point)}
          onclick={() => onSelectMonth(point.month)}
        >
          <span class="track">
            <span
              class="bar"
              style:height={`${historyBarFraction(point.spentSatang, maxSpent) * 100}%`}
            ></span>
          </span>
          <span class="month">{formatMonthKeyShort(point.month)}</span>
        </button>
      {/each}
    </div>
  {/if}
</section>

<style>
  .hero {
    padding: 18px 18px 12px;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 4px;
  }

  p {
    margin: 0;
  }

  .headline {
    font-family: var(--font-display);
    font-variant-numeric: lining-nums tabular-nums;
    font-size: 34px;
    line-height: 1.15;
    letter-spacing: -0.02em;
    overflow-wrap: anywhere;
  }

  .headline span {
    font-family: var(--font-sans);
    font-size: 18px;
    letter-spacing: 0;
    color: var(--text-muted);
  }

  .headline.over,
  .headline.over span {
    color: var(--danger);
  }

  .sub {
    font-size: 13px;
    color: var(--text-muted);
  }

  .estimated {
    font-size: 12px;
    color: var(--warn);
  }

  .budget-btn {
    margin: 2px 0;
    padding: 0;
    border: none;
    background: transparent;
    color: var(--accent-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .budget-btn:hover {
    text-decoration: underline;
  }

  .bars {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
    gap: 6px;
    padding: 6px 12px 10px;
    border-top: 1px solid var(--border-subtle);
  }

  .bar-col {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 5px;
    padding: 6px 0 4px;
    border: none;
    border-radius: var(--radius-md);
    background: transparent;
    cursor: pointer;
  }

  .bar-col:hover {
    background: var(--surface-hover);
  }

  .track {
    width: 100%;
    height: 72px;
    display: flex;
    align-items: flex-end;
    justify-content: center;
  }

  .bar {
    width: 62%;
    border-radius: var(--radius-sm) var(--radius-sm) 0 0;
    background: var(--border);
  }

  .month {
    font-size: 12px;
    color: var(--text-muted);
  }

  .selected .bar {
    background: var(--accent);
  }

  .selected .month {
    color: var(--text);
    font-weight: 600;
  }
</style>
