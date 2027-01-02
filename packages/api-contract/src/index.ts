import { z } from 'zod';

/**
 * TypeScript contract mirroring `crates/domain`.
 * Canonical source of truth is `crates/domain` (pure Rust).
 *
 * The Google Drive `0 PARA` root folder ID is intentionally NOT hardcoded in this
 * public repository; supply it at runtime via the `PARA_DRIVE_ROOT_ID` env var.
 */
export const PARA_DRIVE_ROOT_ID_ENV = 'PARA_DRIVE_ROOT_ID' as const;

export const ParaTypeSchema = z.enum(['project', 'area', 'resource', 'archive']);
export type ParaType = z.infer<typeof ParaTypeSchema>;

export const ParaStatusSchema = z.enum(['active', 'paused', 'done', 'archived']);
export type ParaStatus = z.infer<typeof ParaStatusSchema>;

export const ParaItemSchema = z.object({
  id: z.string().min(1),
  slug: z.string().min(1),
  title: z.string().min(1),
  type: ParaTypeSchema,
  status: ParaStatusSchema,
  parentId: z.string().nullable(),
  role: z.string().nullable(),
  driveFolderId: z.string().nullable(),
  githubRepos: z.array(z.string()),
  obsidianPath: z.string().nullable(),
  reviewCadenceDays: z.number().int().positive(),
  lastActivityAt: z.string().nullable(),
  originalType: ParaTypeSchema.optional(),
  lastReviewedAt: z.string().optional(),
  startDate: z.string().nullable().optional(),
  targetDate: z.string().nullable().optional(),
  createdAt: z.string().optional(),
  updatedAt: z.string(),
});
export type ParaItem = z.infer<typeof ParaItemSchema>;

export const ParaUpsertSchema = z.object({
  id: z.string().min(1).optional(),
  slug: z.string().min(1).max(120),
  title: z.string().min(1).max(200),
  type: ParaTypeSchema,
  status: ParaStatusSchema.default('active'),
  parentId: z.string().min(1).nullable().optional(),
  role: z.string().max(200).nullable().optional(),
  driveFolderId: z.string().min(1).nullable().optional(),
  githubRepos: z.array(z.string().min(1)).default([]),
  obsidianPath: z.string().max(300).nullable().optional(),
  reviewCadenceDays: z.number().int().positive().max(3650).default(14),
  startDate: z.string().nullable().optional(),
  targetDate: z.string().nullable().optional(),
});
export type ParaUpsert = z.infer<typeof ParaUpsertSchema>;

export const CalendarViewSchema = z.enum(['macro', 'micro']);
export type CalendarView = z.infer<typeof CalendarViewSchema>;

export const CalendarSourceSchema = z.enum([
  'google',
  'plan',
  'actual_linux',
  'actual_android',
  'actual_health',
]);
export type CalendarSource = z.infer<typeof CalendarSourceSchema>;

export const CalendarEventSchema = z.object({
  id: z.string().min(1),
  calendarId: z.string().min(1),
  calendarSummary: z.string().min(1),
  layer: CalendarViewSchema,
  title: z.string(),
  startIso: z.string(),
  endIso: z.string(),
  allDay: z.boolean(),
  source: CalendarSourceSchema,
  paraItemId: z.string().nullable(),
});
export type CalendarEvent = z.infer<typeof CalendarEventSchema>;

export const TaskStatusSchema = z.enum(['inbox', 'todo', 'doing', 'done', 'archived']);
export type TaskStatus = z.infer<typeof TaskStatusSchema>;

export const TaskRepeatSchema = z.enum(['daily', 'weekly', 'monthly']);
export type TaskRepeat = z.infer<typeof TaskRepeatSchema>;

export const TaskItemSchema = z.object({
  id: z.string().min(1),
  title: z.string(),
  position: z.number().int(),
  done: z.boolean(),
  doneAt: z.string().nullable().optional(),
});
export type TaskItem = z.infer<typeof TaskItemSchema>;

export const TaskSchema = z.object({
  id: z.string().min(1),
  title: z.string().min(1),
  notes: z.string().nullable(),
  status: TaskStatusSchema,
  priority: z.number().int().min(1).max(4),
  estimateMinutes: z.number().int().positive().nullable(),
  paraItemId: z.string().nullable(),
  dueDate: z.string().nullable(),
  plannedDate: z.string().nullable().default(null),
  plannedTime: z.string().nullable().default(null),
  notify: z.boolean().default(true),
  repeat: TaskRepeatSchema.nullable().default(null),
  items: z.array(TaskItemSchema).default([]),
  rev: z.number().int().nonnegative(),
  createdAt: z.string().optional(),
  completedAt: z.string().optional(),
  externalSource: z.string().nullable().optional(),
  externalId: z.string().nullable().optional(),
  externalUrl: z.string().nullable().optional(),
  updatedAt: z.string(),
});
export type Task = z.infer<typeof TaskSchema>;

