<script lang="ts">
  import { ApiError, checkHealth, createApiClient } from '../api';
  import { type ServerConfig, isAllowedServerUrl, normalizeBaseUrl } from '../config';

  interface Props {
    open: boolean;
    config: ServerConfig | null;
    onClose: () => void;
    onSave: (config: ServerConfig) => Promise<void>;
    onClear: () => void;
  }

  let { open, config, onClose, onSave, onClear }: Props = $props();

  let baseUrl = $state('');
  let token = $state('');
  let showToken = $state(false);
  let testing = $state(false);
  let statusKind = $state<'idle' | 'ok' | 'error'>('idle');
  let statusMessage = $state('');

  const issueTokenCmd =
    'everything-server issue-token web-ui "read:para,write:para,read:calendar,read:tasks,write:tasks,read:health,write:health"';

  $effect(() => {
    if (open) {
      baseUrl = config?.baseUrl ?? '';
      token = config?.token ?? '';
      showToken = false;
      statusKind = 'idle';
      statusMessage = '';
    }
  });

  function handleKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' && open && !testing) {
      onClose();
    }
  }

  async function handleTestAndSave(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    const cleanUrl = normalizeBaseUrl(baseUrl);
    const cleanToken = token.trim();

    if (!isAllowedServerUrl(cleanUrl)) {
      statusKind = 'error';
      statusMessage =
        'Use https://<node>.<tailnet>.ts.net for Tailscale hosts, or http://127.0.0.1:8788 / http://localhost:* for local dev.';
      return;
    }
    if (!cleanToken) {
      statusKind = 'error';
      statusMessage = 'Bearer token is required to call /v1 endpoints.';
      return;
    }

    testing = true;
    statusKind = 'idle';
    statusMessage = '';
    try {
      const health = await checkHealth(cleanUrl);
      const client = createApiClient({ baseUrl: cleanUrl, token: cleanToken });
      await client.getToday();
      statusKind = 'ok';
      statusMessage = `Connected to ${health.service ?? 'everything-server'} and verified /v1/today.`;
      await onSave({ baseUrl: cleanUrl, token: cleanToken });
      onClose();
    } catch (error) {
      statusKind = 'error';
      if (error instanceof ApiError) {
        statusMessage = `HTTP ${error.status || 'network'}: ${error.message}`;
      } else if (error instanceof Error) {
        statusMessage = error.message;
      } else {
        statusMessage = 'Connection test failed.';
      }
    } finally {
      testing = false;
    }
  }

  function handleClear(): void {
    baseUrl = '';
    token = '';
    statusKind = 'idle';
    statusMessage = '';
    onClear();
    onClose();
  }
</script>

<svelte:window onkeydown={handleKeydown} />

