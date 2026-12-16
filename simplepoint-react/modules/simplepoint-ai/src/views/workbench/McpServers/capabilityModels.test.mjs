import assert from 'node:assert/strict';
import {test} from 'node:test';
import {
  buildCapabilityArgumentSchema,
  computeSnapshotDiff,
  DEFAULT_CAPABILITY_PERMISSIONS,
  formatJsonPreview,
  formatPromptArgumentsSummary,
  formatSchemaHashPreview,
  resolveCapabilityPermissions,
} from './capabilityModels.ts';

test('resolveCapabilityPermissions falls back to read-only deny defaults on missing data or error', () => {
  const granted = {callTool: true, readResource: true, getPrompt: false, viewCapabilities: true};
  assert.deepEqual(resolveCapabilityPermissions(granted), granted);
  assert.deepEqual(resolveCapabilityPermissions(granted, new Error('forbidden')), DEFAULT_CAPABILITY_PERMISSIONS);
  assert.deepEqual(resolveCapabilityPermissions(undefined), DEFAULT_CAPABILITY_PERMISSIONS);
});

test('buildCapabilityArgumentSchema prioritizes tool inputSchema and synthesizes prompt argument schemas', () => {
  const toolSchema = {
    type: 'object',
    properties: {query: {type: 'string'}},
    required: ['query'],
  };
  assert.deepEqual(
    buildCapabilityArgumentSchema({name: 'search', inputSchema: toolSchema}, undefined),
    toolSchema,
  );

  const promptSchema = buildCapabilityArgumentSchema(undefined, {
    name: 'summarize',
    arguments: [
      {name: 'text', title: 'Input Text', description: 'Body to summarize', required: true},
      {name: 'language', description: 'Output language', required: false},
    ],
  });
  assert.deepEqual(promptSchema, {
    type: 'object',
    additionalProperties: false,
    properties: {
      text: {type: 'string', title: 'Input Text', description: 'Body to summarize'},
      language: {type: 'string', title: 'language', description: 'Output language'},
    },
    required: ['text'],
  });

  assert.deepEqual(buildCapabilityArgumentSchema(undefined, undefined), {
    type: 'object',
    additionalProperties: false,
    properties: {},
    required: [],
  });
});

test('computeSnapshotDiff identifies added and removed tools, resources, templates, and prompts', () => {
  assert.deepEqual(computeSnapshotDiff(undefined), []);

  const baseSummary = {
    protocolVersion: '2025-03-26',
    remoteServerName: 'demo-mcp',
    remoteServerVersion: '1.0.0',
    schemaHash: 'abc',
    discoveredAt: '2026-10-10T10:00:00Z',
    active: true,
    toolCount: 2,
    resourceCount: 1,
    resourceTemplateCount: 1,
    promptCount: 1,
  };

  const current = {
    ...baseSummary,
    id: 'snap-2',
    tools: [{name: 'search'}, {name: 'export'}],
    resources: [{uri: 'file:///a.txt', name: 'a'}],
    resourceTemplates: [{uriTemplate: 'db://{table}', name: 'table'}],
    prompts: [{name: 'review'}],
  };

  const previous = {
    ...baseSummary,
    id: 'snap-1',
    active: false,
    tools: [{name: 'search'}, {name: 'legacy'}],
    resources: [{uri: 'file:///old.txt', name: 'old'}],
    resourceTemplates: [{uriTemplate: 'db://{table}', name: 'table'}],
    prompts: [],
  };

  assert.deepEqual(computeSnapshotDiff({current, previous}), [
    {type: 'TOOL', added: ['export'], removed: ['legacy']},
    {type: 'RESOURCE', added: ['file:///a.txt'], removed: ['file:///old.txt']},
    {type: 'RESOURCE_TEMPLATE', added: [], removed: []},
    {type: 'PROMPT', added: ['review'], removed: []},
  ]);

  const initialDiff = computeSnapshotDiff({current});
  assert.deepEqual(initialDiff[0], {type: 'TOOL', added: ['search', 'export'], removed: []});
  assert.deepEqual(initialDiff[3], {type: 'PROMPT', added: ['review'], removed: []});
});

test('formatting helpers handle empty values, required markers, schema hashes, and JSON previews', () => {
  assert.equal(formatPromptArgumentsSummary(undefined), '-');
  assert.equal(formatPromptArgumentsSummary([]), '-');
  assert.equal(
    formatPromptArgumentsSummary([
      {name: 'topic', required: true},
      {name: 'tone', required: false},
    ]),
    'topic*, tone',
  );
  assert.equal(formatSchemaHashPreview(''), '-');
  assert.equal(formatSchemaHashPreview('0123456789abcdef123456'), '0123456789abcdef…');
  assert.equal(formatJsonPreview(undefined), '{}');
  assert.equal(formatJsonPreview({a: 1}, true), '{\n  "a": 1\n}');
});