export const TaskCreateSchema = z.object({
  id: z.string().uuid().optional(),
  title: z.string().min(1).max(300),
  notes: z.string().max(8000).nullable().optional(),
  status: TaskStatusSchema.default('inbox'),
  priority: z.number().int().min(1).max(4).default(3),
  estimateMinutes: z.number().int().positive().max(1440).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
  dueDate: z.string().max(40).nullable().optional(),
  externalSource: z.string().min(1).max(64).nullable().optional(),
  externalId: z.string().min(1).max(200).nullable().optional(),
  externalUrl: z.string().url().max(1000).nullable().optional(),
});
export type TaskCreate = z.infer<typeof TaskCreateSchema>;

export const ExternalTaskUpsertSchema = z.object({
  externalSource: z.string().min(1).max(64),
  externalId: z.string().min(1).max(200),
  externalUrl: z.string().url().max(1000),
  title: z.string().min(1).max(300),
  notes: z.string().max(8000).nullable().optional(),
  status: TaskStatusSchema.default('todo'),
  priority: z.number().int().min(1).max(4).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
});
export type ExternalTaskUpsert = z.infer<typeof ExternalTaskUpsertSchema>;

export const TaskPatchSchema = z.object({
  expectedRev: z.number().int().nonnegative(),
  title: z.string().min(1).max(300).optional(),
  notes: z.string().max(8000).nullable().optional(),
  status: TaskStatusSchema.optional(),
  priority: z.number().int().min(1).max(4).optional(),
  estimateMinutes: z.number().int().positive().max(1440).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
  dueDate: z.string().max(40).nullable().optional(),
});
export type TaskPatch = z.infer<typeof TaskPatchSchema>;

export const PlanBlockCreateSchema = z.object({
  id: z.string().min(1).optional(),
  title: z.string().min(1).max(200),
  taskId: z.string().min(1).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
  startIso: z.string().min(1),
  endIso: z.string().min(1),
});
export type PlanBlockCreate = z.infer<typeof PlanBlockCreateSchema>;

export const SleepNightSchema = z.object({
  id: z.string().min(1),
  deviceId: z.string().min(1),
  sleepDate: z.string().min(1),
  startIso: z.string().min(1),
  endIso: z.string().min(1),
  durationMinutes: z.number().int().nonnegative(),
  napMinutes: z.number().int().nonnegative(),
  deepMinutes: z.number().int().nonnegative().nullable(),
  remMinutes: z.number().int().nonnegative().nullable(),
  source: z.string().min(1),
  updatedAt: z.string(),
});
export type SleepNight = z.infer<typeof SleepNightSchema>;

export const SleepLogInputSchema = z.object({
  deviceId: z.string().min(1).max(128).default('manual'),
  externalId: z.string().min(1).max(200).optional(),
  startIso: z.string().min(1).max(64),
  endIso: z.string().min(1).max(64),
  awakeMinutes: z.number().int().nonnegative().max(1440).optional(),
  deepMinutes: z.number().int().nonnegative().max(1440).nullable().optional(),
  remMinutes: z.number().int().nonnegative().max(1440).nullable().optional(),
  source: z.string().min(1).max(64).default('manual'),
});
export type SleepLogInput = z.infer<typeof SleepLogInputSchema>;

export const BodyMetricSchema = z.object({
  id: z.string().min(1),
  deviceId: z.string().min(1),
  metric: z.string().min(1),
  valueNum: z.number().finite(),
  unit: z.string().min(1),
  measuredAt: z.string().min(1),
  source: z.string().min(1),
});
export type BodyMetric = z.infer<typeof BodyMetricSchema>;

export const WeightLogInputSchema = z.object({
  deviceId: z.string().min(1).max(128).default('manual'),
  externalId: z.string().min(1).max(200).optional(),
  weightKg: z.number().finite().min(20).max(400),
  unit: z.literal('kg').default('kg'),
  measuredAt: z.string().min(1).max(64).optional(),
  source: z.string().min(1).max(64).default('manual'),
});
export type WeightLogInput = z.infer<typeof WeightLogInputSchema>;

export const HealthSummarySchema = z.object({
  targetSleepMinutes: z.number().int().positive(),
  latestSleep: SleepNightSchema.nullable(),
  sleepNights: z.array(SleepNightSchema),
  latestWeight: BodyMetricSchema.nullable(),
  weightHistory: z.array(BodyMetricSchema),
});
export type HealthSummary = z.infer<typeof HealthSummarySchema>;

