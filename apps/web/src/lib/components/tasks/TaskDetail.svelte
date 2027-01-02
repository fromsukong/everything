<script lang="ts">
  import type { Task, TaskRepeat } from '@everything/api-contract';
  import { untrack } from 'svelte';
  import type { EverythingApi } from '$lib/api';
  import { addDays } from '$lib/bkk';
  import { isTaskGitHubSynced } from '$lib/spaces';
  import { issueBadge, toDateKey } from '$lib/tasks/rules';
  import type { TaskVersion, TaskWrite } from '$lib/tasks/store';
  import {
    addItemWrite,
    editWrite,
    removeItemWrite,
    rescheduleWrite,
    tickItemWrite,
  } from '$lib/tasks/writes';
  import Checklist from './Checklist.svelte';
  import DateField from './DateField.svelte';
  import DraftField from './DraftField.svelte';

  interface Props {
    task: Task;
    api: EverythingApi;
    todayKey: string;
    spaceLabel: string | null;
    suggestions: readonly { title: string }[];
    version: (id: string) => TaskVersion;
    submit: (write: TaskWrite, label: string) => Promise<boolean>;
    onToggleDone: () => void;
    onClose: () => void;
  }

  let {
    task,
    api,
    todayKey,
    spaceLabel,
    suggestions,
    version,
    submit,
    onToggleDone,
    onClose,
  }: Props = $props();

  // The parent keys this panel by task, so the id is fixed. Fields that save while the panel
  // closes must not pick up the next task's id.
  const taskId = untrack(() => task.id);
  const readVersion = (): TaskVersion => version(taskId);

  const planned = $derived(toDateKey(task.plannedDate));
  const due = $derived(toDateKey(task.dueDate));
  const done = $derived(task.status === 'done');
  const issueUrl = $derived(
    task.externalUrl && /^https?:\/\//.test(task.externalUrl) ? task.externalUrl : null,
  );
  const meta = $derived(
    [
      task.status.charAt(0).toUpperCase() + task.status.slice(1),
      `P${task.priority}`,
      spaceLabel,
      issueBadge(task),
    ]
      .filter(Boolean)
      .join(' · '),
  );

  function setPlan(next: string | null): void {
    if (next === planned) return;
    if (next) {
      void submit(
        rescheduleWrite(api, taskId, { plannedDate: next }),
        'Could not change the plan date',
      );
    } else {
      // A repeat cannot outlive its plan date.
      const changes = task.repeat ? { plannedDate: null, repeat: null } : { plannedDate: null };
      void submit(editWrite(api, taskId, changes), 'Could not clear the plan date');
    }
  }

  function setTime(next: string | null): void {
    const write = planned
      ? rescheduleWrite(api, taskId, { plannedDate: planned, plannedTime: next })
      : editWrite(api, taskId, { plannedTime: next });
    void submit(write, 'Could not change the reminder time');
  }

  function setRepeat(next: TaskRepeat | null): void {
    // Repeating needs a plan date, so start it today when there is none.
    const changes = next && !planned ? { repeat: next, plannedDate: todayKey } : { repeat: next };
    void submit(editWrite(api, taskId, changes), 'Could not change the repeat rule');
  }

  function addItems(titles: string[]): void {
    for (const title of titles) {
      const item = { id: crypto.randomUUID(), title };
      void submit(addItemWrite(api, taskId, item), `Could not add “${title}”`);
    }
  }
</script>

