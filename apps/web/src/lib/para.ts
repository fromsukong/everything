// Pure PARA rules for the Projects page. The tabs, their wording and the status label mirror
// the Android `ParaScreen`; "review due" mirrors the server's stale rule (`today/service.rs`).
import type { ParaItem, ParaStatus, ParaType } from '@everything/api-contract';
import { ApiError, type UpsertParaRequest } from './api';
import { DAY_MS } from './bkk';

export const PARA_TABS: readonly { type: ParaType; label: string; singular: string }[] = [
  { type: 'project', label: 'Projects', singular: 'Project' },
  { type: 'area', label: 'Areas', singular: 'Area' },
  { type: 'resource', label: 'Resources', singular: 'Resource' },
  { type: 'archive', label: 'Archive', singular: 'Archive' },
];

export function singularOf(type: ParaType): string {
  return PARA_TABS.find((tab) => tab.type === type)?.singular ?? type;
}

/** The items under one tab, in the order the server sent them. */
export function itemsOfType(items: readonly ParaItem[], type: ParaType): ParaItem[] {
  return items.filter((item) => item.type === type);
}

/** Shown beside a title; an active item needs no label. */
export function statusLabel(item: ParaItem): string | null {
  return item.status === 'active' ? null : item.status;
}

export function initialOf(title: string): string {
  return ([...title.trim()][0] ?? '?').toUpperCase();
}

export function childrenOf(items: readonly ParaItem[], id: string): ParaItem[] {
  return items.filter((item) => item.parentId === id);
}

export function isReviewDue(item: ParaItem, nowMs = Date.now()): boolean {
  if (item.type === 'archive' || item.status === 'archived' || item.status === 'done') return false;
  const since = item.lastReviewedAt ?? item.lastActivityAt ?? item.createdAt ?? item.updatedAt;
  const ms = Date.parse(since);
  return !Number.isNaN(ms) && nowMs - ms > item.reviewCadenceDays * DAY_MS;
}

/** Tasks can be added to live projects and areas, as the phone's block sheet offers them. */
export function canAddTask(item: ParaItem): boolean {
  return (item.type === 'project' || item.type === 'area') && item.status !== 'archived';
}

/** Items that can be picked as a parent: not itself, nothing below it, and nothing archived. */
export function parentChoices(
  items: readonly ParaItem[],
  self: ParaItem | null,
): ParaItem[] {
  const below = new Set<string>(self ? [self.id] : []);
  for (let grew = self !== null; grew; ) {
    grew = false;
    for (const item of items) {
      if (item.parentId && below.has(item.parentId) && !below.has(item.id)) {
        below.add(item.id);
        grew = true;
      }
    }
  }
  return items.filter(
    (item) => !below.has(item.id) && (item.type !== 'archive' || item.id === self?.parentId),
  );
}

