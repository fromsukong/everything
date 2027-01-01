<script lang="ts">
  let { children } = $props();
</script>

{@render children()}

<style>
  :global(:root) {
    --bg: #f6f5f2;
    --surface: #ffffff;
    --surface-muted: #f1efeb;
    --surface-subtle: #faf9f7;
    --border: #e4e2dc;
    --border-strong: #d2cfc7;
    --text: #1c1917;
    --text-secondary: #57534e;
    --text-muted: #78716c;
    --accent: #047857;
    --accent-hover: #065f46;
    --accent-soft: #ecfdf5;
    --accent-border: #a7f3d0;
    --accent-bar: #10b981;
    --amber: #b45309;
    --amber-soft: #fffbeb;
    --amber-border: #fde68a;
    --amber-bar: #f59e0b;
    --danger: #b91c1c;
    --danger-soft: #fef2f2;
    --danger-border: #fecaca;
    --radius-sm: 6px;
    --radius-md: 10px;
    --radius-lg: 12px;
    --shadow-sm: 0 1px 2px rgba(28, 25, 23, 0.04);
    --shadow-modal: 0 18px 40px rgba(28, 25, 23, 0.16);
    --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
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
    min-height: 100%;
    font-family: 'Noto Sans Thai', system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI',
      sans-serif;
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
  :global(textarea:focus-visible),
  :global(a:focus-visible) {
    outline: 2px solid var(--accent);
    outline-offset: 2px;
  }

  :global(.tabular) {
    font-variant-numeric: tabular-nums;
  }

  :global(.mono) {
    font-family: var(--mono);
  }
</style>
