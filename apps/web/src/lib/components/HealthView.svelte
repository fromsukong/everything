<script lang="ts">
  import type { HealthSummary } from '@everything/api-contract';
  import type { LogSleepPayload, LogWeightPayload } from '../api';
  import {
    formatMinutes,
    formatShortDate,
    formatWeight,
    shortDayLabel,
    toDatetimeLocalValue,
    toRfc3339Local,
  } from '../format';

  interface Props {
    health: HealthSummary | null;
    canWrite: boolean;
    onLogSleep: (input: LogSleepPayload) => Promise<boolean>;
    onLogWeight: (input: LogWeightPayload) => Promise<boolean>;
  }

  let { health, canWrite, onLogSleep, onLogWeight }: Props = $props();

  const defaultWake = new Date();
  defaultWake.setSeconds(0, 0);
  const defaultBed = new Date(defaultWake.getTime() - 8 * 3_600_000);

  let startLocal = $state(toDatetimeLocalValue(defaultBed));
  let endLocal = $state(toDatetimeLocalValue(defaultWake));
  let sleepError = $state<string | null>(null);
  let savingSleep = $state(false);

  let weightInput = $state('');
  let measuredLocal = $state(toDatetimeLocalValue(defaultWake));
  let weightError = $state<string | null>(null);
  let savingWeight = $state(false);

  const targetSleepMinutes = $derived(health?.targetSleepMinutes ?? 480);
  const sleepNights = $derived.by(() => {
    const nights = health?.sleepNights ?? [];
    return [...nights]
      .sort((a, b) => a.sleepDate.localeCompare(b.sleepDate))
      .slice(-14);
  });
  const maxSleepMinutes = $derived(
    Math.max(
      targetSleepMinutes + 90,
      ...sleepNights.map((night) => night.durationMinutes),
    ),
  );
  const sleepBars = $derived(
    sleepNights.map((night) => ({
      ...night,
      pct: Math.min(100, Math.max(4, Math.round((night.durationMinutes / maxSleepMinutes) * 100))),
      meetsGoal: night.durationMinutes >= targetSleepMinutes,
    })),
  );
  const targetLinePct = $derived(Math.round((targetSleepMinutes / maxSleepMinutes) * 100));
  const avgSleepMinutes = $derived.by(() => {
    if (sleepNights.length === 0) {
      return null;
    }
    const sum = sleepNights.reduce((acc, night) => acc + night.durationMinutes, 0);
    return Math.round(sum / sleepNights.length);
  });

  const weightHistory = $derived.by(() => {
    const entries = health?.weightHistory ?? [];
    return [...entries].sort((a, b) => a.measuredAt.localeCompare(b.measuredAt));
  });
  const latestWeight = $derived(
    health?.latestWeight ?? weightHistory[weightHistory.length - 1] ?? null,
  );
  const sparkline = $derived.by(() => {
    if (weightHistory.length === 0) {
      return null;
    }
    const width = 320;
    const height = 84;
    const padX = 10;
    const padY = 12;
    const values = weightHistory.map((entry) => entry.valueNum);
    const min = Math.min(...values);
    const max = Math.max(...values);
    const span = max - min;
    const points = weightHistory.map((entry, idx) => {
      const x =
        weightHistory.length === 1
          ? width / 2
          : padX + (idx / (weightHistory.length - 1)) * (width - padX * 2);
      const y =
        span === 0
          ? height / 2
          : height - padY - ((entry.valueNum - min) / span) * (height - padY * 2);
      return {
        id: entry.id,
        x,
        y,
        value: entry.valueNum,
        label: `${formatShortDate(entry.measuredAt)}: ${formatWeight(entry.valueNum)} ${entry.unit}`,
      };
    });
    const polyline = points.map((pt) => `${pt.x.toFixed(1)},${pt.y.toFixed(1)}`).join(' ');
    return { width, height, min, max, points, polyline };
  });

  async function handleSleepSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    sleepError = null;
    const startIso = toRfc3339Local(startLocal);
    const endIso = toRfc3339Local(endLocal);
    if (!startIso || !endIso) {
      sleepError = 'Enter valid bedtime and wake-up timestamps.';
      return;
    }
    const diffMs = Date.parse(endIso) - Date.parse(startIso);
    if (Number.isNaN(diffMs) || diffMs <= 0) {
      sleepError = 'Wake-up time must be after bedtime.';
      return;
    }
    if (diffMs > 24 * 3_600_000) {
      sleepError = 'Sleep duration cannot exceed 24 hours.';
      return;
    }
    savingSleep = true;
    try {
      await onLogSleep({ startIso, endIso });
    } finally {
      savingSleep = false;
    }
  }

  async function handleWeightSubmit(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    weightError = null;
    const valueNum = Number(weightInput);
    if (!Number.isFinite(valueNum) || valueNum <= 0 || valueNum > 500) {
      weightError = 'Enter a weight between 0.1 and 500 kg.';
      return;
    }
    const measuredAt = toRfc3339Local(measuredLocal);
    if (!measuredAt) {
      weightError = 'Enter a valid measurement time.';
      return;
    }
    savingWeight = true;
    try {
      const ok = await onLogWeight({ valueNum, measuredAt });
      if (ok) {
        weightInput = '';
      }
    } finally {
      savingWeight = false;
    }
  }
