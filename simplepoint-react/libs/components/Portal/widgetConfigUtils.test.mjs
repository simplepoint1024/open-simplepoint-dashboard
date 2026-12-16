import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildOrgTree,
  clampNumericConfig,
  formatTargetKey,
  normalizePresetFilters,
  normalizeWidgetVisibility,
  parseAllowedHostsInput,
  parseQuickPromptsInput,
  parseTargetKey,
  validateTabContainerConfig,
  validateTrustedEmbedConfig,
} from './widgetConfigUtils.ts';

test('buildOrgTree constructs nested hierarchy and promotes orphan parents to roots', () => {
  const tree = buildOrgTree([
    {id: 'root', name: 'Headquarters', parentId: null},
    {id: 'child-1', name: 'Engineering', parentId: 'root'},
    {id: 'grandchild', name: 'Frontend', parentId: 'child-1'},
    {id: 'orphan', name: 'External Partner', parentId: 'missing-parent'},
  ]);
  assert.equal(tree.length, 2);
  assert.equal(tree[0].value, 'root');
  assert.equal(tree[0].children.length, 1);
  assert.equal(tree[0].children[0].value, 'child-1');
  assert.equal(tree[0].children[0].children[0].value, 'grandchild');
  assert.equal(tree[1].value, 'orphan');
});

test('target key formatting and parsing handle valid, whitespace, and malformed values', () => {
  assert.equal(formatTargetKey('app-1', 'page-2'), 'app-1::page-2');
  assert.equal(formatTargetKey(' app-1 ', ' page-2 '), 'app-1::page-2');
  assert.equal(formatTargetKey('app-1', ''), undefined);
  assert.equal(formatTargetKey(undefined, 'page-2'), undefined);

  assert.deepEqual(parseTargetKey('app-1::page-2'), {applicationId: 'app-1', pageId: 'page-2'});
  assert.equal(parseTargetKey('::page-2'), null);
  assert.equal(parseTargetKey('app-1::'), null);
  assert.equal(parseTargetKey('invalid'), null);
  assert.equal(parseTargetKey(null), null);
});

test('parseAllowedHostsInput splits English/Chinese commas and whitespace, lowercases, and deduplicates', () => {
  assert.deepEqual(
    parseAllowedHostsInput(' BI.Example.COM, reports.example.com，*.Sub.Example.com  bi.example.com '),
    ['bi.example.com', 'reports.example.com', '*.sub.example.com'],
  );
  assert.deepEqual(parseAllowedHostsInput('   , ，  '), []);
});

test('parseQuickPromptsInput trims lines, drops blanks, and caps at max items', () => {
  const input = '  Prompt 1 \n\n  Prompt 2\nPrompt 3\nPrompt 4\n';
  assert.deepEqual(parseQuickPromptsInput(input, 3), ['Prompt 1', 'Prompt 2', 'Prompt 3']);
  assert.deepEqual(parseQuickPromptsInput('\n   \n', 8), []);
});

test('clampNumericConfig enforces bounds and falls back on non-numeric input', () => {
  assert.equal(clampNumericConfig(15, 6, 1, 20), 15);
  assert.equal(clampNumericConfig(0, 6, 1, 20), 1);
  assert.equal(clampNumericConfig(100, 6, 1, 20), 20);
  assert.equal(clampNumericConfig(Number.NaN, 6, 1, 20), 6);
  assert.equal(clampNumericConfig('10', 6, 1, 20), 6);
});

test('normalizePresetFilters validates operators, drops null-op values, and enforces max limit', () => {
  const normalized = normalizePresetFilters([
    {field: ' status ', operator: 'EQ', value: 'OPEN'},
    {field: 'deletedAt', operator: 'IS_NULL', value: 'ignored'},
    {field: 'amount', operator: 'UNKNOWN_OP', value: '100'},
    null,
    {field: 'a', operator: 'GT', value: '1'},
    {field: 'b', operator: 'LT', value: '2'},
    {field: 'c', operator: 'NE', value: '3'},
    {field: 'overflow', operator: 'EQ', value: '9'},
  ]);
  assert.equal(normalized.length, 5);
  assert.deepEqual(normalized[0], {field: 'status', operator: 'EQ', value: 'OPEN'});
  assert.deepEqual(normalized[1], {field: 'deletedAt', operator: 'IS_NULL'});
  assert.deepEqual(normalized[2], {field: 'amount', operator: 'EQ', value: '100'});
  assert.equal(normalized.some(item => item.field === 'overflow'), false);
});

test('normalizeWidgetVisibility collapses empty rules to null and trims populated rules', () => {
  assert.equal(
    normalizeWidgetVisibility({
      roleAuthorities: [' ', ''],
      departmentIds: [],
      includeSubDepartments: true,
      effectiveFrom: '  ',
      effectiveTo: null,
    }),
    null,
  );
  assert.deepEqual(
    normalizeWidgetVisibility({
      roleAuthorities: [' ROLE_ADMIN ', ''],
      departmentIds: [' dept-1 '],
      includeSubDepartments: false,
      effectiveFrom: ' 2026-12-16T00:00:00Z ',
      effectiveTo: '',
    }),
    {
      roleAuthorities: ['ROLE_ADMIN'],
      departmentIds: ['dept-1'],
      includeSubDepartments: false,
      effectiveFrom: '2026-12-16T00:00:00Z',
      effectiveTo: null,
    },
  );
});

test('trusted embed enforces HTTPS and explicit host allowlist including wildcards', () => {
  assert.equal(validateTrustedEmbedConfig({}), 'missing_url');
  assert.equal(validateTrustedEmbedConfig({url: 'not a url', allowedHosts: ['bi.example.com']}), 'invalid_url');
  assert.equal(validateTrustedEmbedConfig({url: 'http://bi.example.com', allowedHosts: ['bi.example.com']}), 'must_be_https');
  assert.equal(validateTrustedEmbedConfig({url: 'https://bi.example.com', allowedHosts: []}), 'missing_allowlist');
  assert.equal(validateTrustedEmbedConfig({url: 'https://evil.test/x', allowedHosts: ['bi.example.com']}), 'host_not_allowed');
  assert.equal(validateTrustedEmbedConfig({url: 'https://bi.example.com/report', allowedHosts: ['bi.example.com']}), 'ok');
  assert.equal(validateTrustedEmbedConfig({url: 'https://sub.example.com/report', allowedHosts: ['*.example.com']}), 'ok');
  assert.equal(validateTrustedEmbedConfig({url: 'https://example.com/report', allowedHosts: ['*.example.com']}), 'ok');
});

test('layout.tabs forbids empty tab sets and recursive nested tab containers', () => {
  assert.equal(validateTabContainerConfig({tabs: []}), 'empty_tabs');
  assert.equal(
    validateTabContainerConfig({tabs: [{tabId: 't1', title: 'Nested', widgetType: 'layout.tabs'}]}),
    'nested_tabs_forbidden',
  );
  assert.equal(
    validateTabContainerConfig({tabs: [{key: 't1', label: 'Nested', widget: {widgetType: 'layout.tabs'}}]}),
    'nested_tabs_forbidden',
  );
  assert.equal(
    validateTabContainerConfig({tabs: [{tabId: 't1', title: 'KPI', widgetType: 'app.metric-card'}]}),
    'ok',
  );
});
