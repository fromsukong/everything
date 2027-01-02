import { describe, expect, test } from 'bun:test';
import { type ParaItem, ParaItemSchema, type Task, TaskSchema } from '@everything/api-contract';
import { ApiError } from '../src/lib/api';
import {
  PARA_TABS,
  canAddTask,
  childrenOf,
  createRequest,
  draftError,
  draftFromItem,
  editRequest,
  initialOf,
  isReviewDue,
  itemsOfType,
  newDraft,
  paraWriteError,
  parentChoices,
  parseRepos,
  periodEditRequest,
  slugFromTitle,
  statusLabel,
} from '../src/lib/para';
import { filterTasksForSpace } from '../src/lib/spaces';
import { taskSections } from '../src/lib/tasks/rules';

function para(id: string, overrides: Partial<ParaItem> = {}): ParaItem {
  return ParaItemSchema.parse({
    id,
    slug: id,
    title: `Title ${id}`,
    type: 'project',
    status: 'active',
    parentId: null,
    role: null,
    driveFolderId: null,
    githubRepos: [],
    obsidianPath: null,
    reviewCadenceDays: 14,
    lastActivityAt: null,
    createdAt: '2027-01-01T00:00:00+00:00',
    updatedAt: '2027-01-01T00:00:00+00:00',
    ...overrides,
  });
}

function task(id: string, overrides: Partial<Task> = {}): Task {
  return TaskSchema.parse({
    id,
    title: 'Invented task',
    notes: null,
    status: 'todo',
    priority: 3,
    estimateMinutes: null,
    paraItemId: null,
    dueDate: null,
    rev: 1,
    updatedAt: '2027-01-01T00:00:00+00:00',
    ...overrides,
  });
}

describe('PARA tabs', () => {
  test('uses the Android wording and order', () => {
    expect(PARA_TABS.map((tab) => tab.label)).toEqual([
      'Projects',
      'Areas',
      'Resources',
      'Archive',
    ]);
  });

  test('groups by type and keeps the server order', () => {
    const items = [
      para('b'),
      para('area', { type: 'area' }),
      para('a'),
      para('old', { type: 'archive', status: 'archived', originalType: 'project' }),
      // An archived status alone does not move an item, as on the phone.
      para('parked', { status: 'archived' }),
    ];
    expect(itemsOfType(items, 'project').map((item) => item.id)).toEqual(['b', 'a', 'parked']);
    expect(itemsOfType(items, 'area').map((item) => item.id)).toEqual(['area']);
    expect(itemsOfType(items, 'resource')).toEqual([]);
    expect(itemsOfType(items, 'archive').map((item) => item.id)).toEqual(['old']);
  });

  test('labels only items that are not active', () => {
    expect(statusLabel(para('a'))).toBeNull();
    expect(statusLabel(para('a', { status: 'paused' }))).toBe('paused');
  });

  test('takes the first character for the badge, including non-Latin ones', () => {
    expect(initialOf('  garden')).toBe('G');
    expect(initialOf('สวน')).toBe('ส');
    expect(initialOf('')).toBe('?');
  });
});

describe('what belongs to an item', () => {
  const items = [
    para('p1'),
    para('p2'),
    para('home', { type: 'area' }),
    para('child', { parentId: 'p1' }),
    para('grandchild', { parentId: 'child' }),
    para('old', { type: 'archive', status: 'archived' }),
  ];
  const tasks = [
    task('own', { paraItemId: 'p1' }),
    task('issue', {
      paraItemId: 'p1',
      externalSource: 'github',
      externalId: 'example/repo#3',
      externalUrl: 'https://github.com/example/repo/issues/3',
    }),
    task('closed', {
      paraItemId: 'p1',
      status: 'done',
      externalSource: 'github',
      completedAt: '2027-01-02T03:00:00+00:00',
    }),
    task('other', { paraItemId: 'p2' }),
    task('loose'),
  ];
  const ofP1 = filterTasksForSpace(tasks, { kind: 'project', projectId: 'p1' }, items);

  test('open tasks are only its own, with GitHub issues in their own section', () => {
    const sections = taskSections(ofP1, 'open', '2027-01-02');
    expect(sections.map((s) => [s.title, s.tasks.map((t) => t.id)])).toEqual([
      ['No date', ['own']],
      ['GitHub issues', ['issue']],
    ]);
  });

  test('done tasks include closed issues', () => {
    const sections = taskSections(ofP1, 'done', '2027-01-02');
    expect(sections.map((s) => [s.title, s.tasks.map((t) => t.id)])).toEqual([
      ['Done', ['closed']],
    ]);
  });

  test('mirrored issues stay out of Personal and All, even in an area', () => {
    const inArea = task('area-issue', { paraItemId: 'home', externalSource: 'GitHub' });
    for (const kind of ['personal', 'all'] as const) {
      const shown = filterTasksForSpace([...tasks, inArea], { kind }, items);
      expect(shown.filter((t) => t.externalSource)).toEqual([]);
    }
  });

  test('lists sub-items and never offers an item or its descendants as parent', () => {
    expect(childrenOf(items, 'p1').map((item) => item.id)).toEqual(['child']);
    const p1 = items[0] as ParaItem;
    expect(parentChoices(items, p1).map((item) => item.id)).toEqual(['p2', 'home']);
    expect(parentChoices(items, null).map((item) => item.id)).not.toContain('old');
  });

  test('keeps an archived current parent in the choices', () => {
    const child = para('c', { parentId: 'old' });
    expect(parentChoices([...items, child], child).map((item) => item.id)).toContain('old');
  });

  test('offers adding a task to live projects and areas only', () => {
    expect(canAddTask(para('a'))).toBe(true);
    expect(canAddTask(para('a', { type: 'area' }))).toBe(true);
    expect(canAddTask(para('a', { type: 'resource' }))).toBe(false);
    expect(canAddTask(para('a', { type: 'archive', status: 'archived' }))).toBe(false);
  });
});

