<script lang="ts">
  import {
    type Goal,
    formatShortDate,
    goalSummaryLine,
    paceLabel,
  } from '$lib/goals';
  import { formatStreak } from '$lib/habits';

  interface Props {
    goal: Goal;
    areaName: string | null;
    todayIso: string;
    busy: boolean;
    onEdit: (goal: Goal) => void;
    onToggleStep: (goal: Goal, stepId: string) => void;
    onChangeStatus: (goal: Goal, action: 'complete' | 'drop' | 'reopen') => void;
  }

  let { goal, areaName, todayIso, busy, onEdit, onToggleStep, onChangeStatus }: Props = $props();

  const summary = $derived(goalSummaryLine(goal));
  const pace = $derived(goal.progress.pace);
  const pct = $derived(goal.progress.percent ?? 0);
  const hasBar = $derived(goal.progress.percent !== null);
  const streakText = $derived(
    goal.progress.streak !== null && goal.progress.streakUnit !== null && goal.progress.streak > 0
      ? `${formatStreak(goal.progress.streak, goal.progress.streakUnit)} streak`
      : null,
  );
  const isFinished = $derived(goal.status !== 'active');
  const displaySteps = $derived(
    goal.steps.map((step) => ({
      step,
      overdue: !isFinished && !step.done && Boolean(step.dueDate && step.dueDate < todayIso),
      dueLabel: step.dueDate
        ? formatShortDate(step.dueDate, step.dueDate.slice(0, 4) !== todayIso.slice(0, 4))
        : null,
    })),
  );
</script>

