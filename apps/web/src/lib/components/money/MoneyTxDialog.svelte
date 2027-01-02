<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { untrack } from 'svelte';
  import { formatIsoDateKey } from '$lib/bkk';
  import {
    type MoneyTreatment,
    type MoneyTx,
    formatBaht,
    treatmentLabel,
  } from '$lib/money';
  import { type MoneyTxChoice, isGenericPayee, parseBahtToSatang, satangToBahtInput } from '$lib/money-actions';
  import { type Contact, type PutOweBody, formatTxDayTime } from '$lib/money-owe';
  import MoneyDialog from './MoneyDialog.svelte';
  import MoneyTxOwes, { type OweDraft } from './MoneyTxOwes.svelte';

  export interface TxOweChanges {
    upserts: Array<{ id: string; body: PutOweBody }>;
    deletes: string[];
  }

  interface Props {
    tx: MoneyTx;
    projects: ParaItem[];
    contacts: Contact[];
    saving: boolean;
    error: string | null;
    onSave: (choice: MoneyTxChoice, oweChanges: TxOweChanges) => void;
    onQuickAddContact: (name: string) => Promise<Contact | null>;
    onClose: () => void;
  }

  let { tx, projects, contacts, saving, error, onSave, onQuickAddContact, onClose }: Props =
    $props();

  // The parent keys this component by transaction id, so initial values are enough.
  let space = $state(untrack(() => tx.space));
  let treatment = $state<MoneyTreatment>(untrack(() => tx.treatment));
  let alwaysForPayee = $state(false);
  let localError = $state<string | null>(null);
  let oweDrafts = $state<OweDraft[]>(
    untrack(() =>
      tx.owes.map((o) => ({
        id: o.id,
        contactId: o.contactId,
        kind: o.kind,
        amountText: satangToBahtInput(o.amountSatang),
        isNew: false,
      })),
    ),
  );

  const treatments = $derived<MoneyTreatment[]>(
    tx.treatment === 'income'
      ? ['income', 'spend', 'debt', 'not_spending']
      : ['spend', 'debt', 'not_spending'],
  );

  function buildOweChanges(): TxOweChanges | null {
    const absAmount = Math.abs(tx.amountSatang);
    const occurredOn = formatIsoDateKey(tx.occurredAt);
    const keptIds = new Set(oweDrafts.map((d) => d.id));
    const deletes = tx.owes.filter((o) => !keptIds.has(o.id)).map((o) => o.id);
    const upserts: Array<{ id: string; body: PutOweBody }> = [];
    let total = 0;

    for (const draft of oweDrafts) {
      if (!draft.contactId) {
        localError = 'Pick a contact for each split row, or remove it.';
        return null;
      }
      const satang = parseBahtToSatang(draft.amountText);
      if (satang === null || satang <= 0) {
        localError = 'Enter an amount greater than ฿0 for each split row.';
        return null;
      }
      total += satang;
      const orig = tx.owes.find((o) => o.id === draft.id);
      if (
        !orig ||
        orig.contactId !== draft.contactId ||
        orig.kind !== draft.kind ||
        orig.amountSatang !== satang
      ) {
        upserts.push({
          id: draft.id,
          body: {
            contactId: draft.contactId,
            kind: draft.kind,
            amountSatang: satang,
            txId: tx.id,
            occurredOn,
          },
        });
      }
    }
    if (total > absAmount) {
      localError = `Split or repayment cannot exceed ${formatBaht(absAmount)}.`;
      return null;
    }
    return { upserts, deletes };
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    localError = null;
    const oweChanges = buildOweChanges();
    if (!oweChanges) return;
    onSave({ space, treatment, alwaysForPayee }, oweChanges);
  }
</script>

<MoneyDialog title={tx.name} busy={saving} {onClose}>
  <div class="facts">
    <span class="amount tabular">{formatBaht(tx.amountSatang, true)}</span>
    <span>{formatTxDayTime(tx.occurredAt)}</span>
    {#if tx.provisional}
      <span class="estimated">Estimated from alert</span>
    {/if}
    {#if tx.note}
      <span class="note">{tx.note}</span>
    {/if}
  </div>

  <form onsubmit={submit}>
    <fieldset disabled={saving}>
      <legend>Space</legend>
      <div class="chips">
        <label class={['chip', { selected: space === 'personal' }]}>
          <input type="radio" name="money-space" value="personal" bind:group={space} />
          Personal
        </label>
        {#each projects as project (project.id)}
          <label class={['chip', { selected: space === project.id }]}>
            <input type="radio" name="money-space" value={project.id} bind:group={space} />
            {project.title}
          </label>
        {/each}
      </div>
    </fieldset>

    <fieldset disabled={saving}>
      <legend>Treatment</legend>
      <div class="options">
        {#each treatments as value (value)}
          <label class={['option', { selected: treatment === value }]}>
            <input type="radio" name="money-treatment" {value} bind:group={treatment} />
            {treatmentLabel(value)}
          </label>
        {/each}
      </div>
    </fieldset>

    {#if !isGenericPayee(tx.name)}
      <label class="always">
        <input type="checkbox" bind:checked={alwaysForPayee} disabled={saving} />
        <span>
          <strong>Always for this payee</strong>
          <small>Also use this for other transactions from {tx.name}</small>
        </span>
      </label>
    {/if}

    <MoneyTxOwes
      {tx}
      {contacts}
      drafts={oweDrafts}
      disabled={saving}
      onChange={(next) => {
        oweDrafts = next;
        localError = null;
      }}
      {onQuickAddContact}
    />

    {#if localError || error}
      <p class="dialog-error" role="alert">{localError ?? error}</p>
    {/if}

    <div class="dialog-actions">
      <button type="button" class="outline-btn" disabled={saving} onclick={onClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  </form>
</MoneyDialog>

<style>
  .facts {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: 4px 10px;
    font-size: 13px;
    color: var(--text-muted);
  }

  .amount {
    font-size: 20px;
    color: var(--text);
  }

  .estimated {
    color: var(--warn);
  }

  .note {
    width: 100%;
    overflow-wrap: anywhere;
  }

  form {
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  fieldset {
    border: none;
    margin: 0;
    padding: 0;
    min-width: 0;
  }

  legend {
    padding: 0;
    margin-bottom: 6px;
    font-size: 12px;
    font-weight: 500;
    color: var(--text-muted);
  }

  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }

  .options {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .chip,
  .option {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    border: 1px solid var(--border);
    font-size: 13px;
    cursor: pointer;
  }

  .chip {
    padding: 5px 12px 5px 10px;
    border-radius: 999px;
    max-width: 100%;
  }

  .option {
    padding: 8px 12px;
    border-radius: 10px;
  }

  .chip.selected,
  .option.selected {
    border-color: var(--accent);
    background: var(--accent-soft);
    color: var(--accent-text);
    font-weight: 500;
  }

  input[type='radio'],
  input[type='checkbox'] {
    margin: 0;
    accent-color: var(--accent);
  }

  .always {
    display: flex;
    align-items: flex-start;
    gap: 9px;
    cursor: pointer;
  }

  .always input {
    margin-top: 3px;
  }

  .always span {
    display: flex;
    flex-direction: column;
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .always strong {
    font-size: 13px;
    font-weight: 500;
  }

  .always small {
    font-size: 12px;
    color: var(--text-muted);
  }
</style>
