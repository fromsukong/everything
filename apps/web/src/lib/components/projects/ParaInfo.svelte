<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { childrenOf, isReviewDue, singularOf, statusLabel } from '$lib/para';
  import { relativeDateLabel, toDateKey } from '$lib/tasks/rules';
  import ParaBadge from './ParaBadge.svelte';

  interface Props {
    item: ParaItem;
    items: ParaItem[];
    todayKey: string;
    /** A review or archive request is on its way. */
    busy: boolean;
    onSelect: (id: string) => void;
    onEdit: () => void;
    onReview: () => void;
    onArchive: () => void;
  }

  let { item, items, todayKey, busy, onSelect, onEdit, onReview, onArchive }: Props = $props();

  // The parent keys this panel by item, so a half-confirmed archive never carries over.
  let confirming = $state(false);

  const archived = $derived(item.type === 'archive' || item.status === 'archived');
  const parent = $derived(items.find((other) => other.id === item.parentId) ?? null);
  const children = $derived(childrenOf(items, item.id));
  const due = $derived(isReviewDue(item));
  const reviewed = $derived(toDateKey(item.lastReviewedAt));
  const activity = $derived(toDateKey(item.lastActivityAt));
  const kind = $derived(
    item.type === 'archive' && item.originalType
      ? `Archived ${singularOf(item.originalType).toLowerCase()}`
      : singularOf(item.type),
  );
  const spaceText = $derived(
    item.type === 'area'
      ? 'Part of Life'
      : item.type === 'project' && item.status === 'active'
        ? 'Its own space'
        : null,
  );
</script>

<section class="card" aria-label="Details">
  <div class="top">
    <div class="head">
      <ParaBadge {item} {items} />
      <div class="name">
        <h2>{item.title}</h2>
        <span class="kind">
          {kind}{statusLabel(item) && item.type !== 'archive' ? ` · ${statusLabel(item)}` : ''}
        </span>
      </div>
    </div>

    <div class="actions">
      {#if confirming}
        <span class="ask">Move “{item.title}” to Archive?</span>
        <button
          type="button"
          class="danger"
          disabled={busy}
          onclick={() => {
            confirming = false;
            onArchive();
          }}
        >
          Archive
        </button>
        <button type="button" onclick={() => (confirming = false)}>Cancel</button>
      {:else}
        <button type="button" onclick={onEdit}>Edit</button>
        <button type="button" disabled={busy} onclick={onReview}>Mark reviewed</button>
        {#if !archived}
          <button type="button" disabled={busy} onclick={() => (confirming = true)}>Archive</button>
        {/if}
      {/if}
    </div>
  </div>

  <dl>
    {#if spaceText}
      <dt>Space</dt>
      <dd>{spaceText}</dd>
    {/if}
    {#if item.role}
      <dt>Role</dt>
      <dd>{item.role}</dd>
    {/if}
    {#if parent}
      <dt>Parent</dt>
      <dd><button type="button" class="link" onclick={() => onSelect(parent.id)}>{parent.title}</button></dd>
    {/if}
    <dt>Review</dt>
    <dd>
      Every {item.reviewCadenceDays}
      {item.reviewCadenceDays === 1 ? 'day' : 'days'} · {reviewed
        ? `reviewed ${relativeDateLabel(reviewed, todayKey)}`
        : 'never reviewed'}
      {#if due}<span class="due">Review due</span>{/if}
    </dd>
    {#if activity}
      <dt>Last activity</dt>
      <dd>{relativeDateLabel(activity, todayKey)}</dd>
    {/if}
    {#if item.githubRepos.length > 0}
      <dt>GitHub</dt>
      <dd class="stack">
        {#each item.githubRepos as repo (repo)}
          <a href={`https://github.com/${repo}`} target="_blank" rel="noreferrer">{repo}</a>
        {/each}
      </dd>
    {/if}
    {#if item.obsidianPath}
      <dt>Obsidian</dt>
      <dd>{item.obsidianPath}</dd>
    {/if}
    {#if item.driveFolderId}
      <dt>Drive</dt>
      <dd>
        <a
          href={`https://drive.google.com/drive/folders/${encodeURIComponent(item.driveFolderId)}`}
          target="_blank"
          rel="noreferrer">Open folder</a
        >
      </dd>
    {/if}
    <dt>Slug</dt>
    <dd class="mono">{item.slug}</dd>
  </dl>

  {#if children.length > 0}
    <div class="inside">
      <h3>Inside</h3>
      <ul>
        {#each children as child (child.id)}
          <li>
            <button type="button" onclick={() => onSelect(child.id)}>
              <ParaBadge item={child} {items} />
              <span class="child-title">{child.title}</span>
              <span class="kind">{singularOf(child.type)}</span>
            </button>
          </li>
        {/each}
      </ul>
    </div>
  {/if}
</section>

<style>
  .card {
    container-type: inline-size;
    display: flex;
    flex-direction: column;
    gap: 14px;
    padding: 16px 18px;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
  }

  .top {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-start;
    justify-content: space-between;
    gap: 10px 16px;
  }

  .head {
    flex: 1 1 220px;
    min-width: 0;
    display: flex;
    align-items: flex-start;
    gap: 12px;
  }

  .name {
    min-width: 0;
  }

  h2 {
    margin: 0;
    font-size: 18px;
    font-weight: 500;
    line-height: 1.35;
    overflow-wrap: anywhere;
  }

  .kind {
    font-size: 12px;
    color: var(--text-muted);
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
  }

  .ask {
    font-size: 13px;
    overflow-wrap: anywhere;
  }

  .actions button {
    height: 30px;
    padding: 0 14px;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: transparent;
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .actions button:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  .actions button.danger {
    border-color: var(--danger-border);
    background: var(--danger-soft);
    color: var(--danger);
  }

  .actions button:disabled {
    opacity: 0.5;
    cursor: default;
  }

  dl {
    display: grid;
    grid-template-columns: 92px minmax(0, 1fr);
    gap: 6px 10px;
    margin: 0;
    font-size: 13px;
  }

  /* Room for two facts a row keeps the tasks in view. */
  @container (min-width: 520px) {
    dl {
      grid-template-columns: 92px minmax(0, 1fr) 92px minmax(0, 1fr);
    }
  }

  dt {
    color: var(--text-muted);
    font-size: 12px;
    line-height: 1.6;
  }

  dd {
    margin: 0;
    overflow-wrap: anywhere;
  }

  .stack {
    display: flex;
    flex-direction: column;
  }

  a,
  .link {
    color: var(--accent-text);
  }

  .link {
    padding: 0;
    border: none;
    background: transparent;
    text-decoration: underline;
    text-align: left;
    cursor: pointer;
  }

  .due {
    display: inline-block;
    margin-left: 6px;
    padding: 1px 8px;
    border-radius: 999px;
    background: var(--danger-soft);
    color: var(--danger);
    font-size: 11px;
    font-weight: 500;
  }

  h3 {
    margin: 0 0 4px;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  ul {
    list-style: none;
    margin: 0;
    padding: 0;
  }

  li button {
    width: 100%;
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 5px 6px;
    border: none;
    border-radius: var(--radius-md);
    background: transparent;
    text-align: left;
    cursor: pointer;
  }

  li button:hover {
    background: var(--surface-hover);
  }

  .child-title {
    flex: 1;
    min-width: 0;
    overflow-wrap: anywhere;
  }
</style>
