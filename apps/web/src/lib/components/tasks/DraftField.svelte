<script lang="ts">
  import { onDestroy, untrack } from 'svelte';
  import type { TaskVersion } from '$lib/tasks/store';

  interface Props {
    /** The server's value, including any write still in flight. */
    value: string;
    label: string;
    kind: 'title' | 'notes';
    version: () => TaskVersion;
    onSave: (text: string, seen: TaskVersion) => Promise<boolean>;
  }

  let { value, label, kind, version, onSave }: Props = $props();

  let draft = $state<string | null>(null);
  let rejected = $state<string | null>(null);
  let sending: string | null = null;
  let seen: TaskVersion | null = null;
  // Kept apart from the prop, which is no longer safe to read while the field is torn down.
  let latest = '';

  $effect.pre(() => {
    latest = value;
  });

  function revert(): void {
    draft = null;
    rejected = null;
    seen = null;
  }

  // `explicit` is Enter; leaving the field never re-sends a change the server refused.
  async function commit(explicit: boolean): Promise<void> {
    if (draft === null) return;
    const text = kind === 'title' ? draft.replace(/\s+/g, ' ').trim() : draft.trim();
    if (text === sending || (!explicit && text === rejected)) return;
    if (text === latest.trim() || (kind === 'title' && !text)) {
      revert();
      return;
    }
    const base = seen ?? version();
    seen = null;
    sending = text;
    const ok = await onSave(text, base);
    sending = null;
    if (ok) {
      rejected = null;
      if (draft !== null && draft.trim() === text) draft = null;
    } else {
      rejected = text;
    }
  }

  function handleKeydown(event: KeyboardEvent): void {
    const submit =
      event.key === 'Enter' &&
      !event.isComposing &&
      (kind === 'title' || event.ctrlKey || event.metaKey);
    if (submit) {
      event.preventDefault();
      void commit(true);
    } else if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      revert();
      (event.currentTarget as HTMLElement).blur();
    }
  }

  onDestroy(() => untrack(() => void commit(false)));
</script>

<div class="draft">
  <textarea
    class={kind}
    aria-label={label}
    placeholder={kind === 'notes' ? 'Add notes' : 'Title'}
    rows={kind === 'title' ? 1 : 4}
    maxlength={kind === 'title' ? 300 : 8000}
    value={draft ?? value}
    oninput={(e) => {
      seen ??= version();
      draft = e.currentTarget.value;
    }}
    onblur={() => void commit(false)}
    onkeydown={handleKeydown}
  ></textarea>
  {#if rejected !== null && draft !== null}
    <p class="unsaved" role="status">Not saved. Press {kind === 'title' ? '' : 'Ctrl+'}Enter to try again, or Esc to discard.</p>
  {/if}
</div>

<style>
  .draft {
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  textarea {
    width: 100%;
    resize: vertical;
    border: 1px solid transparent;
    border-radius: var(--radius-md);
    background: transparent;
    padding: 6px 8px;
    field-sizing: content;
  }

  textarea:hover {
    border-color: var(--border-subtle);
  }

  textarea.title {
    font-size: 18px;
    line-height: 1.35;
    resize: none;
  }

  textarea.notes {
    font-size: 13px;
    line-height: 1.5;
    min-height: 84px;
    max-height: 320px;
    border-color: var(--border-subtle);
    background: var(--surface-subtle);
  }

  .unsaved {
    margin: 0 8px;
    font-size: 12px;
    color: var(--danger);
  }
</style>
