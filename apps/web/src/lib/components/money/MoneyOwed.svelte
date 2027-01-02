<script lang="ts">
  import { formatBaht, formatDayMonth } from '$lib/money';
  import {
    type Contact,
    type MoneyOwe,
    contactBalanceLabel,
    oweKindLabel,
  } from '$lib/money-owe';

  interface Props {
    owedToMeSatang: number;
    iOweSatang: number;
    contacts: Contact[];
    owes: MoneyOwe[];
    error: string | null;
    onAddContact: () => void;
    onEditContact: (contact: Contact) => void;
    onRecordCash: (contactId: string | null) => void;
    onRecordIOwe: (contactId: string | null) => void;
    onDeleteOwe: (oweId: string) => void;
  }

  let {
    owedToMeSatang,
    iOweSatang,
    contacts,
    owes,
    error,
    onAddContact,
    onEditContact,
    onRecordCash,
    onRecordIOwe,
    onDeleteOwe,
  }: Props = $props();

  let expandedId = $state<string | null>(null);

  function toggle(id: string): void {
    expandedId = expandedId === id ? null : id;
  }

  function historyFor(contactId: string): MoneyOwe[] {
    return owes.filter((o) => o.contactId === contactId);
  }
</script>

<section class="money-card" aria-labelledby="money-owed">
  <div class="head">
    <h2 id="money-owed" class="money-card-title">Owed</h2>
    <div class="totals tabular">
      {#if owedToMeSatang > 0}
        <span class="pos">Owed {formatBaht(owedToMeSatang)}</span>
      {/if}
      {#if iOweSatang > 0}
        <span class="neg">You owe {formatBaht(iOweSatang)}</span>
      {/if}
    </div>
  </div>

  <div class="actions">
    <button type="button" class="pill-btn" onclick={onAddContact}>+ Contact</button>
    {#if contacts.length > 0}
      <button type="button" class="pill-btn" onclick={() => onRecordCash(expandedId)}>
        Record cash payment
      </button>
      <button type="button" class="pill-btn" onclick={() => onRecordIOwe(expandedId)}>
        They paid for me
      </button>
    {/if}
  </div>

  {#if error}
    <p class="owed-error" role="alert">{error}</p>
  {:else if contacts.length === 0}
    <p class="empty">No contacts yet. Add someone to split expenses or track balances.</p>
  {:else}
    <ul class="contacts">
      {#each contacts as contact (contact.id)}
        <li>
          <button
            type="button"
            class="contact-row"
            aria-expanded={expandedId === contact.id}
            onclick={() => toggle(contact.id)}
          >
            <span class="name">{contact.name}</span>
            <span
              class={[
                'balance',
                'tabular',
                { pos: contact.balanceSatang > 0, neg: contact.balanceSatang < 0 },
              ]}
            >
              {contactBalanceLabel(contact.balanceSatang)}
            </span>
          </button>

          {#if expandedId === contact.id}
            <div class="details">
              <div class="contact-tools">
                <button type="button" class="mini-btn" onclick={() => onEditContact(contact)}>
                  Rename / edit
                </button>
                <button type="button" class="mini-btn" onclick={() => onRecordCash(contact.id)}>
                  Cash payment
                </button>
                <button type="button" class="mini-btn" onclick={() => onRecordIOwe(contact.id)}>
                  They paid for me
                </button>
              </div>
              {#if contact.note}
                <p class="contact-note">{contact.note}</p>
              {/if}
              {#if historyFor(contact.id).length === 0}
                <p class="empty-hist">No entries yet.</p>
              {:else}
                <ul class="history">
                  {#each historyFor(contact.id) as item (item.id)}
                    <li>
                      <span class="hist-text">
                        <span>{oweKindLabel(item.kind)}</span>
                        <span class="hist-meta">
                          {formatDayMonth(item.occurredOn)}
                          {#if item.txId}· linked{/if}
                          {#if item.note}· {item.note}{/if}
                        </span>
                      </span>
                      <span class="tabular hist-amt">{formatBaht(item.amountSatang)}</span>
                      <button
                        type="button"
                        class="hist-del"
                        aria-label="Remove entry"
                        onclick={() => onDeleteOwe(item.id)}
                      >
                        ×
                      </button>
                    </li>
                  {/each}
                </ul>
              {/if}
            </div>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</section>

<style>
  .head {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 8px;
    padding-right: 18px;
  }

  .totals {
    display: flex;
    gap: 10px;
    font-size: 12px;
    font-weight: 500;
  }

  .pos {
    color: var(--area-text);
  }

  .neg {
    color: var(--danger);
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    padding: 4px 18px 10px;
  }

  .pill-btn {
    height: 28px;
    padding: 0 11px;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: var(--surface);
    color: var(--text);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .pill-btn:hover {
    background: var(--surface-hover);
  }

  .contacts,
  .history {
    list-style: none;
    margin: 0;
    padding: 0;
  }

  .contacts > li {
    border-top: 1px solid var(--border-subtle);
  }

  .contact-row {
    width: 100%;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    padding: 9px 18px;
    border: none;
    background: transparent;
    text-align: left;
    cursor: pointer;
    font-size: 13px;
  }

  .contact-row:hover {
    background: var(--surface-hover);
  }

  .name {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-weight: 500;
  }

  .balance {
    white-space: nowrap;
    font-size: 12px;
    color: var(--text-muted);
  }

  .balance.pos {
    color: var(--area-text);
  }

  .balance.neg {
    color: var(--danger);
  }

  .details {
    padding: 4px 18px 12px;
    background: var(--bg);
    border-top: 1px solid var(--border-subtle);
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .contact-tools {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    padding-top: 4px;
  }

  .mini-btn {
    height: 24px;
    padding: 0 8px;
    border: 1px solid var(--border);
    border-radius: 6px;
    background: var(--surface);
    color: var(--text-muted);
    font-size: 11px;
    cursor: pointer;
  }

  .mini-btn:hover {
    color: var(--text);
    background: var(--surface-hover);
  }

  .contact-note,
  .empty-hist {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .history li {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 5px 0;
    border-top: 1px solid var(--border-subtle);
    font-size: 12px;
  }

  .hist-text {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
  }

  .hist-meta {
    color: var(--text-muted);
    font-size: 11px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .hist-amt {
    white-space: nowrap;
  }

  .hist-del {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 16px;
    line-height: 1;
    padding: 0 4px;
    border-radius: var(--radius-sm);
    cursor: pointer;
  }

  .hist-del:hover {
    color: var(--danger);
    background: var(--surface-hover);
  }

  .empty,
  .owed-error {
    margin: 0;
    padding: 4px 18px 16px;
    font-size: 12px;
    color: var(--text-muted);
  }

  .owed-error {
    color: var(--danger);
  }
</style>
