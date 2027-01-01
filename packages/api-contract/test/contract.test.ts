import { describe, expect, test } from 'bun:test';
import {
  CalendarSourceSchema,
  MCP_TOOL_NAMES,
  PARA_DRIVE_ROOT_ID_ENV,
  ParaItemSchema,
  TokenScopeSchema,
} from '@everything/api-contract';

describe('api-contract', () => {
  test('PARA_DRIVE_ROOT_ID_ENV names the runtime env var without hardcoding an ID', () => {
    expect(PARA_DRIVE_ROOT_ID_ENV).toBe('PARA_DRIVE_ROOT_ID');
  });

  test('CalendarSourceSchema and ingest:webhook scope validate cleanly', () => {
    expect(CalendarSourceSchema.parse('actual_health')).toBe('actual_health');
    expect(TokenScopeSchema.parse('ingest:webhook')).toBe('ingest:webhook');
    expect(MCP_TOOL_NAMES).toContain('para_list');
    expect(MCP_TOOL_NAMES).toContain('ingest_batch');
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
});
