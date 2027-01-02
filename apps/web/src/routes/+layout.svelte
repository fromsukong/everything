<script lang="ts">
  let { children } = $props();
</script>

{@render children()}

<style>
  :global(:root) {
    color-scheme: light dark;
    --bg: #faf7f0;
    --surface: #ffffff;
    --surface-hover: #f3eee3;
    --surface-subtle: #f3eee3;
    --border: #e4dccb;
    --border-subtle: #e4dccb;
    --text: #1c1917;
    --text-secondary: #57534e;
    --text-muted: #57534e;
    --primary-btn: #1c1917;
    --primary-btn-hover: #292524;
    --primary-btn-text: #fafafa;
    --accent: #c2410c;
    --accent-hover: #9a3412;
    --accent-on: #ffffff;
    --accent-soft: #fff7ed;
    --accent-text: #9a3412;
    --now-color: #c2410c;
    --success: #166534;
    --warn: #92400e;
    --info: #0369a1;
    --danger: #b91c1c;
    --danger-soft: #fef2f2;
    --danger-border: #fecaca;
    --chart-1: #2563eb;
    --chart-2: #0f766e;
    --chart-3: #7c3aed;
    --chart-4: #be185d;
    --chart-5: #c2410c;
    --radius-sm: 6px;
    --radius-md: 10px;
    --radius-lg: 12px;
    --radius-xl: 16px;
    --shadow-sm: none;
    --shadow-popover: 0 4px 16px rgba(28, 25, 23, 0.08), 0 1px 2px rgba(28, 25, 23, 0.05);

    --block-bg: #fff7ed;
    --block-border: #c2410c;
    --block-text: #9a3412;
    --area-bg: #f0fdf4;
    --area-border: #166534;
    --area-text: #166534;

    --proj-0-bg: #fffbeb;
    --proj-0-border: #92400e;
    --proj-0-text: #92400e;
    --proj-1-bg: #f5f3ff;
    --proj-1-border: #7c3aed;
    --proj-1-text: #5b21b6;
    --proj-2-bg: #f0f9ff;
    --proj-2-border: #0369a1;
    --proj-2-text: #075985;
    --proj-3-bg: #fef2f2;
    --proj-3-border: #b91c1c;
    --proj-3-text: #991b1b;
    --proj-4-bg: #f0fdfa;
    --proj-4-border: #0f766e;
    --proj-4-text: #115e59;
    --proj-5-bg: #fdf2f8;
    --proj-5-border: #be185d;
    --proj-5-text: #9d174d;

    --strip-bg: #f3eee3;
    --strip-border: #e4dccb;
    --strip-text: #57534e;
    --font-sans: 'IBM Plex Sans Thai', system-ui, -apple-system, sans-serif;
    --font-display: 'Aleo', 'IBM Plex Sans Thai', Georgia, serif;
    --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  }

  @media (prefers-color-scheme: dark) {
    :global(:root) {
      --bg: #0a0a0a;
      --surface: #171717;
      --surface-hover: #262626;
      --surface-subtle: #262626;
      --border: #262626;
      --border-subtle: #262626;
      --text: #fafafa;
      --text-secondary: #a1a1a1;
      --text-muted: #a1a1a1;
      --primary-btn: #e5e5e5;
      --primary-btn-hover: #fafafa;
      --primary-btn-text: #171717;
      --accent: #ea580c;
      --accent-hover: #f97316;
      --accent-on: #0a0a0a;
      --accent-soft: #341409;
      --accent-text: #fb923c;
      --now-color: #ea580c;
      --success: #4ade80;
      --warn: #fbbf24;
      --info: #38bdf8;
      --danger: #ff6467;
      --danger-soft: rgba(255, 100, 103, 0.14);
      --danger-border: rgba(255, 100, 103, 0.35);
      --chart-1: #60a5fa;
      --chart-2: #2dd4bf;
      --chart-3: #a78bfa;
      --chart-4: #f472b6;
      --chart-5: #ea580c;
      --shadow-sm: none;
      --shadow-popover: 0 8px 24px rgba(0, 0, 0, 0.45), 0 0 0 1px #262626;

      --block-bg: #341409;
      --block-border: #ea580c;
      --block-text: #fdba74;
      --area-bg: rgba(74, 222, 128, 0.14);
      --area-border: #4ade80;
      --area-text: #86efac;

      --proj-0-bg: rgba(251, 191, 36, 0.15);
      --proj-0-border: #fbbf24;
      --proj-0-text: #fde68a;
      --proj-1-bg: rgba(167, 139, 250, 0.16);
      --proj-1-border: #a78bfa;
      --proj-1-text: #ddd6fe;
      --proj-2-bg: rgba(56, 189, 248, 0.15);
      --proj-2-border: #38bdf8;
      --proj-2-text: #bae6fd;
      --proj-3-bg: rgba(255, 100, 103, 0.16);
      --proj-3-border: #ff6467;
      --proj-3-text: #fecaca;
      --proj-4-bg: rgba(45, 212, 191, 0.15);
      --proj-4-border: #2dd4bf;
      --proj-4-text: #99f6e4;
      --proj-5-bg: rgba(244, 114, 182, 0.16);
      --proj-5-border: #f472b6;
      --proj-5-text: #fbcfe8;

      --strip-bg: #262626;
      --strip-border: #3a3a3a;
      --strip-text: #a1a1a1;
    }
  }

  :global(*),
  :global(*::before),
  :global(*::after) {
    box-sizing: border-box;
  }

  :global(html),
  :global(body) {
    margin: 0;
    padding: 0;
    height: 100%;
    overflow: hidden;
    font-family: var(--font-sans);
    font-size: 14px;
    background: var(--bg);
    color: var(--text);
    -webkit-font-smoothing: antialiased;
    text-rendering: optimizeLegibility;
  }

  :global(button),
  :global(input),
  :global(select),
  :global(textarea) {
    font: inherit;
    color: inherit;
  }

  :global(button:focus-visible),
  :global(input:focus-visible),
  :global(select:focus-visible),
  :global(textarea:focus-visible) {
    outline: 2px solid var(--accent);
    outline-offset: 1px;
  }

  :global(.tabular) {
    font-variant-numeric: tabular-nums;
  }

  :global(.mono) {
    font-family: var(--mono);
  }
</style>
