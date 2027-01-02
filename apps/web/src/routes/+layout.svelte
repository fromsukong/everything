<script lang="ts">
  let { children } = $props();
</script>

{@render children()}

<style>
  :global(:root) {
    color-scheme: light dark;
    --bg: #f8f9fa;
    --surface: #ffffff;
    --surface-hover: #f1f3f4;
    --surface-subtle: #f8f9fa;
    --border: #dadce0;
    --border-subtle: #e8eaed;
    --text: #1f1f1f;
    --text-secondary: #444746;
    --text-muted: #5f6368;
    --accent: #1a73e8;
    --accent-hover: #1765cc;
    --accent-soft: #e8f0fe;
    --accent-text: #1967d2;
    --now-color: #ea4335;
    --warn: #a15c00;
    --danger: #c5221f;
    --danger-soft: #fce8e6;
    --danger-border: #f6aea9;
    --shadow-sm: 0 1px 2px rgba(60, 64, 67, 0.14), 0 1px 3px 1px rgba(60, 64, 67, 0.08);
    --shadow-popover: 0 8px 28px rgba(60, 64, 67, 0.2), 0 1px 4px rgba(60, 64, 67, 0.12);

    --block-bg: #e8f0fe;
    --block-border: #1a73e8;
    --block-text: #174ea6;
    --area-bg: #e6f4ea;
    --area-border: #188038;
    --area-text: #137333;

    --proj-0-bg: #fef7e0;
    --proj-0-border: #f9ab00;
    --proj-0-text: #8a5300;
    --proj-1-bg: #f3e8fd;
    --proj-1-border: #9334e6;
    --proj-1-text: #681da8;
    --proj-2-bg: #e4f7fb;
    --proj-2-border: #12b5cb;
    --proj-2-text: #007b83;
    --proj-3-bg: #fce8e6;
    --proj-3-border: #d93025;
    --proj-3-text: #a50e0e;
    --proj-4-bg: #e6f4ea;
    --proj-4-border: #1e8e3e;
    --proj-4-text: #137333;
    --proj-5-bg: #feefe3;
    --proj-5-border: #e8710a;
    --proj-5-text: #b06000;

    --strip-bg: rgba(95, 99, 104, 0.08);
    --strip-border: rgba(95, 99, 104, 0.24);
    --strip-text: #5f6368;
    --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  }

  @media (prefers-color-scheme: dark) {
    :global(:root) {
      --bg: #1b1b1e;
      --surface: #131314;
      --surface-hover: #28292c;
      --surface-subtle: #1e1f22;
      --border: #3c4043;
      --border-subtle: #2c2d30;
      --text: #e3e3e3;
      --text-secondary: #c4c7c5;
      --text-muted: #9aa0a6;
      --accent: #8ab4f8;
      --accent-hover: #aecbfa;
      --accent-soft: rgba(138, 180, 248, 0.16);
      --accent-text: #aecbfa;
      --now-color: #f28b82;
      --warn: #fdc69c;
      --danger: #f28b82;
      --danger-soft: rgba(242, 139, 130, 0.15);
      --danger-border: rgba(242, 139, 130, 0.4);
      --shadow-sm: 0 1px 3px rgba(0, 0, 0, 0.45);
      --shadow-popover: 0 12px 32px rgba(0, 0, 0, 0.55), 0 1px 4px rgba(0, 0, 0, 0.35);

      --block-bg: rgba(138, 180, 248, 0.2);
      --block-border: #8ab4f8;
      --block-text: #d2e3fc;
      --area-bg: rgba(129, 201, 149, 0.18);
      --area-border: #81c995;
      --area-text: #ceead6;

      --proj-0-bg: rgba(253, 214, 99, 0.16);
      --proj-0-border: #fdd663;
      --proj-0-text: #fde293;
      --proj-1-bg: rgba(197, 138, 249, 0.18);
      --proj-1-border: #c58af9;
      --proj-1-text: #e9d2fd;
      --proj-2-bg: rgba(120, 217, 236, 0.16);
      --proj-2-border: #78d9ec;
      --proj-2-text: #cbf0f8;
      --proj-3-bg: rgba(242, 139, 130, 0.16);
      --proj-3-border: #f28b82;
      --proj-3-text: #fad2cf;
      --proj-4-bg: rgba(129, 201, 149, 0.16);
      --proj-4-border: #81c995;
      --proj-4-text: #ceead6;
      --proj-5-bg: rgba(252, 173, 112, 0.16);
      --proj-5-border: #fcad70;
      --proj-5-text: #fdc69c;

      --strip-bg: rgba(154, 160, 166, 0.12);
      --strip-border: rgba(154, 160, 166, 0.28);
      --strip-text: #9aa0a6;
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
    font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Noto Sans Thai',
      sans-serif;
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
