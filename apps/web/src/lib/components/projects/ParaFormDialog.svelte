<script lang="ts">
  import type { ParaItem, ParaStatus, ParaType } from '@everything/api-contract';
  import { untrack } from 'svelte';
  import ByWhenChooser from '$lib/components/ByWhenChooser.svelte';
  import MoneyDialog from '$lib/components/money/MoneyDialog.svelte';
  import {
    PARA_TABS,
    type ParaDraft,
    draftError,
    parentChoices,
    slugFromTitle,
  } from '$lib/para';
  import type { LifePeriods } from '$lib/periods';

  interface Props {
    /** The id the item has, or will be created with. */
    id: string;
    /** Null when creating. */
    item: ParaItem | null;
    initial: ParaDraft;
    items: ParaItem[];
    todayKey: string;
    periods: LifePeriods | null;
    saving: boolean;
    error: string | null;
    onSave: (draft: ParaDraft) => void;
    onClose: () => void;
  }

  let { id, item, initial, items, todayKey, periods, saving, error, onSave, onClose }: Props = $props();

  // A refresh behind the dialog must not replace what is being typed.
  let draft = $state<ParaDraft>(untrack(() => ({ ...initial })));
  let slugTyped = $state(false);
  let invalid = $state<string | null>(null);

  const types = $derived(
    PARA_TABS.filter((tab) => tab.type !== 'archive' || item?.type === 'archive'),
  );
  const statuses = $derived<ParaStatus[]>(
    item?.status === 'archived'
      ? ['active', 'paused', 'done', 'archived']
      : ['active', 'paused', 'done'],
  );
  const parents = $derived(parentChoices(items, item));

  function setTitle(value: string): void {
    draft.title = value;
    invalid = null;
    if (!item && !slugTyped) draft.slug = value.trim() ? slugFromTitle(value, id) : '';
  }

  function setType(value: ParaType): void {
    draft.type = value;
    // Bringing an item back from Archive makes it active again.
    if (value !== 'archive' && draft.status === 'archived') draft.status = 'active';
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    invalid = draftError(draft);
    if (!invalid) onSave($state.snapshot(draft));
  }
</script>

<MoneyDialog title={item ? 'Edit' : 'New PARA item'} busy={saving} {onClose}>
  <form onsubmit={submit} oninput={() => (invalid = null)} novalidate>
    <label class="wide">
      <span>Title</span>
      <!-- svelte-ignore a11y_autofocus (a dialog focuses its first field) -->
      <input
        type="text"
        maxlength="200"
        autocomplete="off"
        autofocus
        value={draft.title}
        oninput={(e) => setTitle(e.currentTarget.value)}
        disabled={saving}
      />
    </label>

    <label>
      <span>Type</span>
      <select
        value={draft.type}
        onchange={(e) => setType(e.currentTarget.value as ParaType)}
        disabled={saving}
      >
        {#each types as tab (tab.type)}
          <option value={tab.type}>{tab.singular}</option>
        {/each}
      </select>
    </label>

    <label>
      <span>Status</span>
      <select bind:value={draft.status} disabled={saving}>
        {#each statuses as status (status)}
          <option value={status}>{status.charAt(0).toUpperCase() + status.slice(1)}</option>
        {/each}
      </select>
    </label>

    <label>
      <span>Parent</span>
      <select bind:value={draft.parentId} disabled={saving}>
        <!-- The server keeps a parent once one is set. -->
        <option value="" disabled={Boolean(item?.parentId)}>None</option>
        {#each parents as parent (parent.id)}
          <option value={parent.id}>{parent.title}</option>
        {/each}
      </select>
    </label>

    <label>
      <span>Review every (days)</span>
      <input
        type="text"
        inputmode="numeric"
        autocomplete="off"
        bind:value={draft.reviewDays}
        disabled={saving}
      />
    </label>

    {#if draft.type === 'project' || draft.startDate || draft.targetDate}
      <div class="field wide">
        <span class="field-label">By when</span>
        <ByWhenChooser
          id={`para-form-period-${id}`}
          {periods}
          startDate={draft.startDate}
          targetDate={draft.targetDate}
          {todayKey}
          disabled={saving}
          onchange={(next) => {
            draft.startDate = next.startDate;
            draft.targetDate = next.targetDate;
            invalid = null;
          }}
        />
      </div>
    {/if}

    <label class="wide">
      <span>Role</span>
      <input type="text" maxlength="200" autocomplete="off" bind:value={draft.role} disabled={saving} />
    </label>

    <label class="wide">
      <span>GitHub repositories</span>
      <textarea rows="2" placeholder="owner/name, one per line" bind:value={draft.repos} disabled={saving}
      ></textarea>
    </label>

    <label class="wide">
      <span>Obsidian path</span>
      <input
        type="text"
        maxlength="300"
        autocomplete="off"
        bind:value={draft.obsidianPath}
        disabled={saving}
      />
    </label>

    {#if !item}
      <label class="wide">
        <span>Slug</span>
        <input
          class="mono"
          type="text"
          maxlength="120"
          autocomplete="off"
          spellcheck="false"
          value={draft.slug}
          oninput={(e) => {
            draft.slug = e.currentTarget.value;
            slugTyped = true;
          }}
          disabled={saving}
        />
      </label>
    {/if}

    {#if invalid ?? error}
      <p class="dialog-error wide" role="alert">{invalid ?? error}</p>
    {/if}

    <div class="dialog-actions wide">
      <button type="button" class="outline-btn" disabled={saving} onclick={onClose}>Cancel</button>
      <button type="submit" class="primary-btn" disabled={saving}>
        {saving ? 'Saving…' : 'Save'}
      </button>
    </div>
  </form>
</MoneyDialog>

<style>
  form {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  label {
    display: flex;
    flex-direction: column;
    gap: 4px;
    min-width: 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 4px;
    min-width: 0;
  }

  .field-label {
    font-size: 12px;
    color: var(--text-muted);
  }

  .wide {
    grid-column: 1 / -1;
  }

  input,
  select,
  textarea {
    width: 100%;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
  }

  input,
  select {
    height: 34px;
  }

  textarea {
    padding: 8px 10px;
    resize: vertical;
  }
</style>
