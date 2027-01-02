<script lang="ts">
  import {
    type Habit,
    formatStreak,
    groupIntoWeeks,
    habitRuleText,
    needsNfcTag,
    stateLabel,
  } from '$lib/habits';

  interface Props {
    habit: Habit;
    onEdit: (habit: Habit) => void;
  }

  let { habit, onEdit }: Props = $props();

  const weeks = $derived(groupIntoWeeks(habit.days));
  const rule = $derived(habitRuleText(habit));
  const missingTag = $derived(needsNfcTag(habit));
  const streakLabel = $derived(formatStreak(habit.streak, habit.streakUnit));
  const DAY_LETTERS = ['M', 'T', 'W', 'T', 'F', 'S', 'S'] as const;
</script>

<article class="habit-card">
  <div class="info">
    <div class="title-row">
      <h2>{habit.name}</h2>
      <span class={['kind-badge', `kind-${habit.kind}`]}>{habit.kind}</span>
    </div>
    <p class={['rule', { 'rule-warn': missingTag }]}>{rule}</p>
    <div class="stats tabular">
      <span class="week-stat">
        <strong>{habit.weekDone}</strong> / {habit.perWeek} this week
      </span>
      <span class="sep" aria-hidden="true">·</span>
      <span class={['streak', { active: habit.streak > 0 }]}>
        {streakLabel} streak
      </span>
    </div>
  </div>

  <div class="right">
    <div class="grid-wrap" aria-label={`Last ${habit.days.length} days for ${habit.name}`}>
      <div class="day-axis" aria-hidden="true">
        {#each DAY_LETTERS as letter}
          <span>{letter}</span>
        {/each}
      </div>
      <div class="weeks">
        {#each weeks as week}
          <div class="week-col">
            {#each week as cell}
              {#if cell}
                <span
                  class={['sq', `sq-${cell.state}`]}
                  title={`${cell.date}: ${stateLabel(cell.state)}`}
                  aria-label={`${cell.date}: ${stateLabel(cell.state)}`}
                ></span>
              {:else}
                <span class="sq sq-empty" aria-hidden="true"></span>
              {/if}
            {/each}
          </div>
        {/each}
      </div>
    </div>

    <button type="button" class="edit-btn" onclick={() => onEdit(habit)}>Edit</button>
  </div>
</article>

<style>
  .habit-card {
    background: var(--surface);
    border: 1px solid var(--border-subtle);
    border-radius: 16px;
    padding: 14px 18px;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
  }

  .info {
    min-width: 0;
    flex: 1;
    display: flex;
    flex-direction: column;
    gap: 4px;
  }

  .title-row {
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

  .kind-badge {
    font-size: 10px;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    padding: 2px 7px;
    border-radius: 999px;
    background: var(--surface-hover);
    color: var(--text-muted);
  }

  .kind-nfc {
    background: var(--proj-1-bg);
    color: var(--proj-1-text);
  }

  .kind-workout {
    background: var(--proj-5-bg);
    color: var(--proj-5-text);
  }

  .kind-sleep {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  .kind-steps {
    background: var(--area-bg);
    color: var(--area-text);
  }

  .rule {
    margin: 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .rule-warn {
    color: var(--warn);
    font-weight: 500;
  }

  .stats {
    display: flex;
    align-items: center;
    gap: 6px;
    margin-top: 4px;
    font-size: 12px;
    color: var(--text-muted);
  }

  .week-stat strong {
    color: var(--text);
    font-weight: 600;
  }

  .sep {
    opacity: 0.55;
  }

  .streak.active {
    color: var(--area-text);
    font-weight: 500;
  }

  .right {
    display: flex;
    align-items: center;
    gap: 16px;
    flex-shrink: 0;
  }

  .grid-wrap {
    display: flex;
    align-items: center;
    gap: 5px;
  }

  .day-axis {
    display: grid;
    grid-template-rows: repeat(7, 10px);
    gap: 3px;
    font-size: 8px;
    line-height: 10px;
    color: var(--text-muted);
    align-items: center;
    justify-items: center;
    width: 10px;
    flex-shrink: 0;
  }

  .weeks {
    display: flex;
    gap: 3px;
  }

  .week-col {
    display: grid;
    grid-template-rows: repeat(7, 10px);
    gap: 3px;
  }

  .sq {
    width: 10px;
    height: 10px;
    border-radius: 2.5px;
    display: block;
    box-sizing: border-box;
  }

  .sq-empty {
    background: transparent;
  }

  .sq-done {
    background: var(--area-border);
  }

  .sq-missed {
    background: var(--danger-soft);
    border: 1px solid var(--danger-border);
  }

  .sq-pending {
    background: var(--surface);
    border: 1.5px solid var(--accent);
  }

  .sq-unknown {
    background: var(--strip-bg);
    border: 1px dashed var(--strip-border);
  }

  .sq-before {
    background: var(--border-subtle);
    opacity: 0.45;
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

  .edit-btn:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  @media (max-width: 600px) {
    .habit-card {
      flex-direction: column;
      align-items: flex-start;
    }

    .right {
      width: 100%;
      justify-content: space-between;
    }
  }
</style>
