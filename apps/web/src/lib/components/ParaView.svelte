<script lang="ts">
  import type { ParaItem, ParaStatus, ParaType, ParaUpsert } from '@everything/api-contract';
  import { daysSince, formatShortDate, isParaStale, slugify } from '../format';

  interface Props {
    items: ParaItem[];
    canWrite: boolean;
    busyIds: string[];
    onUpsert: (input: ParaUpsert) => Promise<boolean>;
    onReview: (id: string) => Promise<void>;
    onArchive: (id: string) => Promise<void>;
  }

  let { items, canWrite, busyIds, onUpsert, onReview, onArchive }: Props = $props();

  const sections: { type: ParaType; label: string; description: string }[] = [
    { type: 'project', label: 'Projects', description: 'Active efforts with a defined outcome' },
    { type: 'area', label: 'Areas', description: 'Ongoing standards to maintain over time' },
    { type: 'resource', label: 'Resources', description: 'Reference topics and playbooks' },
    { type: 'archive', label: 'Archive', description: 'Completed or paused items' },
  ];

  let modalOpen = $state(false);
  let editingId = $state<string | null>(null);
  let formTitle = $state('');
  let formSlug = $state('');
  let slugTouched = $state(false);
  let formType = $state<ParaType>('project');
  let formStatus = $state<ParaStatus>('active');
  let formRepos = $state('');
  let formCadence = $state(14);
  let formError = $state<string | null>(null);
  let saving = $state(false);

  const grouped = $derived.by(() => {
    type ParaViewItem = ParaItem & {
      stale: boolean;
      busy: boolean;
      reviewedAge: number | null;
    };
    const map: Record<ParaType, ParaViewItem[]> = {
      project: [],
      area: [],
      resource: [],
      archive: [],
    };
    for (const item of items) {
      map[item.type].push({
        ...item,
        stale: isParaStale(item),
        busy: busyIds.includes(item.id),
        reviewedAge: daysSince(item.lastReviewedAt),
      });
    }
    return sections.map((section) => ({
      ...section,
      items: map[section.type],
    }));
  });

  function openCreate(defaultType: ParaType = 'project'): void {
    editingId = null;
    formTitle = '';
    formSlug = '';
    slugTouched = false;
    formType = defaultType;
    formStatus = defaultType === 'archive' ? 'archived' : 'active';
    formRepos = '';
    formCadence = 14;
    formError = null;
    modalOpen = true;
  }

  function openEdit(item: ParaItem): void {
    editingId = item.id;
    formTitle = item.title;
    formSlug = item.slug;
    slugTouched = true;
    formType = item.type;
    formStatus = item.status;
    formRepos = item.githubRepos.join(', ');
    formCadence = item.reviewCadenceDays;
    formError = null;
    modalOpen = true;
  }

  function closeModal(): void {
    if (saving) {
      return;
    }
    modalOpen = false;
    formError = null;
  }

  function handleTitleInput(event: Event): void {
    const value = (event.currentTarget as HTMLInputElement).value;
    formTitle = value;
    if (!slugTouched && editingId === null) {
      formSlug = slugify(value);
    }
  }

  function handleWindowKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' && modalOpen) {
      closeModal();
    }
  }

  async function handleSave(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    formError = null;
    const title = formTitle.trim();
    const slug = formSlug.trim();
    if (!title) {
      formError = 'Title is required.';
      return;
    }
    if (!/^[A-Za-z0-9_-]{1,100}$/.test(slug)) {
      formError = 'Slug must be 1–100 ASCII letters, numbers, hyphens, or underscores.';
      return;
    }
    if (!Number.isInteger(formCadence) || formCadence < 1 || formCadence > 365) {
      formError = 'Review cadence must be between 1 and 365 days.';
      return;
    }
    const githubRepos = formRepos
      .split(',')
      .map((entry) => entry.trim())
      .filter((entry) => entry.length > 0);

    saving = true;
    try {
      const ok = await onUpsert({
        ...(editingId ? { id: editingId } : {}),
        slug,
        title,
        type: formType,
        status: formStatus,
        githubRepos,
        reviewCadenceDays: formCadence,
      });
      if (ok) {
        modalOpen = false;
      }
    } finally {
      saving = false;
    }
  }
</script>

<svelte:window onkeydown={handleWindowKeydown} />

