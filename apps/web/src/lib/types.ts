export type BlockRepeatRule = 'daily' | 'weekdays' | 'weekly';
export type RepeatChoice = 'once' | BlockRepeatRule;
export type CalendarViewMode = 'day' | 'week' | 'month';
export type BlockEditScope = 'this' | 'all';

export type SpaceSelection =
  | { kind: 'personal' }
  | { kind: 'project'; projectId: string }
  | { kind: 'all' };

export interface PlanBlockOccurrence {
  id: string;
  title: string;
  taskId: string | null;
  paraItemId: string | null;
  startIso: string;
  endIso: string;
  repeat: BlockRepeatRule | null;
  date: string;
  rev: number;
  seriesStartIso: string;
}

export interface CreateBlockRequest {
  id: string;
  title: string;
  taskId?: string | null;
  paraItemId?: string | null;
  startIso: string;
  endIso: string;
  repeat?: BlockRepeatRule | null;
}

export interface PatchBlockRequest {
  title?: string;
  taskId?: string | null;
  paraItemId?: string | null;
  startIso?: string;
  endIso?: string;
  repeat?: BlockRepeatRule | null;
}

export interface DeviceCalendar {
  key: string;
  name: string;
  color: string;
  accessLevel?: number;
  spaceId: string | null;
  isKey: boolean;
  ownerKey: string;
}

export interface EventPerson {
  contactId: string;
  name: string;
}

export type EventRequestStatus = 'pending' | 'created' | 'failed' | 'cancelled';

export interface CalendarEventRequest {
  id: string;
  calendarKey: string;
  title: string;
  date: string;
  startTime: string;
  durationMinutes: number;
  repeat: BlockRepeatRule | null;
  contactIds: string[];
  status: EventRequestStatus;
  eventId: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface PutEventRequestBody {
  calendarKey: string;
  title: string;
  date: string;
  startTime: string;
  durationMinutes: number;
  repeat: BlockRepeatRule | null;
  contactIds: string[];
}

export interface DeviceCalendarEvent {
  calendarKey: string;
  eventId: number;
  title: string;
  startIso: string;
  endIso: string;
  allDay: boolean;
  startDate?: string | null;
  endDate?: string | null;
  people: EventPerson[];
}

export interface DeviceEventsResponse {
  calendars: DeviceCalendar[];
  events: DeviceCalendarEvent[];
  /** When the phone last sent its calendars; `null` when the server knows of none. */
  lastSyncedAt: string | null;
}

export interface ResolvedEventItem {
  kind: 'event';
  id: string;
  event: DeviceCalendarEvent;
  calendar: DeviceCalendar | undefined;
  color: string;
  startMin: number;
  endMin: number;
}

export interface ResolvedBlockItem {
  kind: 'block';
  id: string;
  block: PlanBlockOccurrence;
  startMin: number;
  endMin: number;
  paraLabel: string | null;
  colorIndex: number | null;
  isArea: boolean;
}

export interface ResolvedEventRequestItem {
  kind: 'request';
  id: string;
  request: CalendarEventRequest;
  calendar: DeviceCalendar | undefined;
  color: string;
  startMin: number;
  endMin: number;
}

export type DayTimelineItem = ResolvedEventItem | ResolvedBlockItem | ResolvedEventRequestItem;

export interface ProjectTimeStrip {
  projectId: string;
  projectName: string;
  startMin: number;
  endMin: number;
  label: string;
  colorIndex: number;
}

/** An event drawn as a bar across days: all-day, or timed and at least 24 hours long. */
export interface SpanEvent {
  id: string;
  event: DeviceCalendarEvent;
  color: string;
  calendarName: string;
  firstDay: string;
  /** Inclusive. */
  lastDay: string;
  startMs: number;
}

export interface DaySchedule {
  dateKey: string;
  spanEvents: SpanEvent[];
  timedItems: DayTimelineItem[];
  projectStrips: ProjectTimeStrip[];
}

export interface BlockDraft {
  title: string;
  taskId: string | null;
  paraItemId: string | null;
  date: string;
  startTime: string;
  endTime: string;
  /** Exact length in minutes (1..=1440). Overrides `endTime` so overnight and 24 h blocks stay intact. */
  durationMinutes?: number;
  /** When editing unchanged bounds, keep the server's exact timestamps verbatim (including seconds). */
  preserveExactBounds?: boolean;
  repeat: BlockRepeatRule | null;
}

export type BlockMutation =
  | { kind: 'create'; body: CreateBlockRequest }
  | { kind: 'patch'; id: string; body: PatchBlockRequest }
  | { kind: 'remove'; id: string }
  | { kind: 'skip'; id: string; date: string };

export interface PopoverAnchor {
  x: number;
  y: number;
}

export interface PopoverState {
  mode: 'create' | 'edit';
  anchor: PopoverAnchor;
  existing: PlanBlockOccurrence | null;
  date: string;
  startTime: string;
  durationMinutes: number;
  title: string;
  taskId: string | null;
  paraItemId: string | null;
  repeat: RepeatChoice;
  scope: BlockEditScope;
}
