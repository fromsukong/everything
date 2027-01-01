import { describe, expect, test } from 'bun:test';
import {
  BodyMetricSchema,
  CalendarEventSchema,
  CalendarSourceSchema,
  ExternalTaskUpsertSchema,
  HealthSummarySchema,
  MCP_TOOL_NAMES,
  MoneyNotificationSchema,
  MoneyNotificationsListResponseSchema,
  MoneyNotificationsPostResponseSchema,
  MoneyNotificationsPostSchema,
  MoneyStatementDetailResponseSchema,
  MoneyStatementMetaResponseSchema,
  MoneyStatementPostSchema,
  MoneyStatementsListResponseSchema,
  MoneySummarySchema,
  PARA_DRIVE_ROOT_ID_ENV,
  ParaItemSchema,
  SleepLogInputSchema,
  SleepNightSchema,
  TaskCreateSchema,
  TaskSchema,
  TodaySummarySchema,
  TokenScopeSchema,
  WeightLogInputSchema,
} from '@everything/api-contract';
import captured from './fixtures/server-responses.json';

describe('api-contract', () => {
  test('PARA_DRIVE_ROOT_ID_ENV names the runtime env var without hardcoding an ID', () => {
    expect(PARA_DRIVE_ROOT_ID_ENV).toBe('PARA_DRIVE_ROOT_ID');
  });

  test('CalendarSourceSchema and TokenScopeSchema match active values', () => {
    expect(CalendarSourceSchema.parse('actual_health')).toBe('actual_health');
    expect(TokenScopeSchema.parse('ingest:device')).toBe('ingest:device');
    expect(TokenScopeSchema.parse('write:health')).toBe('write:health');
    expect(TokenScopeSchema.parse('read:money')).toBe('read:money');
    expect(TokenScopeSchema.parse('write:money')).toBe('write:money');
    expect(() => TokenScopeSchema.parse('ingest:webhook')).toThrow();
  });

  test('MCP_TOOL_NAMES matches the exact tools/list returned by everything-server', () => {
    const serverNames = captured.mcpTools.result.tools.map((tool: { name: string }) => tool.name);
    expect(serverNames).toEqual([...MCP_TOOL_NAMES]);
  });

  test('parses captured PARA and calendar responses from the real server', () => {
    const paraItems = ParaItemSchema.array().parse(captured.paraList.items);
    expect(paraItems.length).toBeGreaterThanOrEqual(5);
    const paraOne = ParaItemSchema.parse(captured.paraOne.item);
    expect(paraOne.slug).toBe('everything');

    const events = CalendarEventSchema.array().parse(captured.calendarEvents.events);
    expect(events.length).toBe(1);
    expect(events[0]?.source).toBe('google');
  });

  test('parses captured task responses and validates default status and limits', () => {
    const createdTask = TaskSchema.parse(captured.taskCreated.task);
    expect(createdTask.status).toBe('inbox');

    const fetchedTask = TaskSchema.parse(captured.taskOne.task);
    expect(fetchedTask.status).toBe('done');
    expect(captured.taskCompleted.status).toBe('done');

    const defaultTasks = TaskSchema.array().parse(captured.taskListDefault.tasks);
    expect(defaultTasks.every((t) => t.status !== 'done' && t.status !== 'archived')).toBe(true);

    const allTasks = TaskSchema.array().parse(captured.taskListAll.tasks);
    expect(allTasks.some((t) => t.status === 'done')).toBe(true);

    const syncedTasks = TaskSchema.array().parse(captured.syncExternal.tasks);
    expect(syncedTasks[0]?.externalSource).toBe('github');

    const createDefaults = TaskCreateSchema.parse({ title: 'Follow up' });
    expect(createDefaults.status).toBe('inbox');
    expect(
      TaskCreateSchema.parse({
        id: '11111111-2222-4333-8444-555555555555',
        title: 'With UUID',
        notes: 'a'.repeat(8000),
      }).notes?.length,
    ).toBe(8000);
    expect(() => TaskCreateSchema.parse({ id: 'bad-id', title: 'Bad UUID' })).toThrow();

    const upsert = ExternalTaskUpsertSchema.parse({
      externalSource: 'github',
      externalId: 'example-org/example-repo#7',
      externalUrl: 'https://github.com/example-org/example-repo/issues/7',
      title: 'Ship daily loop',
      notes: 'b'.repeat(8000),
      priority: 1,
      paraItemId: 'para-sample-project',
    });
    expect(upsert.status).toBe('todo');
    expect(() =>
      ExternalTaskUpsertSchema.parse({
        externalSource: 'github',
        externalId: 'example-org/example-repo#7',
        externalUrl: 'not-a-url',
        title: 'Bad url',
      }),
    ).toThrow();
  });

  test('parses captured health and today responses including nullable health', () => {
    const sleepPost = SleepNightSchema.parse(captured.sleepPost.sleepNight);
    expect(sleepPost.napMinutes).toBe(0);

    const sleepList = SleepNightSchema.array().parse(captured.sleepList.sleepNights);
    expect(sleepList[0]?.napMinutes).toBe(30);

    const weightPost = BodyMetricSchema.parse(captured.weightPost.metric);
    expect(weightPost.unit).toBe('kg');
    BodyMetricSchema.array().parse(captured.weightList.weightHistory);

    const healthSummary = HealthSummarySchema.parse(captured.healthSummary);
    expect(healthSummary.targetSleepMinutes).toBe(480);

    const todayFull = TodaySummarySchema.parse(captured.todayFull);
    expect(todayFull.health).not.toBeNull();
    expect(todayFull.health?.targetSleepMinutes).toBe(480);

    expect(captured.todayNoHealth.health).toBeNull();
    const todayNoHealth = TodaySummarySchema.parse(captured.todayNoHealth);
    expect(todayNoHealth.todayDateBkk).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(todayNoHealth.health.sleepNights).toEqual([]);
    expect(todayNoHealth.health.weightHistory).toEqual([]);

    const sleepInput = SleepLogInputSchema.parse({
      startIso: '2026-12-30T16:30:00Z',
      endIso: '2026-12-31T00:00:00Z',
      awakeMinutes: 10,
      externalId: 'session-1',
    });
    expect(sleepInput.deviceId).toBe('manual');
    expect(sleepInput.source).toBe('manual');

    const weightInput = WeightLogInputSchema.parse({
      weightKg: 70.5,
      externalId: 'w-1',
    });
    expect(weightInput.unit).toBe('kg');
    expect(() => WeightLogInputSchema.parse({ weightKg: 19.9 })).toThrow();
    expect(() => WeightLogInputSchema.parse({ weightKg: 400.1 })).toThrow();
  });

  test('parses captured money responses and validates capture limits', () => {
    const postRes = MoneyNotificationsPostResponseSchema.parse(captured.moneyNotificationsPost);
    expect(postRes).toEqual({ accepted: 1, duplicates: 0 });

    const listRes = MoneyNotificationsListResponseSchema.parse(captured.moneyNotificationsList);
    expect(listRes.notifications.length).toBe(1);
    MoneyNotificationSchema.parse(listRes.notifications[0]);

    const stmtPost = MoneyStatementMetaResponseSchema.parse(captured.moneyStatementPost);
    expect('text' in stmtPost.statement).toBe(false);

    const stmtList = MoneyStatementsListResponseSchema.parse(captured.moneyStatementsList);
    expect(stmtList.statements.length).toBe(1);
    expect('text' in (stmtList.statements[0] ?? {})).toBe(false);

    const stmtDetail = MoneyStatementDetailResponseSchema.parse(captured.moneyStatementDetail);
    expect(stmtDetail.statement.id).toBe(stmtPost.statement.id);
    expect(stmtDetail.statement.text.length).toBeGreaterThan(0);

    const moneySummary = MoneySummarySchema.parse(captured.moneySummary);
    expect(moneySummary.notificationCount).toBe(1);
    expect(moneySummary.statementCount).toBe(1);

    expect(() =>
      MoneyNotificationsPostSchema.parse({ deviceId: 'pixel', items: [] }),
    ).toThrow();
    expect(() =>
      MoneyStatementPostSchema.parse({
        deviceId: 'pixel',
        sha256: 'not-hex',
        filename: 'sample.pdf',
        pageCount: 1,
        text: 'Sample text',
      }),
    ).toThrow();
    expect(() =>
      MoneyStatementPostSchema.parse({
        deviceId: 'pixel',
        sha256: 'a'.repeat(64),
        filename: 'sample.pdf',
        pageCount: 0,
        text: 'Sample text',
      }),
    ).toThrow();
  });
});