<div class="para-stack">
  <div class="para-toolbar">
    <p class="muted">
      <strong class="tabular">{items.length}</strong> total items across Projects, Areas,
      Resources, and Archive.
    </p>
    <button type="button" class="primary-btn" disabled={!canWrite} onclick={() => openCreate('project')}>
      New PARA item
    </button>
  </div>

  {#each grouped as section (section.type)}
    <section class="group" aria-label={section.label}>
      <div class="group-head">
        <div>
          <h2>
            {section.label}
            <span class="group-count tabular">{section.items.length}</span>
          </h2>
          <p class="muted">{section.description}</p>
        </div>
        {#if section.type !== 'archive'}
          <button
            type="button"
            class="ghost-btn"
            disabled={!canWrite}
            onclick={() => openCreate(section.type)}
          >
            + Add {section.type}
          </button>
        {/if}
      </div>

      {#if section.items.length === 0}
        <div class="empty-card">No {section.label.toLowerCase()} yet.</div>
      {:else}
        <div class="card-grid">
          {#each section.items as item (item.id)}
            <article class={['para-card', { 'stale-card': item.stale }]}>
              <div class="card-top">
                <div class="title-block">
                  <h3>{item.title}</h3>
                  <span class="slug mono">{item.slug}</span>
                </div>
                <span class={`status-badge st-${item.status}`}>{item.status}</span>
              </div>

              <div class="review-line">
                {#if item.stale}
                  <span class="review-badge badge-stale">
                    Needs review · cadence {item.reviewCadenceDays}d
                  </span>
                {:else if item.lastReviewedAt}
                  <span class="review-badge badge-fresh tabular">
                    Reviewed {item.reviewedAge !== null ? `${item.reviewedAge}d ago` : formatShortDate(item.lastReviewedAt)}
                  </span>
                {:else}
                  <span class="review-badge badge-neutral tabular">
                    Never reviewed · every {item.reviewCadenceDays}d
                  </span>
                {/if}
              </div>

              {#if item.githubRepos.length > 0}
                <div class="repo-row">
                  {#each item.githubRepos as repo (repo)}
                    <span class="repo-pill mono">{repo}</span>
                  {/each}
                </div>
              {/if}

              <div class="card-actions">
                <button
                  type="button"
                  class="action-btn"
                  disabled={!canWrite || item.busy}
                  onclick={() => openEdit(item)}
                >
                  Edit
                </button>
                {#if item.status !== 'archived' && item.type !== 'archive'}
                  <button
                    type="button"
                    class="action-btn review-btn"
                    disabled={!canWrite || item.busy}
                    onclick={() => onReview(item.id)}
                  >
                    Mark reviewed
                  </button>
                  <button
                    type="button"
                    class="action-btn archive-btn"
                    disabled={!canWrite || item.busy}
                    onclick={() => onArchive(item.id)}
                  >
                    Archive
                  </button>
                {/if}
              </div>
            </article>
          {/each}
        </div>
      {/if}
    </section>
  {/each}
</div>

{#if modalOpen}
  <div
    class="modal-backdrop"
    role="presentation"
    onclick={(event) => {
      if (event.target === event.currentTarget) {
        closeModal();
      }
    }}
  >
    <div class="modal" role="dialog" aria-modal="true" aria-labelledby="para-modal-title">
      <div class="modal-head">
        <h2 id="para-modal-title">{editingId ? 'Edit PARA item' : 'Create PARA item'}</h2>
        <button type="button" class="close-btn" aria-label="Close modal" onclick={closeModal}>
          ×
        </button>
      </div>
      <form class="modal-form" onsubmit={handleSave}>
        <div class="field">
          <label for="para-title">Title</label>
          <input
            id="para-title"
            type="text"
            maxlength={200}
            value={formTitle}
            oninput={handleTitleInput}
            placeholder="e.g. Everything OS"
            required
          />
        </div>
        <div class="field-row">
          <div class="field">
            <label for="para-slug">Slug</label>
            <input
              id="para-slug"
              class="mono"
              type="text"
              maxlength={100}
              value={formSlug}
              oninput={(event) => {
                slugTouched = true;
                formSlug = (event.currentTarget as HTMLInputElement).value;
              }}
              placeholder="everything-os"
              required
            />
          </div>
          <div class="field">
            <label for="para-cadence">Review cadence (days)</label>
            <input
              id="para-cadence"
              type="number"
              min={1}
              max={365}
              bind:value={formCadence}
              required
            />
          </div>
        </div>
        <div class="field-row">
          <div class="field">
            <label for="para-type">Type</label>
            <select id="para-type" bind:value={formType}>
              <option value="project">Project</option>
              <option value="area">Area</option>
              <option value="resource">Resource</option>
              <option value="archive">Archive</option>
            </select>
          </div>
          <div class="field">
            <label for="para-status">Status</label>
            <select id="para-status" bind:value={formStatus}>
              <option value="active">Active</option>
              <option value="paused">Paused</option>
              <option value="done">Done</option>
              <option value="archived">Archived</option>
            </select>
          </div>
        </div>
        <div class="field">
          <label for="para-repos">GitHub repos (comma-separated)</label>
          <input
            id="para-repos"
            class="mono"
            type="text"
            bind:value={formRepos}
            placeholder="owner/repo, owner/other-repo"
          />
        </div>
        {#if formError}
          <p class="form-error" role="alert">{formError}</p>
        {/if}
        <div class="modal-actions">
          <button type="button" class="action-btn" onclick={closeModal} disabled={saving}>
            Cancel
          </button>
          <button type="submit" class="primary-btn" disabled={saving}>
            {saving ? 'Saving…' : editingId ? 'Save changes' : 'Create item'}
          </button>
        </div>
      </form>
    </div>
  </div>
{/if}

<style>
  .para-stack {
    display: flex;
    flex-direction: column;
    gap: 22px;
  }

  .para-toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
  }

  .muted {
    margin: 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .group {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .group-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 10px;
    flex-wrap: wrap;
  }

  h2 {
    margin: 0;
    font-size: 15px;
    font-weight: 700;
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .group-count {
    font-size: 11px;
    font-weight: 600;
    color: var(--text-secondary);
    background: var(--surface-muted);
    padding: 1px 7px;
    border-radius: 999px;
  }

  .ghost-btn {
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    border-radius: var(--radius-sm);
    padding: 5px 10px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }

  .ghost-btn:hover:not(:disabled) {
    border-color: var(--border-strong);
    color: var(--text);
  }

  .ghost-btn:disabled {
    opacity: 0.45;
    cursor: not-allowed;
  }

  .empty-card {
    border: 1px dashed var(--border-strong);
    border-radius: var(--radius-md);
    padding: 16px;
    font-size: 13px;
    color: var(--text-muted);
    background: var(--surface-subtle);
  }

  .card-grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(270px, 1fr));
    gap: 12px;
  }

  .para-card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 15px;
    display: flex;
    flex-direction: column;
    gap: 10px;
    box-shadow: var(--shadow-sm);
  }

  .para-card.stale-card {
    border-color: var(--amber-border);
  }

  .card-top {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 8px;
  }

  .title-block {
    min-width: 0;
  }

  h3 {
    margin: 0;
    font-size: 14px;
    font-weight: 600;
    word-break: break-word;
  }

  .slug {
    font-size: 11px;
    color: var(--text-muted);
  }

  .status-badge {
    font-size: 10px;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    padding: 2px 7px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface-muted);
    color: var(--text-secondary);
    flex-shrink: 0;
  }

  .st-active {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .st-paused {
    background: var(--amber-soft);
    border-color: var(--amber-border);
    color: var(--amber);
  }

  .review-line {
    display: flex;
    align-items: center;
  }

  .review-badge {
    font-size: 11px;
    font-weight: 600;
    padding: 2px 8px;
    border-radius: var(--radius-sm);
  }

  .badge-stale {
    background: var(--amber-soft);
    color: var(--amber);
    border: 1px solid var(--amber-border);
  }

  .badge-fresh {
    background: var(--accent-soft);
    color: var(--accent);
    border: 1px solid var(--accent-border);
  }

  .badge-neutral {
    background: var(--surface-muted);
    color: var(--text-secondary);
  }

  .repo-row {
    display: flex;
    flex-wrap: wrap;
    gap: 5px;
  }

  .repo-pill {
    font-size: 11px;
    background: var(--surface-subtle);
    border: 1px solid var(--border);
    color: var(--text-secondary);
    padding: 2px 7px;
    border-radius: var(--radius-sm);
  }

  .card-actions {
    margin-top: auto;
    padding-top: 4px;
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
  }

  .action-btn {
    border: 1px solid var(--border-strong);
    background: var(--surface);
    color: var(--text);
    border-radius: var(--radius-sm);
    padding: 5px 9px;
    font-size: 12px;
    font-weight: 600;
    cursor: pointer;
  }

  .review-btn {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .archive-btn {
    color: var(--text-secondary);
  }

  .action-btn:hover:not(:disabled) {
    border-color: var(--text-muted);
  }

  .action-btn:disabled {
    opacity: 0.45;
    cursor: not-allowed;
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

  .primary-btn:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }

  .modal-backdrop {
    position: fixed;
    inset: 0;
    background: rgba(28, 25, 23, 0.42);
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 16px;
    z-index: 40;
  }

  .modal {
    width: 100%;
    max-width: 480px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 20px;
    box-shadow: var(--shadow-modal);
  }

  .modal-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 14px;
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

  .modal-form {
    display: flex;
    flex-direction: column;
    gap: 12px;
  }

  .field-row {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  label {
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
  }

  input,
  select {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 8px 10px;
    font-size: 13px;
  }

  .form-error {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
  }

  .modal-actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    margin-top: 6px;
  }

  @media (max-width: 520px) {
    .field-row {
      grid-template-columns: 1fr;
    }
  }
</style>
