<script lang="ts">
  import type { Snippet } from 'svelte';

  interface Props {
    title: string;
    busy: boolean;
    onClose: () => void;
    children: Snippet;
  }

  let { title, busy, onClose, children }: Props = $props();

  let element = $state<HTMLDialogElement | null>(null);

  // A native modal dialog gives the focus trap and the inert background.
  $effect(() => {
    const dialog = element;
    if (!dialog) return;
    dialog.showModal();
    return () => dialog.close();
  });

  function requestClose(): void {
    if (!busy) onClose();
  }
</script>

<!-- A second Escape can close a dialog despite `oncancel`. The listener is on the window because
     focus leaves the dialog when its buttons are disabled during a save. -->
<svelte:window
  onkeydown={(event) => {
    if (busy && event.key === 'Escape') event.preventDefault();
  }}
/>

<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<dialog
  bind:this={element}
  class="money-dialog"
  aria-labelledby="money-dialog-title"
  oncancel={(event) => {
    event.preventDefault();
    requestClose();
  }}
  onclose={(event) => {
    // Only reached with the dialog still mounted when the browser closed it by itself.
    const dialog = event.currentTarget;
    if (!dialog.isConnected) return;
    if (busy) dialog.showModal();
    else onClose();
  }}
  onclick={(event) => {
    if (event.target === event.currentTarget) requestClose();
  }}
>
  <div class="body">
    <div class="head">
      <h2 id="money-dialog-title">{title}</h2>
      <button type="button" class="close" aria-label="Close" disabled={busy} onclick={requestClose}>
        ×
      </button>
    </div>
    {@render children()}
  </div>
</dialog>

<style>
  .money-dialog {
    width: min(440px, calc(100vw - 32px));
    max-height: calc(100vh - 48px);
    padding: 0;
    border: 1px solid var(--border);
    border-radius: 16px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-popover);
    overflow: auto;
  }

  .money-dialog::backdrop {
    background: rgba(0, 0, 0, 0.4);
  }

  .body {
    padding: 18px 20px 20px;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
  }

  h2 {
    margin: 0;
    font-size: 16px;
    font-weight: 600;
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .close {
    border: none;
    background: transparent;
    color: var(--text-muted);
    font-size: 22px;
    line-height: 1;
    padding: 0 6px 2px;
    border-radius: 50%;
    cursor: pointer;
  }

  .close:hover:not(:disabled) {
    background: var(--surface-hover);
    color: var(--text);
  }

  .money-dialog :global(.dialog-error) {
    margin: 0;
    padding: 8px 10px;
    border-radius: var(--radius-md);
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
    font-size: 12px;
  }

  .money-dialog :global(.dialog-actions) {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
  }

  .money-dialog :global(.primary-btn),
  .money-dialog :global(.outline-btn),
  .money-dialog :global(.danger-btn) {
    height: 34px;
    padding: 0 16px;
    border-radius: 999px;
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  .money-dialog :global(.primary-btn) {
    border: none;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
  }

  .money-dialog :global(.primary-btn:hover:not(:disabled)) {
    background: var(--primary-btn-hover);
  }

  .money-dialog :global(.outline-btn) {
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
  }

  .money-dialog :global(.outline-btn:hover:not(:disabled)) {
    background: var(--surface-hover);
  }

  .money-dialog :global(.danger-btn) {
    margin-right: auto;
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
  }

  .money-dialog :global(button:disabled) {
    opacity: 0.5;
    cursor: not-allowed;
  }
</style>
