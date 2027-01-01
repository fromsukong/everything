<script lang="ts">
  import type { CalendarEvent, CalendarView, ParaItem } from '@everything/api-contract';
  import { formatDayHeading, formatLocalDayKey, formatTimeRange } from '../format';

  interface Props {
    view: CalendarView;
    events: CalendarEvent[];
    paraItems: ParaItem[];
    loading: boolean;
    onChangeView: (view: CalendarView) => void;
  }

  let { view, events, paraItems, loading, onChangeView }: Props = $props();

  const paraTitleById = $derived.by(() => {
    const map = new Map<string, string>();
    for (const item of paraItems) {
      map.set(item.id, item.title);
    }
    return map;
  });

  const groupedByDay = $derived.by(() => {
    const map = new Map<string, (CalendarEvent & { paraTitle: string | undefined })[]>();
    const sorted = [...events].sort((a, b) => a.startIso.localeCompare(b.startIso));
    for (const event of sorted) {
      const key = event.allDay ? event.startIso.slice(0, 10) : formatLocalDayKey(event.startIso);
      const enriched = {
        ...event,
        paraTitle: event.paraItemId ? paraTitleById.get(event.paraItemId) : undefined,
      };
      const bucket = map.get(key);
      if (bucket) {
        bucket.push(enriched);
      } else {
        map.set(key, [enriched]);
      }
    }
    return Array.from(map.entries()).map(([dayKey, dayEvents]) => ({
      dayKey,
      dayEvents,
    }));
  });

  function sourceLabel(source: CalendarEvent['source']): string {
    switch (source) {
      case 'google':
        return 'Google';
      case 'plan':
        return 'Plan';
      case 'actual_linux':
        return 'Linux';
      case 'actual_android':
        return 'Android';
      case 'actual_health':
        return 'Health';
    }
  }
</script>

<div class="calendar-stack">
  <div class="calendar-toolbar">
    <div class="segmented" role="tablist" aria-label="Calendar layer view">
      <button
        type="button"
        role="tab"
        aria-selected={view === 'macro'}
        class={{ active: view === 'macro' }}
        onclick={() => onChangeView('macro')}
      >
        Macro (Key)
      </button>
      <button
        type="button"
        role="tab"
        aria-selected={view === 'micro'}
        class={{ active: view === 'micro' }}
        onclick={() => onChangeView('micro')}
      >
        Micro (Actual)
      </button>
    </div>
    <p class="muted">
      {#if view === 'macro'}
        Key schedule layer: external calendars and planned time blocks.
      {:else}
        Actual telemetry layer: Linux, Android, and wearable sessions.
      {/if}
    </p>
  </div>

  {#if loading}
    <div class="card empty-state">Loading {view} events…</div>
  {:else if groupedByDay.length === 0}
    <div class="card empty-state">
      <h2>No {view} calendar events yet</h2>
      <p class="muted">
        Google Calendar sync isn’t connected yet. Once your server polls Google Calendar via
        <span class="mono">syncToken</span> or ingests device activity, events will appear here
        grouped by day (<span class="mono">Asia/Bangkok</span>).
      </p>
    </div>
  {:else}
    {#each groupedByDay as group (group.dayKey)}
      <section class="day-group" aria-label={formatDayHeading(group.dayKey)}>
        <h2 class="day-heading">{formatDayHeading(group.dayKey)}</h2>
        <div class="card events-card">
          {#each group.dayEvents as event (event.id)}
            <article class="event-row">
              <div class="time-col tabular">
                {formatTimeRange(event.startIso, event.endIso, event.allDay)}
              </div>
              <div class="event-body">
                <div class="event-title">{event.title || '(Untitled event)'}</div>
                <div class="event-meta">
                  <span class={`layer-badge layer-${event.layer}`}>{event.layer}</span>
                  <span class="meta-pill">{sourceLabel(event.source)}</span>
                  <span class="meta-pill">{event.calendarSummary}</span>
                  {#if event.paraTitle}
                    <span class="meta-pill">{event.paraTitle}</span>
                  {/if}
                </div>
              </div>
            </article>
          {/each}
        </div>
      </section>
    {/each}
  {/if}
</div>

<style>
  .calendar-stack {
    display: flex;
    flex-direction: column;
    gap: 16px;
  }

  .calendar-toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    flex-wrap: wrap;
    gap: 12px;
  }

  .segmented {
    display: inline-flex;
    background: var(--surface-muted);
    padding: 3px;
    border-radius: 8px;
    gap: 3px;
    border: 1px solid var(--border);
  }

  .segmented button {
    border: none;
    background: transparent;
    padding: 6px 12px;
    border-radius: 6px;
    font-size: 13px;
    font-weight: 600;
    color: var(--text-secondary);
    cursor: pointer;
  }

  .segmented button.active {
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-sm);
  }

  .muted {
    margin: 0;
    font-size: 13px;
    color: var(--text-muted);
  }

  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: var(--radius-lg);
    box-shadow: var(--shadow-sm);
  }

  .empty-state {
    padding: 28px 22px;
    text-align: center;
    display: flex;
    flex-direction: column;
    gap: 8px;
    align-items: center;
  }

  .empty-state h2 {
    margin: 0;
    font-size: 15px;
  }

  .empty-state p {
    max-width: 520px;
  }

  .day-group {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .day-heading {
    margin: 0;
    font-size: 13px;
    font-weight: 700;
    color: var(--text-secondary);
    letter-spacing: 0.01em;
  }

  .events-card {
    padding: 4px 16px;
  }

  .event-row {
    display: flex;
    gap: 14px;
    padding: 12px 0;
    border-top: 1px solid var(--border);
    align-items: flex-start;
  }

  .event-row:first-child {
    border-top: none;
  }

  .time-col {
    width: 96px;
    flex-shrink: 0;
    font-size: 12px;
    font-weight: 600;
    color: var(--text-secondary);
    padding-top: 2px;
  }

  .event-body {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 5px;
  }

  .event-title {
    font-size: 14px;
    font-weight: 500;
    word-break: break-word;
  }

  .event-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    align-items: center;
  }

  .layer-badge {
    font-size: 10px;
    font-weight: 700;
    text-transform: uppercase;
    letter-spacing: 0.04em;
    padding: 2px 7px;
    border-radius: 999px;
  }

  .layer-macro {
    background: var(--accent-soft);
    border: 1px solid var(--accent-border);
    color: var(--accent);
  }

  .layer-micro {
    background: var(--amber-soft);
    border: 1px solid var(--amber-border);
    color: var(--amber);
  }

  .meta-pill {
    font-size: 11px;
    background: var(--surface-muted);
    color: var(--text-secondary);
    padding: 2px 7px;
    border-radius: 999px;
  }

  @media (max-width: 560px) {
    .event-row {
      flex-direction: column;
      gap: 4px;
    }

    .time-col {
      width: auto;
    }
  }
</style>
