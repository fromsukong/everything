<script lang="ts">
  export interface Failure {
    key: number;
    message: string;
    retry?: () => void;
  }

  interface Props {
    failures: Failure[];
    completedTitle: string | null;
    onUndo: () => void;
    onDismiss: (key: number) => void;
    onDismissAll: () => void;
  }

  let { failures, completedTitle, onUndo, onDismiss, onDismissAll }: Props = $props();

  const shown = $derived(failures.slice(-3));
</script>

<div class="notices">
  {#if completedTitle !== null}
    <div class="notice done" role="status">
      <span>Completed “{completedTitle}”</span>
      <button type="button" class="action" onclick={onUndo}>Undo</button>
    </div>
  {/if}

  {#if failures.length > shown.length}
    <div class="notice error">
      <span>{failures.length - shown.length} more changes were not saved.</span>
      <button type="button" class="action" onclick={onDismissAll}>Dismiss all</button>
    </div>
  {/if}

  {#each shown as failure (failure.key)}
    <div class="notice error" role="alert">
      <span>{failure.message}</span>
      {#if failure.retry}
        <button type="button" class="action" onclick={failure.retry}>Retry</button>
      {/if}
      <button type="button" class="dismiss" aria-label="Dismiss" onclick={() => onDismiss(failure.key)}>
        ×
      </button>
    </div>
  {/each}
</div>

<style>
  .notices {
    position: fixed;
    bottom: 20px;
    left: 50%;
    transform: translateX(-50%);
    z-index: 70;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 8px;
    width: min(560px, calc(100vw - 32px));
    pointer-events: none;
  }

  .notice {
    pointer-events: auto;
    display: flex;
    align-items: center;
    gap: 12px;
    max-width: 100%;
    padding: 10px 16px;
    border-radius: 10px;
    font-size: 13px;
    font-weight: 500;
    box-shadow: var(--shadow-popover);
    border: 1px solid var(--border);
    background: var(--surface);
  }

  .notice span {
    overflow-wrap: anywhere;
  }

  .error {
    border-color: var(--danger-border);
    background: linear-gradient(var(--danger-soft), var(--danger-soft)), var(--surface);
    color: var(--danger);
  }

  .action,
  .dismiss {
    border: none;
    background: transparent;
    color: inherit;
    cursor: pointer;
    flex-shrink: 0;
  }

  .action {
    font-weight: 700;
    font-size: 13px;
  }

  .done .action {
    color: var(--accent-text);
  }

  .dismiss {
    font-size: 18px;
    line-height: 1;
    padding: 0 2px;
  }
</style>
