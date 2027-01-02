<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { untrack } from 'svelte';
  import { nowBkkDateKey } from '$lib/bkk';
  import { parseBahtToSatang, satangToBahtInput } from '$lib/money-actions';
  import type { Contact, OweKind } from '$lib/money-owe';
  import DatePicker from '../DatePicker.svelte';
  import MoneyDialog from './MoneyDialog.svelte';

  export type OweDialogMode =
    | { kind: 'contact'; contact: Contact | null }
    | { kind: 'cash'; contactId: string | null }
    | { kind: 'i_owe'; contactId: string | null };

  interface Props {
    mode: OweDialogMode;
    contacts: Contact[];
    projects: ParaItem[];
    saving: boolean;
    error: string | null;
    onSaveContact: (id: string, name: string, note: string | null) => void;
    onDeleteContact: (id: string) => void;
    onSaveOwe: (body: {
      contactId: string;
      kind: OweKind;
      amountSatang: number;
      occurredOn: string;
      note: string | null;
      space: string | null;
    }) => void;
    onClose: () => void;
  }

  let {
    mode,
    contacts,
    projects,
    saving,
    error,
    onSaveContact,
    onDeleteContact,
    onSaveOwe,
    onClose,
  }: Props = $props();

  let name = $state(untrack(() => (mode.kind === 'contact' ? (mode.contact?.name ?? '') : '')));
  let note = $state(untrack(() => (mode.kind === 'contact' ? (mode.contact?.note ?? '') : '')));
  let contactId = $state(
    untrack(() =>
      mode.kind === 'contact' ? '' : (mode.contactId ?? contacts[0]?.id ?? ''),
    ),
  );
  let cashDirection = $state<'they_paid' | 'i_paid'>(
    untrack(() => {
      if (mode.kind !== 'cash') return 'they_paid';
      const target = contacts.find((c) => c.id === (mode.contactId ?? contacts[0]?.id));
      return target && target.balanceSatang < 0 ? 'i_paid' : 'they_paid';
    }),
  );
  let amountText = $state(
    untrack(() => {
      if (mode.kind !== 'cash') return '';
      const target = contacts.find((c) => c.id === (mode.contactId ?? contacts[0]?.id));
      return target && target.balanceSatang !== 0
        ? satangToBahtInput(Math.abs(target.balanceSatang))
        : '';
    }),
  );
  let occurredOn = $state(untrack(() => nowBkkDateKey()));
  let space = $state('personal');
  let localError = $state<string | null>(null);

  const title = $derived(
    mode.kind === 'contact'
      ? mode.contact
        ? 'Edit contact'
        : 'Add contact'
      : mode.kind === 'cash'
        ? 'Record cash payment'
        : 'They paid for me',
  );

  const canDeleteContact = $derived(
    mode.kind === 'contact' && mode.contact !== null && mode.contact.balanceSatang === 0,
  );

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    localError = null;
    if (mode.kind === 'contact') {
      const trimmed = name.trim();
      if (!trimmed) {
        localError = 'Enter a contact name.';
        return;
      }
      onSaveContact(mode.contact?.id ?? crypto.randomUUID(), trimmed, note.trim() || null);
      return;
    }
    if (!contactId) {
      localError = 'Pick a contact first.';
      return;
    }
    const satang = parseBahtToSatang(amountText);
    if (satang === null || satang <= 0) {
      localError = 'Enter an amount greater than ฿0.';
      return;
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(occurredOn)) {
      localError = 'Enter a valid date (YYYY-MM-DD).';
      return;
    }
    onSaveOwe({
      contactId,
      kind: mode.kind === 'cash' ? cashDirection : 'i_owe',
      amountSatang: satang,
      occurredOn,
      note: note.trim() || null,
      space: mode.kind === 'i_owe' ? space : null,
    });
  }
</script>

<MoneyDialog {title} busy={saving} {onClose}>
  <form onsubmit={submit}>
    {#if mode.kind === 'contact'}
      <label class="field">
        <span>Name</span>
        <input type="text" bind:value={name} disabled={saving} maxlength="120" required />
      </label>
      <label class="field">
        <span>Note (optional)</span>
        <input type="text" bind:value={note} disabled={saving} maxlength="500" />
      </label>
    {:else}
      <label class="field">
        <span>Contact</span>
        <select bind:value={contactId} disabled={saving} required>
          {#if contacts.length === 0}
            <option value="">No contacts yet</option>
          {/if}
          {#each contacts as c (c.id)}
            <option value={c.id}>{c.name}</option>
          {/each}
        </select>
      </label>

      {#if mode.kind === 'cash'}
        <fieldset disabled={saving}>
          <legend>Direction</legend>
          <div class="chips">
            <label class={['chip', { selected: cashDirection === 'they_paid' }]}>
              <input
                type="radio"
                name="cash-direction"
                value="they_paid"
                bind:group={cashDirection}
              />
              They paid me
            </label>
            <label class={['chip', { selected: cashDirection === 'i_paid' }]}>
              <input
                type="radio"
                name="cash-direction"
                value="i_paid"
                bind:group={cashDirection}
              />
              I paid them
            </label>
          </div>
        </fieldset>
      {/if}

      <div class="two-col">
        <label class="field">
          <span>Amount (฿)</span>
          <input
            type="text"
            inputmode="decimal"
            placeholder="0.00"
            class="tabular"
            bind:value={amountText}
            disabled={saving}
            required
          />
        </label>
        <div class="field">
          <label for="owe-date">Date</label>
          <DatePicker
            id="owe-date"
            bind:value={occurredOn}
            disabled={saving}
            required
            ariaLabel="Date"
          />
        </div>
      </div>

      {#if mode.kind === 'i_owe'}
        <label class="field">
          <span>Space</span>
          <select bind:value={space} disabled={saving}>
            <option value="personal">Life</option>
            {#each projects as p (p.id)}
              <option value={p.id}>{p.title}</option>
            {/each}
          </select>
        </label>
      {/if}

      <label class="field">
        <span>Note (optional)</span>
        <input type="text" bind:value={note} disabled={saving} maxlength="500" />
      </label>
    {/if}

    {#if localError || error}
      <p class="dialog-error" role="alert">{localError ?? error}</p>
    {/if}

    <div class="dialog-actions">
      {#if mode.kind === 'contact' && mode.contact}
        <button
          type="button"
          class="danger-btn"
          disabled={saving || !canDeleteContact}
          title={canDeleteContact ? 'Remove contact' : 'Settle balance to ฿0 before removing'}
          onclick={() => {
            if (mode.contact) onDeleteContact(mode.contact.id);
          }}
        >
          Remove
        </button>
      {/if}
      <button type="button" class="outline-btn" disabled={saving} onclick={onClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  </form>
</MoneyDialog>

<style>
  form {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 5px;
    font-size: 12px;
    font-weight: 500;
    color: var(--text-muted);
  }

  .field input,
  .field select {
    height: 36px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: 10px;
    background: var(--surface);
    color: var(--text);
    font-size: 14px;
    font-weight: 400;
  }

  .two-col {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
    gap: 10px;
  }

  fieldset {
    border: none;
    margin: 0;
    padding: 0;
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

  .chip {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    padding: 6px 12px;
    border: 1px solid var(--border);
    border-radius: 999px;
    font-size: 13px;
    cursor: pointer;
  }

  .chip.selected {
    border-color: var(--accent);
    background: var(--accent-soft);
    color: var(--accent-text);
    font-weight: 500;
  }

  input[type='radio'] {
    margin: 0;
    accent-color: var(--accent);
  }
</style>