<aside class="detail" aria-label="Task details">
  <div class="head">
    <span class="meta">{meta}</span>
    <button type="button" class="close" aria-label="Close details" title="Close (Esc)" onclick={onClose}>
      ×
    </button>
  </div>

  <div class="scroll">
    <DraftField
      kind="title"
      label="Title"
      value={task.title}
      version={readVersion}
      onSave={(title, seen) =>
        submit(editWrite(api, taskId, { title }, seen), 'Could not save the title')}
    />

    <div class="fields">
      <span class="field-label">Plan</span>
      <div class="field-controls">
        <DateField type="date" label="Plan date" {todayKey} value={planned} onCommit={setPlan} />
        <span class="quicks">
          <button
            type="button"
            class={['quick', { on: planned === todayKey }]}
            onclick={() => setPlan(todayKey)}
          >
            Today
          </button>
          <button
            type="button"
            class={['quick', { on: planned === addDays(todayKey, 1) }]}
            onclick={() => setPlan(addDays(todayKey, 1))}
          >
            Tomorrow
          </button>
        </span>
      </div>

      <span class="field-label">Deadline</span>
      <div class="field-controls">
        <DateField
          type="date"
          label="Deadline"
          {todayKey}
          value={due}
          onCommit={(next) =>
            void submit(editWrite(api, taskId, { dueDate: next }), 'Could not change the deadline')}
        />
      </div>

      <span class="field-label">Remind at</span>
      <div class="field-controls">
        <DateField type="time" label="Reminder time" value={task.plannedTime} onCommit={setTime} />
        <label class="alert">
          <input
            type="checkbox"
            checked={task.notify}
            onchange={(e) =>
              void submit(
                editWrite(api, taskId, { notify: e.currentTarget.checked }),
                'Could not change the alert',
              )}
          />
          Alert on phone
        </label>
      </div>

      <label class="field-label" for="task-repeat">Repeat</label>
      <div class="field-controls">
        <select
          id="task-repeat"
          value={task.repeat ?? ''}
          onchange={(e) => setRepeat((e.currentTarget.value || null) as TaskRepeat | null)}
        >
          <option value="">Off</option>
          <option value="daily">Daily</option>
          <option value="weekly">Weekly</option>
          <option value="monthly">Monthly</option>
        </select>
      </div>
    </div>

    <Checklist
      items={task.items}
      {suggestions}
      onAdd={addItems}
      onTick={(itemId, ticked) =>
        void submit(tickItemWrite(api, taskId, itemId, ticked), 'Could not update the item')}
      onRemove={(itemId) =>
        void submit(removeItemWrite(api, taskId, itemId), 'Could not remove the item')}
    />

    <section class="notes" aria-label="Notes">
      <h3>Notes</h3>
      <DraftField
        kind="notes"
        label="Notes"
        value={task.notes ?? ''}
        version={readVersion}
        onSave={(notes, seen) =>
          submit(
            editWrite(api, taskId, { notes: notes || null }, seen),
            'Could not save the notes',
          )}
      />
    </section>

    {#if isTaskGitHubSynced(task) && issueUrl}
      <p class="issue">
        <a href={issueUrl} target="_blank" rel="noreferrer">{task.externalId ?? issueUrl}</a>
      </p>
    {/if}
  </div>

  <div class="foot">
    <button type="button" class="primary" onclick={onToggleDone}>
      {done ? 'Reopen' : 'Mark done'}
    </button>
  </div>
</aside>

<style>
  .detail {
    width: 380px;
    flex-shrink: 0;
    min-height: 0;
    display: flex;
    flex-direction: column;
    margin: 12px 14px 14px 0;
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
  }

  .head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 10px 10px 0 20px;
  }

  .meta {
    font-size: 12px;
    color: var(--text-muted);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .close {
    width: 30px;
    height: 30px;
    border: none;
    border-radius: 50%;
    background: transparent;
    color: var(--text-muted);
    font-size: 20px;
    line-height: 1;
    cursor: pointer;
    flex-shrink: 0;
  }

  .close:hover {
    background: var(--surface-hover);
  }

  .scroll {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    padding: 6px 12px 16px;
    display: flex;
    flex-direction: column;
    gap: 18px;
  }

  .scroll > :global(*) {
    flex-shrink: 0;
  }

  .fields {
    display: grid;
    grid-template-columns: 76px 1fr;
    gap: 10px 8px;
    align-items: center;
    padding: 0 8px;
  }

  .field-label {
    font-size: 12px;
    color: var(--text-muted);
  }

  .field-controls {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px;
  }

  .quicks {
    display: inline-flex;
    gap: 6px;
  }

  .quick {
    height: 28px;
    padding: 0 10px;
    border: 1px solid var(--border);
    border-radius: 999px;
    background: transparent;
    color: var(--text-secondary);
    font-size: 12px;
    cursor: pointer;
  }

  .quick.on {
    border-color: transparent;
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  select {
    height: 30px;
    padding: 0 8px;
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
    background: var(--surface-subtle);
    font-size: 13px;
  }

  .alert {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 12px;
    color: var(--text-secondary);
    margin-left: 4px;
    cursor: pointer;
  }

  .alert input {
    margin: 0;
    accent-color: var(--accent);
  }

  .notes h3 {
    margin: 0 0 6px;
    padding: 0 8px;
    font-size: 11px;
    font-weight: 600;
    letter-spacing: 0.04em;
    text-transform: uppercase;
    color: var(--text-muted);
  }

  .issue {
    margin: 0;
    padding: 0 8px;
    font-size: 13px;
    overflow-wrap: anywhere;
  }

  .issue a {
    color: var(--accent-text);
  }

  .foot {
    display: flex;
    justify-content: flex-end;
    padding: 10px 16px 14px;
    border-top: 1px solid var(--border-subtle);
  }

  .primary {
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

  .primary:hover {
    background: var(--primary-btn-hover);
  }
</style>