</script>

<div class="health-grid">
  <section class="card chart-card" aria-label="14-day sleep history">
    <div class="card-head">
      <div>
        <h2>Sleep (last 14 nights)</h2>
        <p class="muted">
          Target {formatMinutes(targetSleepMinutes)} dashed line
          {#if avgSleepMinutes !== null}
            · avg <strong class="tabular">{formatMinutes(avgSleepMinutes)}</strong>
          {/if}
        </p>
      </div>
      {#if health?.latestSleep}
        <span
          class={[
            'status-pill tabular',
            {
              'pill-ok': health.latestSleep.durationMinutes >= targetSleepMinutes,
              'pill-warn': health.latestSleep.durationMinutes < targetSleepMinutes,
            },
          ]}
        >
          Latest: {formatMinutes(health.latestSleep.durationMinutes)}
        </span>
      {/if}
    </div>

    {#if sleepNights.length === 0}
      <p class="empty">No sleep nights logged yet. Record last night below.</p>
    {:else}
      <div class="bar-chart-wrap">
        <div class="bars-area">
          <div class="target-line" style={`bottom: ${targetLinePct}%`}>
            <span class="target-label tabular">{formatMinutes(targetSleepMinutes)}</span>
          </div>
          <div
            class="bar-grid"
            style={`grid-template-columns: repeat(${sleepBars.length}, minmax(0, 1fr))`}
          >
            {#each sleepBars as night (night.id)}
              <div
                class="bar-slot"
                title={`${night.sleepDate}: ${formatMinutes(night.durationMinutes)} (${night.source})`}
              >
                <div
                  class={['bar', { 'bar-ok': night.meetsGoal, 'bar-warn': !night.meetsGoal }]}
                  style={`height: ${night.pct}%`}
                ></div>
              </div>
            {/each}
          </div>
        </div>
        <div
          class="bar-labels-grid"
          style={`grid-template-columns: repeat(${sleepBars.length}, minmax(0, 1fr))`}
        >
          {#each sleepBars as night (night.id)}
            <div class="bar-label-col">
              <span class="bar-day">{shortDayLabel(night.sleepDate)}</span>
              <span class="bar-date tabular">{night.sleepDate.slice(8)}</span>
            </div>
          {/each}
        </div>
      </div>
    {/if}
  </section>

  <section class="card form-card" aria-label="Log sleep manually">
    <h2>Log sleep</h2>
    <p class="muted">Local time is converted to RFC3339 with your timezone offset.</p>
    <form class="stack-form" onsubmit={handleSleepSubmit}>
      <div class="field">
        <label for="sleep-start">Bedtime</label>
        <input
          id="sleep-start"
          type="datetime-local"
          bind:value={startLocal}
          disabled={!canWrite || savingSleep}
          required
        />
      </div>
      <div class="field">
        <label for="sleep-end">Wake-up</label>
        <input
          id="sleep-end"
          type="datetime-local"
          bind:value={endLocal}
          disabled={!canWrite || savingSleep}
          required
        />
      </div>
      {#if sleepError}
        <p class="form-error" role="alert">{sleepError}</p>
      {/if}
      <button type="submit" class="primary-btn" disabled={!canWrite || savingSleep}>
        {savingSleep ? 'Saving…' : 'Save sleep entry'}
      </button>
    </form>
  </section>

  <section class="card chart-card" aria-label="Weight trend">
    <div class="card-head">
      <div>
        <h2>Weight trend</h2>
        <p class="muted tabular">{weightHistory.length} recorded {weightHistory.length === 1 ? 'entry' : 'entries'}</p>
      </div>
      {#if latestWeight}
        <strong class="latest-weight tabular">
          {formatWeight(latestWeight.valueNum)} <span>{latestWeight.unit}</span>
        </strong>
      {/if}
    </div>

    {#if sparkline}
      <div class="sparkline-wrap">
        <svg
          class="sparkline"
          viewBox={`0 0 ${sparkline.width} ${sparkline.height}`}
          role="img"
          aria-label="Weight trend sparkline"
        >
          <polyline
            fill="none"
            stroke="#047857"
            stroke-width="2.2"
            stroke-linejoin="round"
            stroke-linecap="round"
            points={sparkline.polyline}
          />
          {#each sparkline.points as pt (pt.id)}
            <circle cx={pt.x} cy={pt.y} r="3.4" fill="#ffffff" stroke="#047857" stroke-width="2">
              <title>{pt.label}</title>
            </circle>
          {/each}
        </svg>
        <div class="spark-bounds muted tabular">
          <span>Min {formatWeight(sparkline.min)} kg</span>
          <span>Max {formatWeight(sparkline.max)} kg</span>
        </div>
      </div>
    {:else}
      <p class="empty">No weight history yet. Log your first reading beside this card.</p>
    {/if}
  </section>

  <section class="card form-card" aria-label="Log weight manually">
    <h2>Log weight</h2>
    <p class="muted">Stored in kilograms with <span class="mono">source: manual</span>.</p>
    <form class="stack-form" onsubmit={handleWeightSubmit}>
      <div class="field">
        <label for="weight-kg">Weight (kg)</label>
        <input
          id="weight-kg"
          type="number"
          step="0.1"
          min="1"
          max="500"
          bind:value={weightInput}
          placeholder="70.0"
          disabled={!canWrite || savingWeight}
          required
        />
      </div>
      <div class="field">
        <label for="weight-at">Measured at</label>
        <input
          id="weight-at"
          type="datetime-local"
          bind:value={measuredLocal}
          disabled={!canWrite || savingWeight}
          required
        />
      </div>
      {#if weightError}
        <p class="form-error" role="alert">{weightError}</p>
      {/if}
      <button type="submit" class="primary-btn" disabled={!canWrite || savingWeight}>
        {savingWeight ? 'Saving…' : 'Save weight entry'}
      </button>
    </form>
  </section>
</div>

<style>
  .health-grid {
    display: grid;
    grid-template-columns: minmax(0, 1.8fr) minmax(260px, 1fr);
    gap: 16px;
  }

  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    padding: 18px;
    box-shadow: var(--shadow-sm);
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-width: 0;
  }

  .card-head {
    display: flex;
    justify-content: space-between;
    align-items: flex-start;
    gap: 10px;
    flex-wrap: wrap;
  }

  h2 {
    margin: 0;
    font-size: 14px;
    font-weight: 700;
  }

  .muted {
    margin: 2px 0 0;
    font-size: 12px;
    color: var(--text-muted);
  }

  .status-pill {
    font-size: 12px;
    font-weight: 600;
    padding: 3px 9px;
    border-radius: 999px;
    border: 1px solid var(--border);
  }

  .pill-ok {
    background: var(--accent-soft);
    border-color: var(--accent-border);
    color: var(--accent);
  }

  .pill-warn {
    background: var(--amber-soft);
    border-color: var(--amber-border);
    color: var(--amber);
  }

  .empty {
    margin: 18px 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .bar-chart-wrap {
    padding-top: 12px;
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .bars-area {
    position: relative;
    height: 152px;
  }

  .target-line {
    position: absolute;
    left: 0;
    right: 0;
    border-top: 1.5px dashed var(--text-muted);
    opacity: 0.65;
    pointer-events: none;
    z-index: 2;
  }

  .target-label {
    position: absolute;
    right: 0;
    top: -16px;
    font-size: 10px;
    font-weight: 600;
    color: var(--text-secondary);
    background: var(--surface);
    padding: 0 4px;
  }

  .bar-grid {
    display: grid;
    gap: 6px;
    height: 100%;
    align-items: end;
  }

  .bar-slot {
    height: 100%;
    width: 100%;
    display: flex;
    align-items: flex-end;
    justify-content: center;
    z-index: 1;
  }

  .bar-labels-grid {
    display: grid;
    gap: 6px;
  }

  .bar-label-col {
    display: flex;
    flex-direction: column;
    align-items: center;
    line-height: 1.15;
  }

  .bar {
    width: 72%;
    max-width: 28px;
    border-radius: 4px 4px 1px 1px;
    transition: height 180ms ease;
  }

  .bar-ok {
    background: var(--accent-bar);
  }

  .bar-warn {
    background: var(--amber-bar);
  }

  .bar-day {
    font-size: 10px;
    color: var(--text-muted);
  }

  .bar-date {
    font-size: 10px;
    color: var(--text-secondary);
    font-weight: 600;
  }

  .latest-weight {
    font-size: 22px;
    font-weight: 700;
  }

  .latest-weight span {
    font-size: 13px;
    font-weight: 500;
    color: var(--text-secondary);
  }

  .sparkline-wrap {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .sparkline {
    width: 100%;
    height: 92px;
    background: var(--surface-subtle);
    border: 1px solid var(--border);
    border-radius: var(--radius-md);
  }

  .spark-bounds {
    display: flex;
    justify-content: space-between;
    font-size: 11px;
  }

  .stack-form {
    display: flex;
    flex-direction: column;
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

  input {
    border: 1px solid var(--border-strong);
    background: var(--surface-subtle);
    border-radius: var(--radius-sm);
    padding: 8px 10px;
    font-size: 13px;
  }

  input:disabled {
    opacity: 0.6;
    cursor: not-allowed;
  }

  .form-error {
    margin: 0;
    font-size: 12px;
    color: var(--danger);
  }

  .primary-btn {
    border: 1px solid var(--accent);
    background: var(--accent);
    color: #ffffff;
    border-radius: var(--radius-sm);
    padding: 9px 14px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    margin-top: 2px;
  }

  .primary-btn:hover:not(:disabled) {
    background: var(--accent-hover);
  }

  .primary-btn:disabled {
    opacity: 0.5;
    cursor: not-allowed;
  }

  @media (max-width: 880px) {
    .health-grid {
      grid-template-columns: 1fr;
    }
  }
</style>
