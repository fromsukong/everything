<script lang="ts">
  import type { CalendarView } from '@everything/api-contract';

  let calendarView = $state<CalendarView>('macro');

  const projects = [
    { name: 'Brand Site', meta: 'Active · Public', state: 'ok' },
    { name: 'Client Work', meta: 'Active · Eng role', state: 'ok' },
    { name: 'Side Project', meta: 'Idle · Review', state: 'warn' },
    { name: 'Everything', meta: 'v1 · Building', state: 'ok' },
  ];
</script>

<main class="shell">
  <header class="topbar">
    <div>
      <h1>everything</h1>
      <p class="muted">Single Svelte 5 SPA — live Tailscale-only server, shared by Tauri desktop & browser</p>
    </div>
    <div class="segmented" role="tablist" aria-label="Calendar view">
      <button
        type="button"
        class={{ active: calendarView === 'macro' }}
        onclick={() => (calendarView = 'macro')}
      >
        Macro (Key)
      </button>
      <button
        type="button"
        class={{ active: calendarView === 'micro' }}
        onclick={() => (calendarView = 'micro')}
      >
        Micro (Actual)
      </button>
    </div>
  </header>

  <section class="grid">
    <article class="card">
      <h2>Calendar ({calendarView})</h2>
      <p class="muted">
        {#if calendarView === 'macro'}
          Shows Work (collapsible), Personal, Family, Holidays, and planned blocks.
        {:else}
          Overlays Detailed Hour + Linux, Android, and wearable actual telemetry.
        {/if}
      </p>
    </article>

    <article class="card">
      <h2>Active PARA Projects (demo)</h2>
      <ul>
        {#each projects as project (project.name)}
          <li>
            <strong>{project.name}</strong>
            <span class="muted">{project.meta}</span>
          </li>
        {/each}
      </ul>
    </article>
  </section>
</main>

<style>
  .shell {
    max-width: 960px;
    margin: 0 auto;
    padding: 24px;
    display: flex;
    flex-direction: column;
    gap: 16px;
  }
  .topbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
    flex-wrap: wrap;
  }
  h1 {
    margin: 0;
    font-size: 20px;
  }
  h2 {
    margin: 0 0 8px;
    font-size: 14px;
  }
  .muted {
    margin: 0;
    color: #57534e;
    font-size: 13px;
  }
  .segmented {
    display: inline-flex;
    background: #e7e5e4;
    border-radius: 8px;
    padding: 3px;
    gap: 3px;
  }
  button {
    border: none;
    background: transparent;
    padding: 6px 12px;
    border-radius: 6px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    color: #57534e;
  }
  button.active {
    background: #ffffff;
    color: #1c1917;
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
    gap: 12px;
  }
  .card {
    background: #ffffff;
    border: 1px solid #e7e5e4;
    border-radius: 10px;
    padding: 16px;
  }
  ul {
    list-style: none;
    padding: 0;
    margin: 0;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }
  li {
    display: flex;
    justify-content: space-between;
    font-size: 13px;
  }
</style>
