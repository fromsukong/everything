<script lang="ts">
  import { formatBaht, type MoneyTx } from '$lib/money';
  import { parseBahtToSatang, satangToBahtInput } from '$lib/money-actions';
  import {
    type Contact,
    type OweKind,
    defaultRepaymentSatang,
    splitShareSatang,
  } from '$lib/money-owe';

  export interface OweDraft {
    id: string;
    contactId: string;
    kind: OweKind;
    amountText: string;
    isNew: boolean;
  }

  interface Props {
    tx: MoneyTx;
    contacts: Contact[];
    drafts: OweDraft[];
    disabled: boolean;
    onChange: (next: OweDraft[]) => void;
    onQuickAddContact: (name: string) => Promise<Contact | null>;
  }

  let { tx, contacts, drafts, disabled, onChange, onQuickAddContact }: Props = $props();

  let addingContact = $state(false);
  let newContactName = $state('');
  let addingBusy = $state(false);
  let addError = $state<string | null>(null);

  const isOutgoing = $derived(tx.amountSatang < 0);
  const absAmount = $derived(Math.abs(tx.amountSatang));
  const hasRepaymentOnOut = $derived(isOutgoing && drafts.some((d) => d.kind === 'i_paid'));
  const shareDrafts = $derived(drafts.filter((d) => d.kind === 'they_owe'));
  const repayDraft = $derived(drafts.find((d) => d.kind === 'they_paid') ?? null);

  const parsedSharesTotal = $derived.by(() => {
    let total = 0;
    for (const d of shareDrafts) {
      const s = parseBahtToSatang(d.amountText);
      if (s !== null && s > 0) total += s;
    }
    return total;
  });
  const myPartSatang = $derived(absAmount - parsedSharesTotal);
  const sharesOverflow = $derived(parsedSharesTotal > absAmount);

  const repaySatang = $derived(repayDraft ? (parseBahtToSatang(repayDraft.amountText) ?? 0) : 0);
  const remainingIncome = $derived(absAmount - repaySatang);

  function addShareRow(): void {
    const firstId = contacts[0]?.id ?? '';
    const next: OweDraft = {
      id: crypto.randomUUID(),
      contactId: firstId,
      kind: 'they_owe',
      amountText: '',
      isNew: true,
    };
    onChange([...drafts, next]);
  }

  function updateDraft(id: string, patch: Partial<OweDraft>): void {
    onChange(drafts.map((d) => (d.id === id ? { ...d, ...patch } : d)));
  }

  function removeDraft(id: string): void {
    onChange(drafts.filter((d) => d.id !== id));
  }

  function setQuickFraction(id: string, divisor: 2 | 3): void {
    const satang = splitShareSatang(absAmount, divisor);
    updateDraft(id, { amountText: satangToBahtInput(satang) });
  }

  function selectRepayContact(contactId: string): void {
    if (!contactId) {
      onChange(drafts.filter((d) => d.kind !== 'they_paid'));
      return;
    }
    const contact = contacts.find((c) => c.id === contactId);
    const defaultAmt = defaultRepaymentSatang(absAmount, contact?.balanceSatang ?? 0);
    if (repayDraft) {
      updateDraft(repayDraft.id, {
        contactId,
        amountText: satangToBahtInput(defaultAmt),
      });
    } else {
      onChange([
        ...drafts.filter((d) => d.kind !== 'they_paid'),
        {
          id: crypto.randomUUID(),
          contactId,
          kind: 'they_paid',
          amountText: satangToBahtInput(defaultAmt),
          isNew: true,
        },
      ]);
    }
  }

  async function createContact(): Promise<void> {
    const trimmed = newContactName.trim();
    if (!trimmed) return;
    addingBusy = true;
    addError = null;
    try {
      const created = await onQuickAddContact(trimmed);
      if (!created) {
        addError = 'Could not add contact.';
        return;
      }
      newContactName = '';
      addingContact = false;
      if (isOutgoing && !hasRepaymentOnOut) {
        const unfilled = drafts.find((d) => d.kind === 'they_owe' && !d.contactId);
        if (unfilled) {
          updateDraft(unfilled.id, { contactId: created.id });
        } else {
          onChange([
            ...drafts,
            {
              id: crypto.randomUUID(),
              contactId: created.id,
              kind: 'they_owe',
              amountText: '',
              isNew: true,
            },
          ]);
        }
      } else if (!isOutgoing) {
        selectRepayContact(created.id);
      }
    } finally {
      addingBusy = false;
    }
  }

  function contactOptionLabel(c: Contact): string {
    if (c.balanceSatang > 0) return `${c.name} (owes ${formatBaht(c.balanceSatang)})`;
    if (c.balanceSatang < 0) return `${c.name} (you owe ${formatBaht(Math.abs(c.balanceSatang))})`;
    return c.name;
  }
