<script lang="ts">
  import type { Task } from '@everything/api-contract';
  import { issueBadge, taskMetaLine } from '$lib/tasks/rules';

  interface Props {
    task: Task;
    todayKey: string;
    spaceLabel: string | null;
    selected: boolean;
    /** Makes a GitHub issue's number a link to the issue. */
    linkIssue?: boolean;
    onSelect: () => void;
    onToggleDone: () => void;
  }

  let {
    task,
    todayKey,
    spaceLabel,
    selected,
    linkIssue = false,
    onSelect,
    onToggleDone,
  }: Props = $props();

  const done = $derived(task.status === 'done');
  const meta = $derived(taskMetaLine(task, todayKey));
  const badge = $derived(issueBadge(task));
  const issueUrl = $derived(
    linkIssue && task.externalUrl && /^https?:\/\//.test(task.externalUrl) ? task.externalUrl : null,
  );
</script>

<li class={['row', { selected, done }]}>
  <button
    type="button"
    class="check"
    role="checkbox"
    aria-checked={done}
    aria-label={`${done ? 'Reopen' : 'Complete'} ${task.title}`}
    title={done ? 'Reopen' : 'Mark done'}
    onclick={onToggleDone}
  >
    <span class="circle" aria-hidden="true">{done ? '✓' : ''}</span>
  </button>
  <button type="button" class="body" aria-current={selected ? 'true' : undefined} onclick={onSelect}>
    <span class="text">
      <span class="title">{task.title}</span>
      {#if meta}
        <span class={['meta', { warn: meta.warn }]}>{meta.text}</span>
      {/if}
    </span>
    {#if spaceLabel}
      <span class="space">{spaceLabel}</span>
    {/if}
    {#if badge && !issueUrl}
      <span class="badge tabular">{badge}</span>
    {/if}
  </button>
  {#if badge && issueUrl}
    <a
      class="issue-link tabular"
      href={issueUrl}
      target="_blank"
      rel="noreferrer"
      title={`Open ${task.externalId ?? 'the issue'} on GitHub`}
    >
      {badge} ↗
    </a>
  {/if}
</li>

<style>
  .row {
    display: flex;
    align-items: stretch;
    border-bottom: 1px solid var(--border-subtle);
  }

  .row:last-child {
    border-bottom: none;
  }

  .row:hover {
    background: var(--surface-hover);
  }

  .row.selected {
    background: var(--accent-soft);
  }

  .check {
    width: 44px;
    border: none;
    background: transparent;
    display: grid;
    place-items: center;
    cursor: pointer;
    flex-shrink: 0;
  }

  .circle {
    width: 18px;
    height: 18px;
    border-radius: 50%;
    border: 1.5px solid var(--text-muted);
    display: grid;
    place-items: center;
    font-size: 11px;
    font-weight: 700;
    line-height: 1;
  }

  .check:hover .circle {
    border-color: var(--accent);
    background: var(--accent-soft);
  }

  .done .circle,
  .done .check:hover .circle {
    border-color: var(--accent);
    background: var(--accent);
    color: var(--accent-on);
  }

  .body {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 9px 14px 9px 0;
    border: none;
    background: transparent;
    text-align: left;
    cursor: pointer;
  }

  .text {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 2px;
  }

  .title {
    font-size: 14px;
    overflow-wrap: anywhere;
  }

  .done .title {
    color: var(--text-muted);
    text-decoration: line-through;
  }

  .meta {
    font-size: 12px;
    color: var(--text-muted);
  }

  .meta.warn {
    color: var(--danger);
  }

  .space,
  .badge {
    font-size: 12px;
    color: var(--text-muted);
    white-space: nowrap;
    flex-shrink: 0;
  }

  .space {
    max-width: 130px;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .issue-link {
    align-self: center;
    flex-shrink: 0;
    margin-right: 10px;
    padding: 3px 8px;
    border-radius: 999px;
    font-size: 12px;
    color: var(--accent-text);
    text-decoration: none;
    white-space: nowrap;
  }

  .issue-link:hover {
    background: var(--accent-soft);
  }

  .issue-link:focus-visible {
    outline: 2px solid var(--accent);
    outline-offset: 1px;
  }
</style>
