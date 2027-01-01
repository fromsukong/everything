import { describe, expect, test } from 'bun:test';
import {
  BodyMetricSchema,
  CalendarSourceSchema,
  ExternalTaskUpsertSchema,
  HealthSummarySchema,
  MCP_TOOL_NAMES,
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

describe('api-contract', () => {
  test('PARA_DRIVE_ROOT_ID_ENV names the runtime env var without hardcoding an ID', () => {
    expect(PARA_DRIVE_ROOT_ID_ENV).toBe('PARA_DRIVE_ROOT_ID');
  });

  test('CalendarSourceSchema, scopes, and MCP tool names validate cleanly', () => {
    expect(CalendarSourceSchema.parse('actual_health')).toBe('actual_health');
    expect(TokenScopeSchema.parse('ingest:device')).toBe('ingest:device');
    expect(TokenScopeSchema.parse('write:health')).toBe('write:health');
    expect(MCP_TOOL_NAMES).toContain('para_list');
    expect(MCP_TOOL_NAMES).toContain('task_update');
    expect(MCP_TOOL_NAMES).toContain('health_sleep_log');
    expect(MCP_TOOL_NAMES).toContain('health_weight_log');
    expect(MCP_TOOL_NAMES).not.toContain('ingest_batch');
  });

  test('ParaItemSchema accepts a valid project entry', () => {
    const parsed = ParaItemSchema.parse({
      id: 'para-sample-project',
      slug: 'sample-project',
      title: 'Sample Project',
      type: 'project',
      status: 'active',
      parentId: 'para-brand',
      role: 'owner',
      driveFolderId: null,
      githubRepos: [],
      obsidianPath: null,
      reviewCadenceDays: 7,
      lastActivityAt: '2027-01-01T00:00:00.000Z',
      updatedAt: '2027-01-01T00:00:00.000Z',
    });
    expect(parsed.slug).toBe('sample-project');
  });

  test('TaskSchema, TaskCreateSchema, and ExternalTaskUpsertSchema support external links', () => {
    const task = TaskSchema.parse({
      id: 'task-1',
      title: 'Review issue',
      notes: null,
      status: 'todo',
      priority: 2,
      estimateMinutes: 30,
      paraItemId: null,
      dueDate: null,
      rev: 1,
      externalSource: 'github',
      externalId: 'example-org/example-repo#42',
      externalUrl: 'https://github.com/example-org/example-repo/issues/42',
      updatedAt: '2027-01-01T00:00:00.000Z',
    });
    expect(task.externalSource).toBe('github');

    const created = TaskCreateSchema.parse({
      title: 'Follow up',
      externalSource: null,
      externalId: null,
      externalUrl: null,
    });
    expect(created.status).toBe('todo');
    expect(created.externalSource).toBeNull();

    const upsert = ExternalTaskUpsertSchema.parse({
      externalSource: 'github',
      externalId: 'example-org/example-repo#7',
      externalUrl: 'https://github.com/example-org/example-repo/issues/7',
      title: 'Ship daily loop',
      notes: 'Linked issue',
      priority: 1,
      paraItemId: 'para-sample-project',
    });
    expect(upsert.status).toBe('todo');
    expect(upsert.priority).toBe(1);
    expect(() =>
      ExternalTaskUpsertSchema.parse({
        externalSource: 'github',
        externalId: 'example-org/example-repo#7',
        externalUrl: 'not-a-url',
        title: 'Bad url',
      }),
    ).toThrow();
  });

  test('Health and TodaySummary schemas validate cleanly', () => {
    const sleep = SleepNightSchema.parse({
      id: 'sleep-1',
      deviceId: 'phone-1',
      sleepDate: '2027-01-01',
      startIso: '2026-12-31T16:30:00Z',
      endIso: '2027-01-01T00:00:00Z',
      durationMinutes: 450,
      deepMinutes: 90,
      remMinutes: 105,
      source: 'health_connect',
      updatedAt: '2027-01-01T00:05:00Z',
    });
    const sleepInput = SleepLogInputSchema.parse({
      startIso: '2026-12-31T16:30:00Z',
      endIso: '2027-01-01T00:00:00Z',
    });
    expect(sleepInput.deviceId).toBe('manual');
    expect(sleepInput.source).toBe('manual');

    const weight = BodyMetricSchema.parse({
      id: 'bm-1',
      deviceId: 'scale-1',
      metric: 'weight',
      valueNum: 70.5,
      unit: 'kg',
      measuredAt: '2027-01-01T00:10:00Z',
      source: 'manual',
    });
    const weightInput = WeightLogInputSchema.parse({
      weightKg: 70.5,
      measuredAt: '2027-01-01T00:10:00Z',
    });
    expect(weightInput.weightKg).toBe(70.5);
    expect(() =>
      WeightLogInputSchema.parse({
        weightKg: -1,
        measuredAt: '2027-01-01T00:10:00Z',
      }),
    ).toThrow();

    const health = HealthSummarySchema.parse({
      targetSleepMinutes: 480,
      latestSleep: sleep,
      sleepNights: [sleep],
      latestWeight: weight,
      weightHistory: [weight],
    });
    const today = TodaySummarySchema.parse({
      todayDateBkk: '2027-01-01',
      topTasks: [],
      inboxCount: 2,
      openTaskCount: 5,
      paraItems: [],
      staleParaCount: 1,
      health,
    });
    expect(today.health.targetSleepMinutes).toBe(480);
    expect(today.health.latestWeight?.valueNum).toBe(70.5);
  });
});
