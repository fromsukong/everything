<script lang="ts">
  import type { HTMLInputAttributes } from 'svelte/elements';

  interface Props extends Omit<HTMLInputAttributes, 'type' | 'value' | 'class'> {
    type: 'date' | 'time';
    value: string;
  }

  let { type, value, ...rest }: Props = $props();
</script>

<!-- WebKit draws an empty picker as a greyed-out today or 12:30, which reads as a set value. -->
<span class="picker">
  <input {...rest} {type} {value} class={['tabular', { empty: !value }]} />
  <span class="unset" aria-hidden="true">Not set</span>
</span>

<style>
  .picker {
    position: relative;
    display: inline-flex;
  }

  input {
    height: 30px;
    padding: 0 8px;
    border: 1px solid var(--border);
    border-radius: 8px;
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
  }

  input[type='date'] {
    min-width: 118px;
  }

  input[type='time'] {
    min-width: 88px;
  }

  .unset {
    display: none;
    position: absolute;
    left: 9px;
    top: 50%;
    transform: translateY(-50%);
    color: var(--text-muted);
    font-size: 12px;
    pointer-events: none;
  }

  input.empty:not(:focus):not(:focus-within)::-webkit-datetime-edit {
    opacity: 0;
  }

  input.empty:not(:focus):not(:focus-within) + .unset {
    display: block;
  }
</style>
