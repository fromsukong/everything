<script lang="ts">
  import type { TaskItem } from '@everything/api-contract';
  import { filterSuggestions, splitItemLines } from '$lib/tasks/rules';

  interface Props {
    items: TaskItem[];
    suggestions: readonly { title: string }[];
    onAdd: (titles: string[]) => void;
    onTick: (itemId: string, done: boolean) => void;
    onRemove: (itemId: string) => void;
  }

  let { items, suggestions, onAdd, onTick, onRemove }: Props = $props();

  let draft = $state('');

  const doneCount = $derived(items.filter((item) => item.done).length);
  const offered = $derived(filterSuggestions(suggestions, items));

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const titles = splitItemLines(draft);
    if (titles.length === 0) return;
    draft = '';
    onAdd(titles);
  }

  function handlePaste(event: ClipboardEvent): void {
    const text = event.clipboardData?.getData('text/plain') ?? '';
    if (!/[\r\n]/.test(text.trim())) return;
    event.preventDefault();
    const titles = splitItemLines(draft + text);
    draft = '';
    if (titles.length > 0) onAdd(titles);
  }
</script>

<section class="checklist" aria-label="Checklist">
  <div class="head">
    <h3>Checklist</h3>
    {#if items.length > 0}
      <span class="count tabular">{doneCount} of {items.length}</span>
    {/if}
  </div>

  {#if items.length > 0}
    <ul>
      {#each items as item (item.id)}
        <li>
          <label class={{ done: item.done }}>
            <input
              type="checkbox"
              checked={item.done}
              onchange={(e) => onTick(item.id, e.currentTarget.checked)}
            />
            <span>{item.title}</span>
          </label>
          <button
            type="button"
            class="remove"
            aria-label={`Remove ${item.title}`}
            title="Remove item"
            onclick={() => onRemove(item.id)}
          >
            ×
          </button>
        </li>
      {/each}
    </ul>
  {/if}

  <form onsubmit={submit}>
    <input
      type="text"
      aria-label="Add checklist item"
      placeholder="Add item…"
      maxlength="200"
      autocomplete="off"
      bind:value={draft}
      onpaste={handlePaste}
    />
    {#if draft.trim()}
      <button type="submit" class="add">Add</button>
    {/if}
  </form>

  {#if offered.length > 0}
    <div class="suggest">
      <span class="suggest-label">Often added</span>
      <div class="chips">
        {#each offered as title (title)}
          <button type="button" class="chip" onclick={() => onAdd([title])}>+ {title}</button>
        {/each}
      </div>
    </div>
  {/if}
</section>

<style>
  .checklist {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .head {
    display: flex;
    justify-content: space-between;
    align-items: baseline;
    padding: 0 8px;
  }

  h3,
  .suggest-label {
    margin: 0;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  .count {
    font-size: 12px;
    color: var(--text-muted);
  }

  ul {
    list-style: none;
    margin: 0;
    padding: 0;
  }

  li {
    display: flex;
    align-items: flex-start;
    gap: 4px;
    padding: 0 4px 0 8px;
    border-radius: var(--radius-md);
  }

  li:hover {
    background: var(--surface-hover);
  }

  label {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: flex-start;
    gap: 10px;
    padding: 6px 0;
    font-size: 13px;
    cursor: pointer;
    overflow-wrap: anywhere;
  }

  label.done span {
    color: var(--text-muted);
    text-decoration: line-through;
  }

  input[type='checkbox'] {
    width: 15px;
    height: 15px;
    margin: 1px 0 0;
    accent-color: var(--accent);
    flex-shrink: 0;
  }

  .remove {
    width: 26px;
    height: 26px;
    margin-top: 2px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text-muted);
    font-size: 16px;
    cursor: pointer;
    flex-shrink: 0;
  }

  form {
    display: flex;
    gap: 6px;
    padding: 0 8px;
  }

  form input {
    flex: 1;
    min-width: 0;
    height: 32px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 13px;
  }

  .add {
    border: none;
    background: transparent;
    color: var(--accent-text);
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }

  .suggest {
    display: flex;
    flex-direction: column;
    gap: 6px;
    padding: 4px 8px 0;
  }

  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }

  .chip {
    border: none;
    border-radius: 999px;
    padding: 5px 11px;
    background: var(--accent-soft);
    color: var(--accent-text);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
</style>
