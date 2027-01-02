<script lang="ts">
  import { page } from '$app/state';
  import { NAV_ITEMS } from '$lib/nav';
</script>

<div class="brand">
  <img class="brand-mark" src="/favicon.svg" alt="" />
  <span class="brand-name">everything</span>
</div>

<nav class="app-nav" aria-label="Pages">
  {#each NAV_ITEMS as item (item.href)}
    <a
      class="nav-link"
      href={item.href}
      aria-current={page.url.pathname === item.href ? 'page' : undefined}
    >
      {item.label}
    </a>
  {/each}
</nav>

<style>
  .brand {
    display: flex;
    align-items: center;
    gap: 9px;
    margin-right: 8px;
    user-select: none;
  }

  .brand-mark {
    width: 30px;
    height: 30px;
    flex-shrink: 0;
  }

  .brand-name {
    font-family: var(--font-display);
    font-size: 18px;
    font-weight: 600;
    letter-spacing: -0.02em;
    color: var(--text);
  }

  .app-nav {
    display: flex;
    align-items: center;
    gap: 2px;
    margin-right: 8px;
    flex-shrink: 0;
  }

  .nav-link {
    padding: 7px 12px;
    border-radius: 999px;
    color: var(--text-secondary);
    font-size: 13px;
    font-weight: 500;
    text-decoration: none;
  }

  .nav-link:hover {
    background: var(--surface-hover);
    color: var(--text);
  }

  .nav-link[aria-current='page'] {
    background: var(--accent-soft);
    color: var(--accent-text);
  }

  .nav-link:focus-visible {
    outline: 2px solid var(--accent);
    outline-offset: 1px;
  }

  @media (max-width: 1159px) {
    .brand-name {
      display: none;
    }

    .brand,
    .app-nav {
      margin-right: 0;
    }

    .nav-link {
      padding-left: 9px;
      padding-right: 9px;
    }
  }

  @media (max-width: 959px) {
    .brand {
      display: none;
    }

    /* Room for the page's own title beside every link in the narrowest desktop window. */
    .app-nav {
      gap: 0;
    }

    .nav-link {
      padding-left: 6px;
      padding-right: 6px;
    }
  }
</style>