</script>

<fieldset {disabled} class="owes-section">
  <div class="section-head">
    <legend>{isOutgoing ? 'Split' : 'Paid back by'}</legend>
    {#if !addingContact}
      <button type="button" class="link-btn" onclick={() => (addingContact = true)}>
        + New contact
      </button>
    {/if}
  </div>

  {#if addingContact}
    <div class="quick-add">
      <input
        type="text"
        placeholder="Contact name"
        bind:value={newContactName}
        disabled={disabled || addingBusy}
        onkeydown={(e) => {
          if (e.key === 'Enter') {
            e.preventDefault();
            void createContact();
          }
        }}
      />
      <button
        type="button"
        class="chip-btn"
        disabled={disabled || addingBusy || !newContactName.trim()}
        onclick={() => void createContact()}
      >
        Add
      </button>
      <button
        type="button"
        class="chip-btn subtle"
        disabled={addingBusy}
        onclick={() => {
          addingContact = false;
          addError = null;
        }}
      >
        Cancel
      </button>
    </div>
    {#if addError}
      <p class="hint danger">{addError}</p>
    {/if}
  {/if}

  {#if isOutgoing}
    {#if hasRepaymentOnOut}
      <div class="rows">
        {#each drafts.filter((d) => d.kind === 'i_paid') as row (row.id)}
          <div class="existing-row">
            <span>
              I paid back {contacts.find((c) => c.id === row.contactId)?.name ?? 'contact'}
              <strong class="tabular">฿{row.amountText}</strong>
            </span>
            <button type="button" class="rm-btn" onclick={() => removeDraft(row.id)}>Remove</button>
          </div>
        {/each}
      </div>
      <p class="hint">Remove the repayment above to split this transaction instead.</p>
    {:else}
      {#if shareDrafts.length > 0}
        <div class="rows">
          {#each shareDrafts as row (row.id)}
            <div class="share-row">
              <select
                aria-label="Contact"
                value={row.contactId}
                onchange={(e) => updateDraft(row.id, { contactId: e.currentTarget.value })}
              >
                <option value="">Pick contact…</option>
                {#each contacts as c (c.id)}
                  <option value={c.id}>{c.name}</option>
                {/each}
              </select>
              <input
                type="text"
                inputmode="decimal"
                placeholder="฿0"
                class="amt-input tabular"
                aria-label="Share amount in baht"
                value={row.amountText}
                oninput={(e) => updateDraft(row.id, { amountText: e.currentTarget.value })}
              />
              <button
                type="button"
                class="chip-btn"
                onclick={() => setQuickFraction(row.id, 2)}
              >
                Half
              </button>
              <button
                type="button"
                class="chip-btn"
                onclick={() => setQuickFraction(row.id, 3)}
              >
                Third
              </button>
              <button
                type="button"
                class="icon-rm"
                aria-label="Remove split"
                onclick={() => removeDraft(row.id)}
              >
                ×
              </button>
            </div>
          {/each}
        </div>
        <p class={['summary', 'tabular', { danger: sharesOverflow }]}>
          {#if sharesOverflow}
            Shares exceed {formatBaht(absAmount)}
          {:else}
            Your part {formatBaht(myPartSatang)}
          {/if}
        </p>
      {/if}

      <button type="button" class="add-row-btn" onclick={addShareRow}>
        + Add person
      </button>
      {#if contacts.length === 0 && !addingContact}
        <p class="hint">Add a contact first to split this expense.</p>
      {/if}
    {/if}
  {:else}
    <div class="repay-row">
      <select
        aria-label="Paid back by"
        value={repayDraft?.contactId ?? ''}
        onchange={(e) => selectRepayContact(e.currentTarget.value)}
      >
        <option value="">No one (income)</option>
        {#each contacts as c (c.id)}
          <option value={c.id}>{contactOptionLabel(c)}</option>
        {/each}
      </select>
      {#if repayDraft}
        <input
          type="text"
          inputmode="decimal"
          placeholder="฿0"
          class="amt-input tabular"
          aria-label="Repayment amount in baht"
          value={repayDraft.amountText}
          oninput={(e) => updateDraft(repayDraft.id, { amountText: e.currentTarget.value })}
        />
      {/if}
    </div>
    {#if repayDraft}
      <p class={['summary', 'tabular', { danger: remainingIncome < 0 }]}>
        {#if remainingIncome < 0}
          Repayment exceeds {formatBaht(absAmount)}
        {:else if remainingIncome === 0}
          All repayment (฿0 income)
        {:else}
          Your income {formatBaht(remainingIncome)}
        {/if}
      </p>
    {/if}
  {/if}
</fieldset>

<style>
  .owes-section {
    border: none;
    border-top: 1px solid var(--border-subtle);
    margin: 0;
    padding: 12px 0 0;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  legend {
    padding: 0;
    font-size: 12px;
    font-weight: 500;
    color: var(--text-muted);
  }

  .link-btn {
    border: none;
    background: transparent;
    color: var(--accent-text);
    font-size: 12px;
    font-weight: 500;
    padding: 0;
    cursor: pointer;
  }

  .link-btn:hover {
    text-decoration: underline;
  }

  .quick-add {
    display: flex;
    gap: 6px;
    align-items: center;
  }

  .quick-add input {
    flex: 1;
    min-width: 0;
  }

  .rows {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .share-row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) 82px auto auto auto;
    gap: 5px;
    align-items: center;
  }

  .repay-row {
    display: flex;
    gap: 6px;
    align-items: center;
  }

  .repay-row select {
    flex: 1;
    min-width: 0;
  }

  .amt-input {
    width: 82px;
    text-align: right;
  }

  input[type='text'],
  select {
    height: 32px;
    padding: 0 8px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface);
    color: var(--text);
    font-size: 13px;
    min-width: 0;
  }

  .chip-btn,
  .add-row-btn,
  .rm-btn {
    height: 30px;
    padding: 0 9px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface);
    color: var(--text);
    font-size: 12px;
    cursor: pointer;
    white-space: nowrap;
  }

  .chip-btn:hover:not(:disabled),
  .add-row-btn:hover:not(:disabled),
  .rm-btn:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .chip-btn.subtle {
    color: var(--text-muted);
  }

  .add-row-btn {
    align-self: flex-start;
  }

  .icon-rm {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 18px;
    line-height: 1;
    padding: 0 4px;
    border-radius: 6px;
    cursor: pointer;
  }

  .icon-rm:hover {
    background: var(--surface-hover);
    color: var(--danger);
  }

  .existing-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 6px 10px;
    border-radius: var(--radius-md);
    background: var(--surface-hover);
    font-size: 13px;
  }

  .summary {
    margin: 0;
    font-size: 13px;
    font-weight: 500;
    color: var(--text);
  }

  .hint {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .danger {
    color: var(--danger);
  }
</style>
