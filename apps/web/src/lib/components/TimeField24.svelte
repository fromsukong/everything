<script lang="ts">
  import { formatClock24, normalizeClock24, parseClock24, stepClock24 } from '$lib/time';

  interface Props {
    id?: string;
    value: string;
    placeholder?: string;
    required?: boolean;
    ariaLabel?: string;
    invalid?: boolean;
    compact?: boolean;
    onValueChange?: (next: string, meta: { text: string; valid: boolean }) => void;
    onCommit?: (next: string) => void;
    onKeyDown?: (event: KeyboardEvent) => void;
  }

  let {
    id,
    value,
    placeholder = 'HH:mm',
    required = false,
    ariaLabel,
    invalid = false,
    compact = false,
    onValueChange,
    onCommit,
    onKeyDown,
  }: Props = $props();

  let text = $state('');
  let blurredInvalid = $state(false);
  let lastSyncedProp = '';
  let lastEmittedValue = '';
  let hasInitialized = false;

  const trimmed = $derived(text.trim());
  const isInvalid = $derived(invalid || blurredInvalid);

  $effect(() => {
    const incoming = value;
    if (!hasInitialized) {
      hasInitialized = true;
      lastSyncedProp = incoming;
      lastEmittedValue = incoming;
      text = incoming;
      blurredInvalid = false;
      return;
    }
    if (incoming !== lastSyncedProp) {
      lastSyncedProp = incoming;
      if (incoming !== lastEmittedValue) {
        lastEmittedValue = incoming;
        text = incoming;
        blurredInvalid = false;
      }
    }
  });

  export function reset(next = ''): void {
    text = next;
    lastSyncedProp = next;
    lastEmittedValue = next;
    blurredInvalid = false;
  }

  function isTextValid(raw: string): boolean {
    const t = raw.trim();
    if (!t) return !required;
    return parseClock24(t) !== null;
  }

  function emitChange(raw: string, normalized: string, valid: boolean): void {
    lastEmittedValue = normalized;
    onValueChange?.(normalized, { text: raw, valid });
  }

  function handleInput(event: Event & { currentTarget: HTMLInputElement }): void {
    const raw = event.currentTarget.value;
    text = raw;
    const t = raw.trim();
    if (!t) {
      blurredInvalid = false;
      emitChange(raw, '', !required);
      return;
    }
    const normalized = normalizeClock24(t);
    if (normalized !== null) {
      blurredInvalid = false;
      emitChange(raw, normalized, true);
    } else {
      emitChange(raw, '', false);
    }
  }

  function commitCurrent(): boolean {
    const t = text.trim();
    if (!t) {
      if (required) {
        blurredInvalid = true;
        emitChange(text, '', false);
        return false;
      }
      text = '';
      blurredInvalid = false;
      emitChange('', '', true);
      onCommit?.('');
      return true;
    }
    const normalized = normalizeClock24(t);
    if (normalized === null) {
      blurredInvalid = true;
      emitChange(text, '', false);
      return false;
    }
    text = normalized;
    blurredInvalid = false;
    emitChange(normalized, normalized, true);
    onCommit?.(normalized);
    return true;
  }

  function handleKeyDown(event: KeyboardEvent & { currentTarget: HTMLInputElement }): void {
    if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
      event.preventDefault();
      const dir = event.key === 'ArrowUp' ? 1 : -1;
      const t = text.trim();
      if (!t) {
        const next = '09:00';
        text = next;
        blurredInvalid = false;
        emitChange(next, next, true);
        onCommit?.(next);
      } else {
        const mins = parseClock24(t);
        if (mins !== null) {
          const next = formatClock24(stepClock24(mins, dir, 15));
          text = next;
          blurredInvalid = false;
          emitChange(next, next, true);
          onCommit?.(next);
        }
      }
    } else if (event.key === 'Enter') {
      if (isTextValid(text)) {
        commitCurrent();
      } else {
        blurredInvalid = true;
        emitChange(text, '', false);
      }
    }
    onKeyDown?.(event);
  }
</script>

<input
  {id}
  type="text"
  inputmode="numeric"
  autocomplete="off"
  spellcheck="false"
  {placeholder}
  aria-label={ariaLabel}
  aria-invalid={isInvalid ? 'true' : undefined}
  value={text}
  class={['time-field24', 'tabular', { compact, invalid: isInvalid, empty: !trimmed }]}
  oninput={handleInput}
  onblur={commitCurrent}
  onkeydown={handleKeyDown}
/>

<style>
  .time-field24 {
    height: 32px;
    width: 100%;
    min-width: 74px;
    padding: 0 8px;
    border-radius: 8px;
    border: 1px solid var(--border);
    background: var(--surface-subtle);
    color: var(--text);
    font-size: 13px;
    box-sizing: border-box;
  }

  .time-field24.compact {
    height: 30px;
    width: 76px;
    min-width: 76px;
  }

  .time-field24::placeholder {
    color: var(--text-muted);
    font-size: 12px;
  }

  .time-field24:focus {
    outline: 2px solid var(--accent);
    outline-offset: -1px;
    border-color: var(--accent);
  }

  .time-field24.invalid {
    border-color: var(--danger);
    background: var(--danger-soft);
  }

  .time-field24.invalid:focus {
    outline-color: var(--danger);
    border-color: var(--danger);
  }
</style>
