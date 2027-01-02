<script lang="ts">
  import { untrack } from 'svelte';
  import { parseBahtToSatang, satangToBahtInput } from '$lib/money-actions';
  import MoneyDialog from './MoneyDialog.svelte';

  interface Props {
    spaceLabel: string;
    budgetSatang: number | null;
    saving: boolean;
    error: string | null;
    /** Zero removes the budget. */
    onSave: (amountSatang: number) => void;
    onClose: () => void;
  }

  let { spaceLabel, budgetSatang, saving, error, onSave, onClose }: Props = $props();

  let amount = $state(
    untrack(() => (budgetSatang === null ? '' : satangToBahtInput(budgetSatang))),
  );
  let invalid = $state(false);

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const satang = parseBahtToSatang(amount);
    invalid = satang === null;
    if (satang !== null) onSave(satang);
  }
</script>

<MoneyDialog title="Monthly budget" busy={saving} {onClose}>
  <form onsubmit={submit} novalidate>
    <label for="money-budget">Amount in baht for {spaceLabel}</label>
    <input
      id="money-budget"
      class="tabular"
      type="text"
      inputmode="decimal"
      autocomplete="off"
      placeholder="e.g. 25000"
      bind:value={amount}
      oninput={() => (invalid = false)}
      disabled={saving}
    />
    <p class="hint">The same amount applies to every month. Enter 0 to remove it.</p>

    {#if invalid}
      <p class="dialog-error" role="alert">
        Enter an amount in baht, with at most two decimal places.
      </p>
    {:else if error}
      <p class="dialog-error" role="alert">{error}</p>
    {/if}

    <div class="dialog-actions">
      {#if budgetSatang !== null}
        <button type="button" class="danger-btn" disabled={saving} onclick={() => onSave(0)}>
          Remove budget
        </button>
      {/if}
      <button type="button" class="outline-btn" disabled={saving} onclick={onClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : 'Save budget'}
      </button>
    </div>
  </form>
</MoneyDialog>

<style>
  form {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  label {
    font-size: 12px;
    font-weight: 500;
    color: var(--text-secondary);
    overflow-wrap: anywhere;
  }

  input {
    width: 100%;
    padding: 9px 11px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 18px;
  }

  .hint {
    margin: 0 0 6px;
    font-size: 12px;
    color: var(--text-muted);
  }
</style>