{#if open}
  <div
    class="modal-backdrop"
    role="presentation"
    onclick={(event) => {
      if (event.target === event.currentTarget && !testing) {
        onClose();
      }
    }}
  >
    <div class="modal" role="dialog" aria-modal="true" aria-labelledby="settings-title">
      <div class="modal-head">
        <div>
          <h2 id="settings-title">Server connection</h2>
          <p class="muted">Stored locally in this browser profile only.</p>
        </div>
        <button
          type="button"
          class="close-btn"
          aria-label="Close settings"
          disabled={testing}
          onclick={onClose}
        >
          ×
        </button>
      </div>

      <form class="form" onsubmit={handleTestAndSave}>
        <div class="field">
          <label for="server-url">Server URL</label>
          <input
            id="server-url"
            class="mono"
            type="url"
            bind:value={baseUrl}
            placeholder="http://127.0.0.1:8788"
            autocomplete="off"
            spellcheck="false"
            disabled={testing}
            required
          />
          <span class="hint">
            Tailscale example: <span class="mono">https://&lt;node&gt;.&lt;tailnet&gt;.ts.net</span>
          </span>
        </div>

        <div class="field">
          <label for="server-token">Bearer token</label>
          <div class="token-row">
            <input
              id="server-token"
              class="mono"
              type={showToken ? 'text' : 'password'}
              bind:value={token}
              placeholder="Paste scoped bearer token"
              autocomplete="off"
              spellcheck="false"
              disabled={testing}
              required
            />
            <button
              type="button"
              class="toggle-btn"
              onclick={() => (showToken = !showToken)}
              disabled={testing}
            >
              {showToken ? 'Hide' : 'Show'}
            </button>
          </div>
        </div>

        <div class="cli-hint">
          <div class="cli-title">Issue a least-privilege token on the server</div>
          <code class="mono">{issueTokenCmd}</code>
        </div>

        {#if statusMessage}
          <p
            class={[
              'status-msg',
              { 'status-ok': statusKind === 'ok', 'status-err': statusKind === 'error' },
            ]}
            role={statusKind === 'error' ? 'alert' : 'status'}
          >
            {statusMessage}
          </p>
        {/if}

        <div class="actions">
          <button type="button" class="danger-btn" onclick={handleClear} disabled={testing}>
            Clear credentials
          </button>
          <div class="right-actions">
            <button type="button" class="outline-btn" onclick={onClose} disabled={testing}>
              Cancel
            </button>
            <button type="submit" class="primary-btn" disabled={testing}>
              {testing ? 'Testing…' : 'Test & Save'}
            </button>
          </div>
        </div>
      </form>
    </div>
  </div>
{/if}

<style>
  .modal-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(28, 25, 23, 0.45);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 16px;
    z-index: 50;
  }

  .modal {
    width: 100%;
    max-width: 520px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 20px;
    box-shadow: var(--shadow-modal);
  }

  .modal-head {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 12px;
    margin-bottom: 16px;
  }

  h2 {
    margin: 0;
    font-size: 16px;
    font-weight: 700;
  }

  .muted {
    margin: 2px 0 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .close-btn {
    border: none;
    background: transparent;
    font-size: 22px;
    line-height: 1;
    color: var(--text-muted);
    cursor: pointer;
    padding: 2px 6px;
  }

  .form {
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 5px;
  }

  label {
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
  }

  input {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 9px 10px;
    font-size: 13px;
    min-width: 0;
    width: 100%;
  }

  .hint {
    font-size: 11px;
    color: var(--text-muted);
  }

  .token-row {
    display: flex;
    gap: 6px;
  }

  .toggle-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 0 12px;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
    cursor: pointer;
    flex-shrink: 0;
  }

  .cli-hint {
    background: var(--surface-muted);
    border: 1px solid var(--border);
    border-radius: var(--radius-sm);
    padding: 10px 12px;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .cli-title {
    font-size: 11px;
    font-weight: 600;
    color: var(--text-secondary);
  }

  code {
    font-size: 11px;
    color: var(--text);
    word-break: break-all;
  }

  .status-msg {
    margin: 0;
    font-size: 12px;
    border-radius: var(--radius-sm);
    padding: 9px 11px;
    border: 1px solid transparent;
  }

  .status-ok {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .status-err {
    background: var(--danger-soft);
    border-color: var(--danger-border);
    color: var(--danger);
  }

  .actions {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
    margin-top: 2px;
  }

  .right-actions {
    display: flex;
    gap: 8px;
  }

  .primary-btn {
    border: 1px solid var(--accent);
    background: var(--accent);
    color: #ffffff;
    border-radius: var(--radius-sm);
    padding: 8px 14px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }

  .primary-btn:hover:not(:disabled) {
    background: var(--accent-hover);
  }

  .outline-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface);
    color: var(--text);
    border-radius: var(--radius-sm);
    padding: 8px 12px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
  }

  .danger-btn {
    border: 1px solid var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
    border-radius: var(--radius-sm);
    padding: 8px 12px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }

  button:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }
</style>
