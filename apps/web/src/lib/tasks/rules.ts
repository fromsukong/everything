// Pure task rules, mirroring the Android `TaskRules`, `ChecklistParser` and `DateParser`.
import type { Task, TaskItem } from '@everything/api-contract';
import {
  addDays,
  diffDays,
  formatIsoDateKey,
  formatShortDateLabel,
  parseDateKey,
  weekdayMon0,
} from '../bkk';
import { isTaskGitHubSynced, isTaskOpen } from '../spaces';

export type TaskGroupKey = 'overdue' | 'today' | 'upcoming' | 'undated';

export interface TaskGroup {
  key: TaskGroupKey;
  title: string;
  tasks: Task[];
}

const GROUP_TITLES: Record<TaskGroupKey, string> = {
  overdue: 'Overdue',
  today: 'Today',
  upcoming: 'Upcoming',
  undated: 'No date',
};
const GROUP_ORDER: readonly TaskGroupKey[] = ['overdue', 'today', 'upcoming', 'undated'];

/** Accepts `YYYY-MM-DD` or an RFC3339 instant, which is read as its Bangkok day. */
export function toDateKey(raw: string | null | undefined): string | null {
  const text = raw?.trim();
  if (!text) return null;
  const key = text.length > 10 ? formatIsoDateKey(text) : text;
  return parseDateKey(key) ? key : null;
}

/** The date a task is grouped and sorted by: planned date, falling back to the deadline. */
export function effectiveDate(task: Task): string | null {
  return toDateKey(task.plannedDate) ?? toDateKey(task.dueDate);
}

function groupKeyOf(task: Task, todayKey: string): TaskGroupKey {
  const date = effectiveDate(task);
  if (date === null) return 'undated';
  if (date < todayKey) return 'overdue';
  return date === todayKey ? 'today' : 'upcoming';
}

function createdMs(task: Task): number {
  const ms = Date.parse(task.createdAt ?? task.updatedAt);
  return Number.isNaN(ms) ? 0 : ms;
}

/** Own tasks first, then date, time, priority, and newest first. */
export function compareTasks(a: Task, b: Task): number {
  return (
    Number(isTaskGitHubSynced(a)) - Number(isTaskGitHubSynced(b)) ||
    (effectiveDate(a) ?? '9999-99-99').localeCompare(effectiveDate(b) ?? '9999-99-99') ||
    (a.plannedTime || '99:99').localeCompare(b.plannedTime || '99:99') ||
    a.priority - b.priority ||
    createdMs(b) - createdMs(a) ||
    a.id.localeCompare(b.id)
  );
}

/** Groups open tasks into overdue, today, upcoming and no date; empty groups are dropped. */
export function groupOpenTasks(tasks: readonly Task[], todayKey: string): TaskGroup[] {
  const sorted = [...tasks].sort(compareTasks);
  return GROUP_ORDER.map((key) => ({
    key,
    title: GROUP_TITLES[key],
    tasks: sorted.filter((task) => groupKeyOf(task, todayKey) === key),
  })).filter((group) => group.tasks.length > 0);
}

/** Most recently completed first. */
export function sortDoneTasks(tasks: readonly Task[]): Task[] {
  const when = (task: Task): number => {
    const ms = Date.parse(task.completedAt ?? task.updatedAt);
    return Number.isNaN(ms) ? 0 : ms;
  };
  return [...tasks].sort((a, b) => when(b) - when(a) || a.id.localeCompare(b.id));
}

export interface TaskSection {
  key: string;
  title: string;
  tasks: Task[];
}

/**
 * The sections a task list shows for the tasks of one space. GitHub issues, which only a
 * project holds, get their own section after the date groups.
 */
export function taskSections(
  tasks: readonly Task[],
  view: 'open' | 'done',
  todayKey: string,
): TaskSection[] {
  if (view === 'done') {
    const done = sortDoneTasks(tasks.filter((task) => task.status === 'done'));
    return done.length > 0 ? [{ key: 'done', title: 'Done', tasks: done }] : [];
  }
  const open = tasks.filter(isTaskOpen);
  const own = open.filter((task) => !isTaskGitHubSynced(task));
  const issues = open.filter(isTaskGitHubSynced).sort(compareTasks);
  return [
    ...groupOpenTasks(own, todayKey),
    ...(issues.length > 0 ? [{ key: 'github', title: 'GitHub issues', tasks: issues }] : []),
  ];
}

const WEEKDAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] as const;

export function relativeDateLabel(dateKey: string, todayKey: string): string {
  const diff = diffDays(todayKey, dateKey);
  if (diff === -1) return 'yesterday';
  if (diff === 0) return 'today';
  if (diff === 1) return 'tomorrow';
  if (diff >= 2 && diff <= 6) return WEEKDAYS[weekdayMon0(dateKey)] ?? dateKey;
  const date = parseDateKey(dateKey);
  if (!date) return dateKey;
  const label = `${date.day} ${formatShortDateLabel(dateKey).split(' ')[0]}`;
  return dateKey.slice(0, 4) === todayKey.slice(0, 4) ? label : `${label} ${date.year}`;
}

export interface TaskMetaLine {
  text: string;
  warn: boolean;
}