export const TodaySummarySchema = z.object({
  todayDateBkk: z.string().min(1),
  topTasks: z.array(TaskSchema),
  inboxCount: z.number().int().nonnegative(),
  openTaskCount: z.number().int().nonnegative(),
  paraItems: z.array(ParaItemSchema),
  staleParaCount: z.number().int().nonnegative(),
  // Server returns `null` when the token lacks `read:health`.
  // Transform keeps `TodaySummary['health']` non-null until `apps/web` adds optional chaining in TodayView.svelte.
  health: HealthSummarySchema.nullable().transform(
    (value): HealthSummary =>
      value ?? {
        targetSleepMinutes: 480,
        latestSleep: null,
        sleepNights: [],
        latestWeight: null,
        weightHistory: [],
      },
  ),
});
export type TodaySummary = z.infer<typeof TodaySummarySchema>;

export const TokenScopeSchema = z.enum([
  'read:para',
  'write:para',
  'read:calendar',
  'write:plan',
  'read:tasks',
  'write:tasks',
  'read:health',
  'write:health',
  'read:money',
  'write:money',
  'read:finance',
  'ingest:device',
  'read:email',
  'write:email_labels',
  'admin',
]);
export type TokenScope = z.infer<typeof TokenScopeSchema>;

export const MoneyNotificationItemInputSchema = z.object({
  externalId: z.string().min(1).max(200),
  package: z.string().min(1).max(200),
  postedAt: z.string().min(1).max(64),
  title: z.string().max(500),
  text: z.string().max(4000),
});
export type MoneyNotificationItemInput = z.infer<typeof MoneyNotificationItemInputSchema>;

export const MoneyNotificationsPostSchema = z.object({
  deviceId: z.string().min(1).max(128),
  items: z.array(MoneyNotificationItemInputSchema).min(1).max(100),
});
export type MoneyNotificationsPost = z.infer<typeof MoneyNotificationsPostSchema>;

export const MoneyNotificationsPostResponseSchema = z.object({
  accepted: z.number().int().nonnegative(),
  duplicates: z.number().int().nonnegative(),
});
export type MoneyNotificationsPostResponse = z.infer<typeof MoneyNotificationsPostResponseSchema>;

export const MoneyNotificationSchema = z.object({
  id: z.string().min(1),
  deviceId: z.string().min(1),
  externalId: z.string().min(1),
  package: z.string().min(1),
  postedAt: z.string().min(1),
  title: z.string(),
  text: z.string(),
  receivedAt: z.string().min(1),
});
export type MoneyNotification = z.infer<typeof MoneyNotificationSchema>;

export const MoneyNotificationsListResponseSchema = z.object({
  notifications: z.array(MoneyNotificationSchema),
});
export type MoneyNotificationsListResponse = z.infer<typeof MoneyNotificationsListResponseSchema>;

export const MoneyStatementPostSchema = z.object({
  deviceId: z.string().min(1).max(128),
  sha256: z.string().regex(/^[0-9a-fA-F]{64}$/),
  filename: z.string().min(1).max(255),
  sourcePackage: z.string().min(1).max(200).nullable().optional(),
  pageCount: z.number().int().min(1).max(10000),
  text: z.string().max(800000),
});
export type MoneyStatementPost = z.infer<typeof MoneyStatementPostSchema>;

export const MoneyStatementMetaSchema = z.object({
  id: z.string().min(1),
  sha256: z.string().regex(/^[0-9a-f]{64}$/),
  filename: z.string().min(1),
  sourcePackage: z.string().nullable(),
  pageCount: z.number().int().positive(),
  receivedAt: z.string().min(1),
});
export type MoneyStatementMeta = z.infer<typeof MoneyStatementMetaSchema>;

export const MoneyStatementDetailSchema = MoneyStatementMetaSchema.extend({
  text: z.string(),
});
export type MoneyStatementDetail = z.infer<typeof MoneyStatementDetailSchema>;

export const MoneyStatementMetaResponseSchema = z.object({
  statement: MoneyStatementMetaSchema,
});
export type MoneyStatementMetaResponse = z.infer<typeof MoneyStatementMetaResponseSchema>;

export const MoneyStatementsListResponseSchema = z.object({
  statements: z.array(MoneyStatementMetaSchema),
});
export type MoneyStatementsListResponse = z.infer<typeof MoneyStatementsListResponseSchema>;

export const MoneyStatementDetailResponseSchema = z.object({
  statement: MoneyStatementDetailSchema,
});
export type MoneyStatementDetailResponse = z.infer<typeof MoneyStatementDetailResponseSchema>;

export const MoneySummarySchema = z.object({
  notificationCount: z.number().int().nonnegative(),
  statementCount: z.number().int().nonnegative(),
  lastNotificationAt: z.string().nullable(),
  lastStatementAt: z.string().nullable(),
});
export type MoneySummary = z.infer<typeof MoneySummarySchema>;

/**
 * MCP tool handlers exposed by `crates/server/src/features/mcp/`.
 */
export const MCP_TOOL_NAMES = [
  'para_list',
  'para_upsert',
  'calendar_list',
  'task_list',
  'today_summary',
  'task_create',
  'task_update',
  'health_sleep_log',
  'health_weight_log',
] as const;