<article class={['goal-card', { finished: isFinished }]}>
  <div class="top-row">
    <div class="title-block">
      <div class="title-line">
        <h2>{goal.title}</h2>
        {#if areaName}
          <span class="area-chip">{areaName}</span>
        {/if}
        {#if goal.status === 'done'}
          <span class="status-chip status-done">Done</span>
        {:else if goal.status === 'dropped'}
          <span class="status-chip status-dropped">Dropped</span>
        {/if}
      </div>
      <p class="summary tabular">
        {summary}
        {#if streakText}
          <span class="sep">·</span>
          <span>{streakText}</span>
        {/if}
      </p>
    </div>

    <div class="top-right">
      {#if !isFinished}
        <span class={['pace-badge', `pace-${pace}`]}>{paceLabel(pace)}</span>
      {/if}
      <button type="button" class="edit-btn" disabled={busy} onclick={() => onEdit(goal)}>Edit</button>
    </div>
  </div>

  {#if hasBar}
    <div class="bar-row">
      <div class="track" role="progressbar" aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}>
        <div class={['fill', `fill-${pace}`]} style={`width: ${Math.max(0, Math.min(100, pct))}%`}></div>
      </div>
      <span class="pct tabular">{pct}%</span>
    </div>
  {/if}

  {#if goal.targetDate || goal.progress.asOf}
    <div class="meta-row">
      {#if goal.targetDate}
        <span>by {formatShortDate(goal.targetDate, true)}</span>
      {/if}
      {#if goal.progress.asOf}
        <span>bank data to {formatShortDate(goal.progress.asOf, false)}</span>
      {/if}
    </div>
  {/if}

  {#if displaySteps.length > 0}
    <ul class="steps">
      {#each displaySteps as { step, overdue, dueLabel } (step.id)}
        <li>
          <label class={{ done: step.done }}>
            <input
              type="checkbox"
              checked={step.done}
              disabled={busy}
              onchange={() => onToggleStep(goal, step.id)}
            />
            <span class="step-title">{step.title}</span>
          </label>
          {#if dueLabel}
            <span class={['step-due', 'tabular', { overdue, done: step.done }]}>
              {dueLabel}
            </span>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  <div class="card-actions">
    {#if goal.status === 'active'}
      <button type="button" class="ghost-btn" disabled={busy} onclick={() => onChangeStatus(goal, 'complete')}>
        Mark done
      </button>
      <button type="button" class="ghost-btn muted" disabled={busy} onclick={() => onChangeStatus(goal, 'drop')}>
        Drop
      </button>
    {:else}
      <button type="button" class="ghost-btn" disabled={busy} onclick={() => onChangeStatus(goal, 'reopen')}>
        Reopen
      </button>
    {/if}
  </div>
</article>

<style>
  .goal-card {
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    padding: 15px 18px;
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .goal-card.finished {
    opacity: 0.78;
  }

  .top-row {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
  }

  .title-block {
    min-width: 0;
    flex: 1;
    display: flex;
    flex-direction: column;
    gap: 3px;
  }

  .title-line {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  h2 {
    margin: 0;
    font-size: 15px;
    font-weight: 600;
    color: var(--text);
    overflow-wrap: anywhere;
  }

  .area-chip,
  .status-chip {
    font-size: 11px;
    font-weight: 500;
    padding: 2px 8px;
    border-radius: 999px;
  }

  .area-chip {
    background: var(--area-bg);
    color: var(--area-text);
  }

  .status-done {
    background: var(--area-bg);
    color: var(--area-text);
  }

  .status-dropped {
    background: var(--surface-hover);
    color: var(--text-muted);
  }

  .summary {
    margin: 0;
    font-size: 13px;
    color: var(--text-secondary);
  }

  .sep {
    margin: 0 5px;
    color: var(--text-muted);
  }

  .top-right {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
  }

  .pace-badge {
    font-size: 11px;
    font-weight: 600;
    padding: 3px 9px;
    border-radius: 999px;
    white-space: nowrap;
  }

  .pace-on_track {
    background: var(--area-bg);
    color: var(--area-text);
  }

  .pace-behind {
    background: var(--proj-0-bg);
    color: var(--warn);
  }

  .pace-over {
    background: var(--danger-soft);
    color: var(--danger);
  }

  .pace-no_data {
    background: var(--surface-hover);
    color: var(--text-muted);
  }

  .bar-row {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  .track {
    flex: 1;
    height: 7px;
    border-radius: 999px;
    background: var(--surface-hover);
    overflow: hidden;
  }

  .fill {
    height: 100%;
    border-radius: 999px;
    transition: width 160ms ease;
  }

  .fill-on_track {
    background: var(--area-border);
  }

  .fill-behind {
    background: var(--proj-0-border);
  }

  .fill-over {
    background: var(--danger);
  }

  .fill-no_data {
    background: var(--border);
  }

  .pct {
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
    min-width: 34px;
    text-align: right;
  }

  .meta-row {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    font-size: 12px;
    color: var(--text-muted);
  }

  .steps {
    list-style: none;
    margin: 0;
    padding: 4px 0 0;
    border-top: 1px solid var(--border-subtle);
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .steps li {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
  }

  .steps label {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 13px;
    color: var(--text);
    cursor: pointer;
    min-width: 0;
    flex: 1;
  }

  .step-title {
    overflow-wrap: anywhere;
  }

  .steps label.done .step-title {
    color: var(--text-muted);
    text-decoration: line-through;
  }

  .step-due {
    font-size: 11px;
    color: var(--text-muted);
    white-space: nowrap;
    flex-shrink: 0;
  }

  .step-due.overdue {
    color: var(--warn);
    font-weight: 500;
  }

  .step-due.done {
    color: var(--text-muted);
    text-decoration: line-through;
  }

  .steps input[type='checkbox'] {
    width: 15px;
    height: 15px;
    margin: 0;
    accent-color: var(--accent);
    cursor: pointer;
  }

  .card-actions {
    display: flex;
    gap: 8px;
    padding-top: 2px;
  }

  .edit-btn {
    height: 30px;
    padding: 0 12px;
    border-radius: 999px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text-secondary);
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;
  }

  .edit-btn:hover:not(:disabled) {
    background: var(--surface-hover);
    color: var(--text);
  }

  .ghost-btn {
    border: none;
    background: transparent;
    padding: 3px 6px;
    border-radius: 6px;
    font-size: 12px;
    font-weight: 500;
    color: var(--accent-text);
    cursor: pointer;
  }

  .ghost-btn.muted {
    color: var(--text-muted);
  }

  .ghost-btn:hover:not(:disabled) {
    background: var(--surface-hover);
  }

  button:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }
</style>