/** The row's second line, for example `planned Fri · deadline 3 Feb · 14:00 · 2 of 5`. */
export function taskMetaLine(task: Task, todayKey: string): TaskMetaLine | null {
  if (task.status === 'done') {
    const done = toDateKey(task.completedAt);
    return done ? { text: `done ${relativeDateLabel(done, todayKey)}`, warn: false } : null;
  }
  const parts: string[] = [];
  const planned = toDateKey(task.plannedDate);
  if (planned && planned !== todayKey) parts.push(`planned ${relativeDateLabel(planned, todayKey)}`);
  const due = toDateKey(task.dueDate);
  if (due) parts.push(`deadline ${relativeDateLabel(due, todayKey)}`);
  if (task.plannedTime) parts.push(task.plannedTime);
  if (task.items.length > 0) {
    parts.push(`${task.items.filter((item) => item.done).length} of ${task.items.length}`);
  }
  if (task.repeat) parts.push(`repeats ${task.repeat}`);
  if (parts.length === 0) return null;
  const late = (planned !== null && planned < todayKey) || (due !== null && due < todayKey);
  return { text: parts.join(' · '), warn: late };
}

export function issueBadge(task: Task): string | null {
  if (!isTaskGitHubSynced(task)) return null;
  const match = /#([^#]+)$/.exec(task.externalId ?? '');
  return match ? `#${match[1]}` : 'GitHub';
}

// ---- Quick add ----

const LIST_MARKER_RE = /^[-*•]\s+/;

function cleanItem(raw: string): string {
  return raw.trim().replace(LIST_MARKER_RE, '').trim().slice(0, 200);
}

/** One checklist item per non-blank line of pasted text. */
export function splitItemLines(raw: string): string[] {
  return raw
    .split(/[\r\n]+/)
    .map(cleanItem)
    .filter((item) => item.length > 0);
}

/**
 * Reads `groceries: milk, eggs` as a title plus checklist items. The colon must follow a
 * non-digit and precede whitespace, so times and URLs are left alone.
 */
export function parseChecklistDraft(raw: string): { title: string; items: string[] } | null {
  const colon = /(?<=[^\d]):(?=\s)/.exec(raw);
  if (!colon) return null;
  const title = raw.slice(0, colon.index).trim();
  const rest = raw.slice(colon.index + 1);
  if (!title || !/[,\r\n]/.test(rest)) return null;
  const items = rest
    .split(/[,\r\n]+/)
    .map(cleanItem)
    .filter((item) => item.length > 0);
  return items.length > 0 ? { title, items } : null;
}

const ENGLISH_DAY_RE =
  /(?<![A-Za-z])(today|tomorrow|monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)(?![A-Za-z])/i;
const THAI_DAYS: readonly [string, number][] = [
  ['พรุ่งนี้', 1],
  ['วันนี้', 0],
];
const DAY_PREFIXES = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'];

function resolveEnglishDay(token: string, todayKey: string): string {
  if (token === 'today') return todayKey;
  if (token === 'tomorrow') return addDays(todayKey, 1);
  const target = DAY_PREFIXES.indexOf(token.slice(0, 3));
  const ahead = (target - weekdayMon0(todayKey) + 7) % 7;
  return addDays(todayKey, ahead === 0 ? 7 : ahead);
}

/** Takes the first day word (`today`, `fri`, `พรุ่งนี้`, …) out of a title. */
export function parseTitleDate(
  raw: string,
  todayKey: string,
): { title: string; date: string | null } {
  const matches: { start: number; length: number; date: string }[] = [];
  const english = ENGLISH_DAY_RE.exec(raw);
  if (english) {
    matches.push({
      start: english.index,
      length: english[0].length,
      date: resolveEnglishDay(english[0].toLowerCase(), todayKey),
    });
  }
  for (const [token, offset] of THAI_DAYS) {
    const start = raw.indexOf(token);
    if (start >= 0) matches.push({ start, length: token.length, date: addDays(todayKey, offset) });
  }
  const first = matches.sort((a, b) => a.start - b.start)[0];
  if (!first) return { title: raw.trim(), date: null };
  const stripped = `${raw.slice(0, first.start)} ${raw.slice(first.start + first.length)}`
    .replace(/\s{2,}/g, ' ')
    .trim();
  return { title: stripped || raw.trim(), date: first.date };
}

export interface QuickAddDraft {
  title: string;
  plannedDate: string | null;
  items: string[];
}

/** What typing `raw` creates; an explicitly picked plan date wins over a day word. */
export function parseQuickAdd(
  raw: string,
  todayKey: string,
  pickedDate: string | null = null,
): QuickAddDraft | null {
  const text = raw.trim();
  if (!text) return null;
  const checklist = parseChecklistDraft(text);
  const parsed = parseTitleDate(checklist?.title ?? text, todayKey);
  return {
    title: parsed.title.slice(0, 300),
    plannedDate: pickedDate ?? parsed.date,
    items: checklist?.items ?? [],
  };
}

/** Suggestions not already on the checklist, case-insensitively, in server order. */
export function filterSuggestions(
  suggestions: readonly { title: string }[],
  items: readonly TaskItem[],
  limit = 8,
): string[] {
  const seen = new Set(items.map((item) => item.title.trim().toLowerCase()));
  const out: string[] = [];
  for (const { title } of suggestions) {
    const norm = title.trim().toLowerCase();
    if (!norm || seen.has(norm)) continue;
    seen.add(norm);
    out.push(title);
    if (out.length >= limit) break;
  }
  return out;
}