/** A slug the server accepts; a title with no ASCII letters or digits falls back to the id. */
export function slugFromTitle(title: string, id: string): string {
  const slug = title
    .normalize('NFKD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .slice(0, 80)
    .replace(/^-+|-+$/g, '');
  return slug || `item-${id.slice(0, 8)}`;
}

const REPO_PART_RE = /^[A-Za-z0-9._-]+$/;

/**
 * Splits typed repositories and applies the `ev issues sync` rule (`owner/name`): one bad
 * entry on an active item stops the whole sync, so it is refused here.
 */
export function parseRepos(text: string): { repos: string[]; invalid: string[] } {
  const repos: string[] = [];
  const invalid: string[] = [];
  for (const entry of text.split(/[\s,]+/).filter(Boolean)) {
    const parts = entry.split('/');
    const valid =
      parts.length === 2 &&
      parts.every((part) => REPO_PART_RE.test(part) && part !== '.' && part !== '..');
    if (!valid) invalid.push(entry);
    else if (!repos.includes(entry)) repos.push(entry);
  }
  return { repos, invalid };
}

/** The create and edit form, as typed. */
export interface ParaDraft {
  title: string;
  slug: string;
  type: ParaType;
  status: ParaStatus;
  /** Empty means no parent. */
  parentId: string;
  role: string;
  reviewDays: string;
  repos: string;
  obsidianPath: string;
  startDate: string;
  targetDate: string;
}

export function newDraft(type: ParaType): ParaDraft {
  return {
    title: '',
    slug: '',
    type: type === 'archive' ? 'project' : type,
    status: 'active',
    parentId: '',
    role: '',
    reviewDays: '14',
    repos: '',
    obsidianPath: '',
    startDate: '',
    targetDate: '',
  };
}

export function draftFromItem(item: ParaItem): ParaDraft {
  return {
    title: item.title,
    slug: item.slug,
    type: item.type,
    status: item.status,
    parentId: item.parentId ?? '',
    role: item.role ?? '',
    reviewDays: String(item.reviewCadenceDays),
    repos: item.githubRepos.join('\n'),
    obsidianPath: item.obsidianPath ?? '',
    startDate: item.startDate ?? '',
    targetDate: item.targetDate ?? '',
  };
}

/** What the server (or the issue sync) would refuse, said before sending. */
export function draftError(draft: ParaDraft): string | null {
  const title = draft.title.trim();
  if (!title) return 'Give it a title.';
  if ([...title].length > 200) return 'The title can be at most 200 characters.';
  if (!/^[A-Za-z0-9_-]{1,120}$/.test(draft.slug.trim())) {
    return 'The slug can only use letters A–Z, digits, “-” and “_” (1 to 120 characters).';
  }
  const days = Number(draft.reviewDays);
  if (!Number.isInteger(days) || days < 1 || days > 3650) {
    return 'Review every 1 to 3650 days.';
  }
  const { invalid } = parseRepos(draft.repos);
  if (invalid.length > 0) return `Write repositories as owner/name, not “${invalid[0]}”.`;
  const start = draft.startDate.trim();
  const target = draft.targetDate.trim();
  if (start && target && target < start) {
    return 'Target date must be on or after the start date.';
  }
  return null;
}

/** `id` is chosen when the form opens, so saving twice cannot create two items. */
export function createRequest(id: string, draft: ParaDraft): UpsertParaRequest {
  const role = draft.role.trim();
  const obsidianPath = draft.obsidianPath.trim();
  const startDate = draft.startDate.trim();
  const targetDate = draft.targetDate.trim();
  const { repos } = parseRepos(draft.repos);
  return {
    id,
    slug: draft.slug.trim(),
    title: draft.title.trim(),
    type: draft.type,
    status: draft.status,
    reviewCadenceDays: Number(draft.reviewDays),
    ...(draft.parentId ? { parentId: draft.parentId } : {}),
    ...(role ? { role } : {}),
    ...(repos.length > 0 ? { githubRepos: repos } : {}),
    ...(obsidianPath ? { obsidianPath } : {}),
    ...(startDate ? { startDate } : {}),
    ...(targetDate ? { targetDate } : {}),
  };
}

/**
 * PARA has no revision check, so only the fields changed since the form opened are laid over
 * the newest copy of the item. The server cannot remove a parent once one is set.
 */
export function editRequest(
  latest: ParaItem,
  opened: ParaDraft,
  draft: ParaDraft,
): UpsertParaRequest {
  const changed = (key: keyof ParaDraft): boolean => draft[key].trim() !== opened[key].trim();
  const nextStart = draft.startDate.trim();
  const nextTarget = draft.targetDate.trim();
  return {
    id: latest.id,
    slug: latest.slug,
    title: changed('title') ? draft.title.trim() : latest.title,
    type: changed('type') ? draft.type : latest.type,
    ...(changed('status') ? { status: draft.status } : {}),
    ...(changed('parentId') && draft.parentId ? { parentId: draft.parentId } : {}),
    ...(changed('role') ? { role: draft.role.trim() } : {}),
    ...(changed('reviewDays') ? { reviewCadenceDays: Number(draft.reviewDays) } : {}),
    ...(changed('repos') ? { githubRepos: parseRepos(draft.repos).repos } : {}),
    ...(changed('obsidianPath') ? { obsidianPath: draft.obsidianPath.trim() } : {}),
    ...(changed('startDate') ? { startDate: nextStart || null } : {}),
    ...(changed('targetDate') ? { targetDate: nextTarget || null } : {}),
  };
}

/** Updates only a project's period (`startDate` / `targetDate`), leaving all other fields untouched. */
export function periodEditRequest(
  latest: ParaItem,
  next: { startDate: string; targetDate: string },
): UpsertParaRequest {
  const start = next.startDate.trim();
  const target = next.targetDate.trim();
  const prevStart = (latest.startDate ?? '').trim();
  const prevTarget = (latest.targetDate ?? '').trim();
  return {
    id: latest.id,
    slug: latest.slug,
    title: latest.title,
    type: latest.type,
    ...(start !== prevStart ? { startDate: start || null } : {}),
    ...(target !== prevTarget ? { targetDate: target || null } : {}),
  };
}

/** Why a PARA write did not go through. Saving again is safe: the id is the same. */
export function paraWriteError(error: unknown): string {
  if (!(error instanceof ApiError)) return 'Something went wrong. Check the list before trying again.';
  if (error.isForbidden) {
    return "This device isn't allowed to edit projects yet.";
  }
  if (error.isConflict) {
    return `The server refused it (${error.message}). If the slug is already used, choose another one.`;
  }
  if (error.isNetwork) return `${error.message} Trying again is safe.`;
  return `${error.message} (HTTP ${error.status}). Nothing was saved.`;
}

export function paraReadError(error: unknown): string {
  if (!(error instanceof ApiError)) return 'The server sent something this app cannot read.';
  if (error.isForbidden) {
    return 'Your token lacks read:para. On the server run everything-server grant-scope <token-name> read:para.';
  }
  if (error.status === 401) return 'The server did not accept this token. Check it under Server.';
  return error.isNetwork ? error.message : `${error.message} (HTTP ${error.status}).`;
}

export function itemTasksError(error: unknown): string {
  if (error instanceof ApiError && error.isForbidden) {
    return 'Your token lacks read:tasks. On the server run everything-server grant-scope <token-name> read:tasks.';
  }
  if (error instanceof ApiError && error.isNetwork) {
    return `${error.message} Anything shown here is the last copy.`;
  }
  return error instanceof ApiError ? `${error.message} (HTTP ${error.status}).` : 'Failed to load tasks.';
}
