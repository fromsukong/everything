<script lang="ts">
  import { formatIsoClockHHMM, formatShortDateLabel } from '$lib/bkk';
  import { eventPeopleErrorMessage } from '$lib/events';
  import type { Contact } from '$lib/money-owe';
  import type { DeviceCalendar, DeviceCalendarEvent, PopoverAnchor } from '$lib/types';
  import PeoplePicker from './PeoplePicker.svelte';

  interface Props {
    event: DeviceCalendarEvent;
    calendar: DeviceCalendar | undefined;
    anchor: PopoverAnchor;
    contacts: Contact[];
    contactsNotice?: string | null;
    onClose: () => void;
    onSavePeople: (event: DeviceCalendarEvent, contactIds: string[]) => Promise<void>;
    onCreateContact: (name: string) => Promise<Contact>;
  }

  let {
    event,
    calendar,
    anchor,
    contacts,
    contactsNotice = null,
    onClose,
    onSavePeople,
    onCreateContact,
  }: Props = $props();

  let selectedIds = $state<string[]>([]);
  let saving = $state(false);
  let error = $state('');

  $effect(() => {
    selectedIds = event.people.map((p) => p.contactId);
    error = '';
  });

  const popoverStyle = $derived.by(() => {
    const width = 340;
    const estHeight = 320;
    const vw = typeof window !== 'undefined' ? window.innerWidth : 1280;
    const vh = typeof window !== 'undefined' ? window.innerHeight : 800;
    let left = anchor.x + 12;
    if (left + width > vw - 16) {
      left = Math.max(16, anchor.x - width - 12);
    }
    const top = Math.max(66, Math.min(vh - estHeight - 16, anchor.y - 24));
    return `left: ${Math.round(left)}px; top: ${Math.round(top)}px;`;
  });

  const whenLabel = $derived.by(() => {
    const day = formatShortDateLabel(event.startIso.slice(0, 10));
    if (event.allDay) return `${day} · All day`;
    return `${day} · ${formatIsoClockHHMM(event.startIso)}–${formatIsoClockHHMM(event.endIso)}`;
  });

  async function save(): Promise<void> {
    if (saving) return;
    saving = true;
    error = '';
    try {
      await onSavePeople(event, selectedIds);
    } catch (err) {
      error = eventPeopleErrorMessage(err);
    } finally {
      saving = false;
    }
  }
</script>

<div
  class="popover-backdrop"
  role="presentation"
  onclick={(e) => {
    if (e.target === e.currentTarget) onClose();
  }}
>
  <div class="popover" style={popoverStyle} role="dialog" aria-modal="true" aria-label="Event details">
    <div class="head">
      <div class="cal-tag">
        <span class="dot" style={`background: ${calendar?.color ?? 'var(--accent)'};`}></span>
        <span>{calendar?.name ?? 'Calendar'}</span>
      </div>
      <button type="button" class="close-btn" aria-label="Close" onclick={onClose}>×</button>
    </div>

    <h2 class="title">{event.title}</h2>
    <p class="when tabular">{whenLabel}</p>

    <PeoplePicker
      {contacts}
      {selectedIds}
      {contactsNotice}
      onChangeSelected={(next) => (selectedIds = next)}
      {onCreateContact}
    />

    {#if error}
      <p class="err-msg" role="alert">{error}</p>
    {/if}

    <div class="actions">
      <button type="button" class="ghost-btn" onclick={onClose}>Close</button>
      <button type="button" class="save-btn" disabled={saving} onclick={() => void save()}>
        {saving ? 'Saving…' : 'Save people'}
      </button>
    </div>
  </div>
</div>

<style>
  .popover-backdrop {
    position: fixed;
    inset: 0;
    z-index: 45;
    background: transparent;
  }

  .popover {
    position: fixed;
    width: 340px;
    max-width: calc(100vw - 24px);
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 16px;
    box-shadow: var(--shadow-popover);
    padding: 14px 16px 16px;
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  .cal-tag {
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 12px;
    font-weight: 500;
    color: var(--text-muted);
  }

  .dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    flex-shrink: 0;
  }

  .close-btn {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 20px;
    line-height: 1;
    width: 28px;
    height: 28px;
    border-radius: 50%;
    cursor: pointer;
    display: grid;
    place-items: center;
  }

  .close-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .title {
    margin: 0;
    font-size: 17px;
    font-weight: 600;
    color: var(--text);
    overflow-wrap: anywhere;
  }

  .when {
    margin: -4px 0 0;
    font-size: 12px;
    color: var(--text-secondary);
  }

  .err-msg {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
    border-radius: var(--radius-md);
    padding: 6px 9px;
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 2px;
  }

  .save-btn {
    height: 34px;
    padding: 0 16px;
    border: none;
    border-radius: 999px;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .save-btn:hover:not(:disabled) {
    background: var(--primary-btn-hover);
  }

  .save-btn:disabled {
    opacity: 0.5;
    cursor: default;
  }

  .ghost-btn {
    height: 34px;
    padding: 0 12px;
    border: 1px solid transparent;
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .ghost-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }
</style>
