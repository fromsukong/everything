<script lang="ts">
  import { contactCreateErrorMessage } from '$lib/events';
  import type { Contact } from '$lib/money-owe';

  interface Props {
    contacts: Contact[];
    selectedIds: string[];
    contactsNotice?: string | null;
    onChangeSelected: (next: string[]) => void;
    onCreateContact: (name: string) => Promise<Contact>;
  }

  let {
    contacts,
    selectedIds,
    contactsNotice = null,
    onChangeSelected,
    onCreateContact,
  }: Props = $props();

  let adding = $state(false);
  let newName = $state('');
  let saving = $state(false);
  let error = $state('');

  function toggle(id: string): void {
    if (selectedIds.includes(id)) {
      onChangeSelected(selectedIds.filter((existing) => existing !== id));
    } else {
      onChangeSelected([...selectedIds, id]);
    }
  }

  async function addPerson(): Promise<void> {
    const clean = newName.trim();
    if (!clean || saving) return;
    saving = true;
    error = '';
    try {
      const created = await onCreateContact(clean);
      if (!selectedIds.includes(created.id)) {
        onChangeSelected([...selectedIds, created.id]);
      }
      newName = '';
      adding = false;
    } catch (err) {
      error = contactCreateErrorMessage(err);
    } finally {
      saving = false;
    }
  }
</script>

<fieldset class="people-group">
  <div class="people-head">
    <legend>People</legend>
    {#if !adding}
      <button
        type="button"
        class="new-person-btn"
        onclick={() => {
          adding = true;
          error = '';
        }}
      >
        + New person
      </button>
    {/if}
  </div>

  {#if contactsNotice}
    <p class="hint">{contactsNotice}</p>
  {:else if contacts.length === 0 && !adding}
    <p class="hint">No contacts yet.</p>
  {/if}

  {#if contacts.length > 0}
    <div class="chip-list" role="group" aria-label="Select people">
      {#each contacts as person (person.id)}
        <button
          type="button"
          class={['person-chip', { active: selectedIds.includes(person.id) }]}
          aria-pressed={selectedIds.includes(person.id)}
          onclick={() => toggle(person.id)}
        >
          {person.name}
        </button>
      {/each}
    </div>
  {/if}

  {#if adding}
    <div class="add-row">
      <input
        type="text"
        class="name-input"
        placeholder="Person name"
        aria-label="New person name"
        maxlength="120"
        bind:value={newName}
        onkeydown={(e) => {
          if (e.key === 'Enter') {
            e.preventDefault();
            void addPerson();
          } else if (e.key === 'Escape') {
            e.stopPropagation();
            adding = false;
            newName = '';
            error = '';
          }
        }}
      />
      <button type="button" class="add-btn" disabled={saving || !newName.trim()} onclick={() => void addPerson()}>
        {saving ? 'Adding…' : 'Add'}
      </button>
      <button
        type="button"
        class="cancel-link"
        onclick={() => {
          adding = false;
          newName = '';
          error = '';
        }}
      >
        Cancel
      </button>
    </div>
  {/if}

  {#if error}
    <p class="err" role="alert">{error}</p>
  {/if}
</fieldset>

<style>
  .people-group {
    border: 1px solid var(--border-subtle);
    background: var(--surface-subtle);
    border-radius: 10px;
    padding: 8px 10px 10px;
    margin: 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .people-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
  }

  .people-head legend {
    font-size: 11px;
    font-weight: 500;
    color: var(--text-muted);
    padding: 0;
  }

  .new-person-btn {
    border: none;
    background: transparent;
    color: var(--accent-text);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
    padding: 2px 4px;
    border-radius: 6px;
  }

  .new-person-btn:hover {
    background: var(--accent-soft);
  }

  .chip-list {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    max-height: 112px;
    overflow-y: auto;
  }

  .person-chip {
    height: 26px;
    padding: 0 10px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .person-chip:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .person-chip.active {
    background: var(--accent-soft);
    border-color: var(--accent);
    color: var(--accent-text);
  }

  .add-row {
    display: flex;
    align-items: center;
    gap: 6px;
  }

  .name-input {
    flex: 1;
    min-width: 0;
    height: 30px;
    padding: 0 8px;
    border-radius: var(--radius-md);
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
    font-size: 12px;
  }

  .add-btn {
    height: 30px;
    padding: 0 10px;
    border: none;
    border-radius: 999px;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .add-btn:disabled {
    opacity: 0.5;
    cursor: default;
  }

  .cancel-link {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 12px;
    cursor: pointer;
    padding: 4px;
  }

  .hint {
    margin: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .err {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
  }
</style>
