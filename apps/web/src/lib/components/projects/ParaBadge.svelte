<script lang="ts">
  import type { ParaItem } from '@everything/api-contract';
  import { initialOf } from '$lib/para';
  import { activeProjectsOf, projectColorIndex } from '$lib/spaces';

  interface Props {
    item: ParaItem;
    items: ParaItem[];
  }

  let { item, items }: Props = $props();

  // The same colour the calendar gives this project.
  const color = $derived(projectColorIndex(item.id, activeProjectsOf(items)));
</script>

<span
  class="badge"
  aria-hidden="true"
  style={`background: var(--proj-${color}-bg); color: var(--proj-${color}-text); border-color: var(--proj-${color}-border);`}
>
  {initialOf(item.title)}
</span>

<style>
  .badge {
    width: 24px;
    height: 24px;
    flex-shrink: 0;
    display: grid;
    place-items: center;
    border: 1px solid;
    border-radius: var(--radius-md);
    font-size: 12px;
    font-weight: 600;
    line-height: 1;
  }
</style>
