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
  createdAt: z.string().optional(),
  updatedAt: z.string(),
});
export type ParaItem = z.infer<typeof ParaItemSchema>;

export const ParaUpsertSchema = z.object({
  id: z.string().min(1).optional(),
  slug: z.string().min(1).max(100),
  title: z.string().min(1).max(200),
  type: ParaTypeSchema,
  status: ParaStatusSchema.default('active'),
  parentId: z.string().min(1).nullable().optional(),
  role: z.string().max(200).nullable().optional(),
  driveFolderId: z.string().min(1).nullable().optional(),
  githubRepos: z.array(z.string().min(1)).default([]),
  obsidianPath: z.string().max(300).nullable().optional(),
  reviewCadenceDays: z.number().int().positive().max(365).default(14),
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

export const TaskSchema = z.object({
  id: z.string().min(1),
  title: z.string().min(1),
  notes: z.string().nullable(),
  status: TaskStatusSchema,
  priority: z.number().int().min(1).max(4),
  estimateMinutes: z.number().int().positive().nullable(),
  paraItemId: z.string().nullable(),
  dueDate: z.string().nullable(),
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
  id: z.string().min(1).optional(),
  title: z.string().min(1).max(300),
  notes: z.string().max(4000).nullable().optional(),
  status: TaskStatusSchema.default('todo'),
  priority: z.number().int().min(1).max(4).default(3),
  estimateMinutes: z.number().int().positive().max(1440).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
  dueDate: z.string().max(40).nullable().optional(),
  externalSource: z.string().min(1).max(100).nullable().optional(),
  externalId: z.string().min(1).max(200).nullable().optional(),
  externalUrl: z.string().url().max(2000).nullable().optional(),
});
export type TaskCreate = z.infer<typeof TaskCreateSchema>;

export const ExternalTaskUpsertSchema = z.object({
  externalSource: z.string().min(1).max(100),
  externalId: z.string().min(1).max(200),
  externalUrl: z.string().url().max(2000),
  title: z.string().min(1).max(300),
  notes: z.string().max(4000).nullable().optional(),
  status: TaskStatusSchema.default('todo'),
  priority: z.number().int().min(1).max(4).nullable().optional(),
  paraItemId: z.string().min(1).nullable().optional(),
});
export type ExternalTaskUpsert = z.infer<typeof ExternalTaskUpsertSchema>;

export const TaskPatchSchema = z.object({
  expectedRev: z.number().int().nonnegative(),
  title: z.string().min(1).max(300).optional(),
  notes: z.string().max(4000).nullable().optional(),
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

export const IngestKindSchema = z.enum([
  'linux_activity',
  'ai_usage',
  'health_sleep',
  'phone_usage',
  'bank_notification',
  'bank_slip',
  'git_commit',
]);
export type IngestKind = z.infer<typeof IngestKindSchema>;

export const IngestEventSchema = z.object({
  idempotencyKey: z.string().min(8).max(200),
  deviceId: z.string().min(1).max(100),
  kind: IngestKindSchema,
  occurredAt: z.string().min(1),
  payload: z.record(z.string(), z.unknown()),
});
export type IngestEvent = z.infer<typeof IngestEventSchema>;

export const MAX_INGEST_BATCH_SIZE = 500;
export const MAX_INGEST_PAYLOAD_BYTES = 1_048_576; // 1 MiB guard against accidental blobs in SQLite

export const IngestBatchRequestSchema = z.object({
  events: z.array(IngestEventSchema).min(1).max(MAX_INGEST_BATCH_SIZE),
});
export type IngestBatchRequest = z.infer<typeof IngestBatchRequestSchema>;

export const IngestBatchResponseSchema = z.object({
  accepted: z.array(z.string()),
  duplicates: z.array(z.string()),
});
export type IngestBatchResponse = z.infer<typeof IngestBatchResponseSchema>;

export const DaemonStatusSchema = z.object({
  online: z.boolean(),
  lastSyncedAt: z.string().nullable(),
  pendingOutbox: z.number().int().nonnegative(),
  activeBlock: z.string().nullable(),
  activeBlockMinutes: z.number().int().nonnegative().nullable(),
  sleepLastNightMinutes: z.number().int().nonnegative().nullable(),
  dueTasksCount: z.number().int().nonnegative(),
});
export type DaemonStatus = z.infer<typeof DaemonStatusSchema>;

export const SleepNightSchema = z.object({
  id: z.string().min(1),
  deviceId: z.string().min(1),
  sleepDate: z.string().min(1),
  startIso: z.string().min(1),
  endIso: z.string().min(1),
  durationMinutes: z.number().int().nonnegative(),
  deepMinutes: z.number().int().nonnegative().nullable(),
  remMinutes: z.number().int().nonnegative().nullable(),
  source: z.string().min(1),
  updatedAt: z.string(),
});
export type SleepNight = z.infer<typeof SleepNightSchema>;

export const SleepLogInputSchema = z.object({
  idempotencyKey: z.string().min(8).max(200).optional(),
  deviceId: z.string().min(1).max(100).default('manual'),
  sleepDate: z.string().min(1).max(20).optional(),
  startIso: z.string().min(1).max(64),
  endIso: z.string().min(1).max(64),
  durationMinutes: z.number().int().nonnegative().max(1440).optional(),
  deepMinutes: z.number().int().nonnegative().max(1440).nullable().optional(),
  remMinutes: z.number().int().nonnegative().max(1440).nullable().optional(),
  source: z.string().min(1).max(100).default('manual'),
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
  idempotencyKey: z.string().min(8).max(200).optional(),
  deviceId: z.string().min(1).max(100).default('manual'),
  weightKg: z.number().finite().positive().max(500),
  measuredAt: z.string().min(1).max(64),
  source: z.string().min(1).max(100).default('manual'),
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
  health: HealthSummarySchema,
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
  'read:finance',
  'ingest:device',
  'ingest:webhook',
  'read:email',
  'write:email_labels',
  'admin',
]);
export type TokenScope = z.infer<typeof TokenScopeSchema>;

/**
 * v1 MCP tool handlers exposed by `crates/server/src/features/mcp/service.rs`:
 * `today_summary`, `para_list`, `calendar_list`, `task_list`, `task_create`,
 * `task_update`, `health_sleep_log`, `health_weight_log`, `ingest_batch`.
 * Remaining names are reserved for planned v1+ MCP handlers.
 */
export const MCP_TOOL_NAMES = [
  'today_summary',
  'para_list',
  'para_upsert',
  'para_stale_review',
  'calendar_list',
  'task_list',
  'task_create',
  'task_update',
  'task_upsert',
  'plan_block_upsert',
  'health_sleep_log',
  'health_weight_log',
  'ingest_batch',
  'sync_google_now',
] as const;