describe('review due', () => {
  const now = Date.parse('2027-01-20T00:00:00Z');

  test('counts from the last review, then activity, then creation', () => {
    expect(isReviewDue(para('a'), now)).toBe(true);
    expect(isReviewDue(para('a', { lastReviewedAt: '2027-01-10T00:00:00+00:00' }), now)).toBe(
      false,
    );
    expect(isReviewDue(para('a', { lastActivityAt: '2027-01-19T00:00:00+00:00' }), now)).toBe(
      false,
    );
    expect(isReviewDue(para('a', { reviewCadenceDays: 30 }), now)).toBe(false);
  });

  test('is never due for done or archived items', () => {
    expect(isReviewDue(para('a', { status: 'done' }), now)).toBe(false);
    expect(isReviewDue(para('a', { type: 'archive', status: 'archived' }), now)).toBe(false);
  });
});

describe('form rules', () => {
  test('makes a slug the server accepts', () => {
    expect(slugFromTitle('Café garden: phase 2!', 'abcdef12-0000')).toBe('cafe-garden-phase-2');
    expect(slugFromTitle('สวนหลังบ้าน', 'abcdef12-0000')).toBe('item-abcdef12');
  });

  test('refuses repositories the issue sync would choke on', () => {
    expect(parseRepos('example/one, example/two\nexample/one')).toEqual({
      repos: ['example/one', 'example/two'],
      invalid: [],
    });
    expect(parseRepos('example https://github.com/example/one a/..').invalid).toEqual([
      'example',
      'https://github.com/example/one',
      'a/..',
    ]);
  });

  test('says what is wrong before sending', () => {
    const good = { ...newDraft('project'), title: 'Garden', slug: 'garden' };
    expect(draftError(good)).toBeNull();
    expect(draftError({ ...good, title: '  ' })).not.toBeNull();
    expect(draftError({ ...good, slug: 'has space' })).not.toBeNull();
    expect(draftError({ ...good, reviewDays: '0' })).not.toBeNull();
    expect(draftError({ ...good, repos: 'nope' })).not.toBeNull();
  });

  test('never creates straight into Archive', () => {
    expect(newDraft('archive').type).toBe('project');
  });

  test('creates with the id chosen by the form and leaves empty fields out', () => {
    const draft = { ...newDraft('area'), title: ' Garden ', slug: 'garden' };
    expect(createRequest('id-1', draft)).toEqual({
      id: 'id-1',
      slug: 'garden',
      title: 'Garden',
      type: 'area',
      status: 'active',
      reviewCadenceDays: 14,
    });
  });

  test('an edit sends only what changed, over the newest copy', () => {
    const opened = para('a', { title: 'Old title', role: 'Owner', githubRepos: ['example/one'] });
    const draft = { ...draftFromItem(opened), reviewDays: '7', role: '', repos: '' };
    // Renamed and paused elsewhere while the form was open.
    const latest = { ...opened, title: 'Renamed elsewhere', status: 'paused' as const };
    expect(editRequest(latest, draftFromItem(opened), draft)).toEqual({
      id: 'a',
      slug: 'a',
      title: 'Renamed elsewhere',
      type: 'project',
      role: '',
      reviewCadenceDays: 7,
      githubRepos: [],
    });
  });

  test('validates, sets, keeps, and clears project startDate and targetDate', () => {
    const badRange = {
      ...newDraft('project'),
      title: 'Launch',
      slug: 'launch',
      startDate: '2027-04-01',
      targetDate: '2027-03-01',
    };
    expect(draftError(badRange)).not.toBeNull();

    const created = createRequest('p-new', {
      ...badRange,
      targetDate: '2027-06-14',
    });
    expect(created.startDate).toBe('2027-04-01');
    expect(created.targetDate).toBe('2027-06-14');

    const item = para('proj', {
      title: 'Alpha',
      role: 'Lead',
      startDate: '2027-01-01',
      targetDate: '2027-03-14',
    });
    const opened = draftFromItem(item);
    const editTitleOnly = editRequest(item, opened, { ...opened, title: 'Alpha 2' });
    expect('startDate' in editTitleOnly).toBe(false);
    expect('targetDate' in editTitleOnly).toBe(false);

    const cleared = editRequest(item, opened, { ...opened, targetDate: '' });
    expect('targetDate' in cleared).toBe(true);
    expect(cleared.targetDate).toBeNull();
    expect('startDate' in cleared).toBe(false);

    const periodOnly = periodEditRequest(item, {
      startDate: '2027-03-15',
      targetDate: '2027-06-14',
    });
    expect(periodOnly).toEqual({
      id: 'proj',
      slug: 'proj',
      title: 'Alpha',
      type: 'project',
      startDate: '2027-03-15',
      targetDate: '2027-06-14',
    });

    const periodCleared = periodEditRequest(item, { startDate: '', targetDate: '' });
    expect(periodCleared).toEqual({
      id: 'proj',
      slug: 'proj',
      title: 'Alpha',
      type: 'project',
      startDate: null,
      targetDate: null,
    });
  });

  test('reports 403 edits with the plain device message', () => {
    expect(paraWriteError(new ApiError(403, 'Forbidden'))).toBe(
      "This device isn't allowed to edit projects yet.",
    );
  });
});
