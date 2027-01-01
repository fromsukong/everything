<script lang="ts">
  let { children } = $props();
</script>

{@render children()}

<style>
  :global(body) {
    margin: 0;
    font-family: 'Noto Sans Thai', system-ui, -apple-system, sans-serif;
    background: #f8f7f4;
    color: #1c1917;
  }
</style>
