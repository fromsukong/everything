<script lang="ts">
  interface Props {
    /** What is typed; the page keeps it until the server confirms the save. */
    value: string;
    saving: boolean;
    saved: boolean;
    error: string | null;
    onInput: () => void;
    onSubmit: () => void;
  }

  let { value = $bindable(), saving, saved, error, onInput, onSubmit }: Props = $props();

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    onSubmit();
  }
</script>

<section class="body-card" aria-labelledby="body-log-weight">
  <h2 id="body-log-weight" class="body-card-title">Log weight</h2>
  <form onsubmit={submit} novalidate>
    <input
      class="tabular"
      type="text"
      inputmode="decimal"
      autocomplete="off"
      enterkeyhint="done"
      aria-label="Weight in kg"
      aria-describedby={error ? 'body-weight-error' : undefined}
      placeholder="kg (e.g. 71.8)"
      bind:value
      oninput={onInput}
      readonly={saving}
    />
    <button type="submit" disabled={saving || value.trim() === ''}>
      {saving ? 'Saving…' : 'Log'}
    </button>
  </form>
  {#if error}
    <p id="body-weight-error" class="message error" role="alert">{error}</p>
  {/if}
  <p class="message" role="status">{saved ? 'Weight saved' : ''}</p>
</section>

<style>
  form {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 4px 18px 14px;
  }

  input {
    flex: 1;
    min-width: 0;
    padding: 9px 11px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 16px;
  }

  button {
    flex-shrink: 0;
    height: 34px;
    padding: 0 18px;
    border: none;
    border-radius: 999px;
    background: var(--primary-btn);
    color: var(--primary-btn-text);
    font-size: 13px;
    font-weight: 500;
    cursor: pointer;
  }

  button:hover:not(:disabled) {
    background: var(--primary-btn-hover);
  }

  button:disabled {
    opacity: 0.5;
    cursor: default;
  }

  .message {
    margin: -4px 18px 12px;
    font-size: 12px;
    color: var(--text-muted);
  }

  /* The live region stays in the page so screen readers announce it; empty, it takes no room. */
  .message:empty {
    margin: 0;
  }

  .message.error {
    color: var(--danger);
  }
</style>
