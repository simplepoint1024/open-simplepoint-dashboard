import assert from 'node:assert/strict';
import {test} from 'node:test';
import {
  appendBoundedWorksheet,
  buildLocalExportArtifact,
  buildParameterPromptFields,
  createPinnedSnapshot,
  createWorksheet,
  DEFAULT_SQL,
  MAX_PINNED_SNAPSHOTS,
  MAX_WORKSHEETS,
  parseStoredWorksheets,
  prependPinnedSnapshot,
  removePinnedSnapshot,
  removeWorksheetTab,
  renameWorksheetTab,
  resolveDataSourceLabel,
  resolveEnvironmentTagColor,
  serializeWorksheets,
} from './sqlWorksheetState.ts';

const sampleQueryResult = {
  catalogCode: 'sales',
  policyCode: 'default',
  maxRows: 200,
  timeoutMs: 30000,
  allowCrossSourceJoin: true,
  crossSourceJoin: false,
  dataSources: ['sales'],
  planText: 'EnumerableTableScan',
  pushedSqls: ['SELECT id, name FROM orders'],
  schemaCacheHit: true,
  schemaAssemblyTimeMs: 3,
  mountedDataSourceCount: 1,
  columns: [
    {name: 'id', typeName: 'BIGINT'},
    {name: 'name', typeName: 'VARCHAR'},
  ],
  rows: [
    [1, 'Alice'],
    [2, '=SUM(A1:A2)'],
  ],
  truncated: false,
  returnedRows: 2,
  executionTimeMs: 12,
};

test('parseStoredWorksheets falls back safely on missing, corrupt, or empty storage and enforces 12-tab cap', () => {
  const empty = parseStoredWorksheets(null);
  assert.equal(empty.tabs.length, 1);
  assert.equal(empty.tabs[0].title, 'console.sql');
  assert.equal(empty.tabs[0].sql, DEFAULT_SQL);
  assert.equal(empty.activeId, empty.tabs[0].id);

  const corrupt = parseStoredWorksheets('{not-valid-json');
  assert.equal(corrupt.tabs.length, 1);
  assert.equal(corrupt.tabs[0].title, 'console.sql');

  const rawTabs = Array.from({length: 15}, (_, idx) => ({
    id: `tab-${idx + 1}`,
    title: idx === 0 ? '' : `q_${idx + 1}.sql`,
    sql: idx === 1 ? 123 : `SELECT ${idx + 1};`,
    executionMode: idx === 2 ? 'NATIVE' : 'UNKNOWN',
    maxRows: idx === 3 ? 'bad' : 500,
  }));
  const parsed = parseStoredWorksheets(JSON.stringify({tabs: rawTabs, activeId: 'missing-id'}));
  assert.equal(parsed.tabs.length, MAX_WORKSHEETS);
  assert.equal(parsed.activeId, 'tab-1');
  assert.equal(parsed.tabs[0].title, 'console_1.sql');
  assert.equal(parsed.tabs[1].sql, DEFAULT_SQL);
  assert.equal(parsed.tabs[2].executionMode, 'NATIVE');
  assert.equal(parsed.tabs[0].executionMode, 'FEDERATION');
  assert.equal(parsed.tabs[3].maxRows, 200);

  const roundTrip = parseStoredWorksheets(serializeWorksheets(parsed.tabs, 'tab-3'));
  assert.equal(roundTrip.activeId, 'tab-3');
  assert.equal(roundTrip.tabs.length, MAX_WORKSHEETS);
});

test('renameWorksheetTab, removeWorksheetTab, and appendBoundedWorksheet preserve tab invariants', () => {
  const t1 = createWorksheet(1, {id: 't1', title: 'first.sql'});
  const t2 = createWorksheet(2, {id: 't2', title: 'second.sql'});
  const t3 = createWorksheet(3, {id: 't3', title: 'third.sql'});

  assert.equal(renameWorksheetTab([t1, t2], 't1', '   ')[0].title, 'first.sql');
  const renamed = renameWorksheetTab([t1, t2], 't2', '  analytics.sql  ');
  assert.equal(renamed[0].title, 'first.sql');
  assert.equal(renamed[1].title, 'analytics.sql');

  // Cannot remove the sole worksheet
  const single = removeWorksheetTab([t1], 't1', 't1');
  assert.equal(single.tabs.length, 1);
  assert.equal(single.activeId, 't1');

  // Removing inactive tab keeps activeId
  const removedInactive = removeWorksheetTab([t1, t2, t3], 't2', 't3');
  assert.deepEqual(removedInactive.tabs.map(t => t.id), ['t1', 't2']);
  assert.equal(removedInactive.activeId, 't2');

  // Removing active tab selects preceding neighbor, or first when index 0 is closed
  const removedActiveMiddle = removeWorksheetTab([t1, t2, t3], 't2', 't2');
  assert.deepEqual(removedActiveMiddle.tabs.map(t => t.id), ['t1', 't3']);
  assert.equal(removedActiveMiddle.activeId, 't1');

  const removedActiveFirst = removeWorksheetTab([t1, t2, t3], 't1', 't1');
  assert.deepEqual(removedActiveFirst.tabs.map(t => t.id), ['t2', 't3']);
  assert.equal(removedActiveFirst.activeId, 't2');

  // Bounded append trims oldest tabs
  const bounded = appendBoundedWorksheet([t1, t2], t3, 2);
  assert.deepEqual(bounded.map(t => t.id), ['t2', 't3']);
});

test('pinned snapshot helpers format previews, cap history at 8, and remove by id', () => {
  const longSql = 'SELECT\n  id,\n  name\nFROM   orders   WHERE   ' + 'a = 1 AND '.repeat(20);
  const first = createPinnedSnapshot(sampleQueryResult, {
    id: 'pin-1',
    pinnedAt: '2026-10-10T00:00:00Z',
    tabTitle: 'orders.sql',
    existingCount: 0,
    sql: longSql,
  });
  assert.equal(first.title, 'orders.sql #1');
  assert.equal(first.sqlPreview.length, 120);
  assert.ok(!first.sqlPreview.includes('\n'));

  let snapshots = [];
  for (let i = 1; i <= 10; i += 1) {
    snapshots = prependPinnedSnapshot(
      snapshots,
      createPinnedSnapshot(sampleQueryResult, {
        id: `pin-${i}`,
        existingCount: i - 1,
        sql: `SELECT ${i};`,
      }),
    );
  }
  assert.equal(snapshots.length, MAX_PINNED_SNAPSHOTS);
  assert.equal(snapshots[0].id, 'pin-10');
  assert.equal(snapshots[snapshots.length - 1].id, 'pin-3');

  const afterRemove = removePinnedSnapshot(snapshots, 'pin-10');
  assert.equal(afterRemove.length, MAX_PINNED_SNAPSHOTS - 1);
  assert.equal(afterRemove[0].id, 'pin-9');
});

test('buildParameterPromptFields hydrates remembered named and positional parameters', () => {
  const memory = new Map([
    ['named:tenantId', {value: '42', valueType: 'number'}],
    ['pos:1', {value: 'true', valueType: 'boolean'}],
  ]);

  assert.deepEqual(buildParameterPromptFields('SELECT 1;', memory), []);

  const fields = buildParameterPromptFields(
    'SELECT * FROM t WHERE tenant_id = :tenantId AND region = :region AND active = ? AND score > ?',
    memory,
  );
  assert.deepEqual(fields, [
    {key: 'tenantId', label: ':tenantId', kind: 'named', value: '42', valueType: 'number'},
    {key: 'region', label: ':region', kind: 'named', value: '', valueType: 'string'},
    {key: 'pos:1', label: '? (#1)', kind: 'positional', value: 'true', valueType: 'boolean'},
    {key: 'pos:2', label: '? (#2)', kind: 'positional', value: '', valueType: 'string'},
  ]);
});

test('buildLocalExportArtifact produces CSV, JSON, and SQL artifacts safely', () => {
  const csv = buildLocalExportArtifact('CSV', sampleQueryResult);
  assert.equal(csv.fileName, 'result.csv');
  assert.equal(csv.mime, 'text/csv;charset=utf-8');
  assert.ok(csv.content.startsWith('\uFEFF"id","name"'));
  assert.ok(csv.content.includes('"\'=SUM(A1:A2)"'));

  const json = buildLocalExportArtifact('JSON', sampleQueryResult);
  assert.equal(json.fileName, 'result.json');
  assert.equal(JSON.parse(json.content).rows.length, 2);

  const sqlExport = buildLocalExportArtifact('SQL', sampleQueryResult);
  assert.equal(sqlExport.fileName, 'result.sql');
  assert.match(sqlExport.content, /INSERT INTO export_table \("id", "name"\) VALUES \(1, 'Alice'\);/);
});

test('datasource label and environment tag color helpers format display metadata', () => {
  assert.equal(
    resolveDataSourceLabel({id: '1', name: 'Orders DB', code: 'orders', databaseProductName: 'PostgreSQL'}),
    'Orders DB (orders) - PostgreSQL',
  );
  assert.equal(resolveDataSourceLabel({id: '2', code: 'analytics'}), 'analytics');
  assert.equal(resolveEnvironmentTagColor('PROD'), 'red');
  assert.equal(resolveEnvironmentTagColor('STAGING'), 'orange');
  assert.equal(resolveEnvironmentTagColor('TEST'), 'blue');
  assert.equal(resolveEnvironmentTagColor('DEV'), undefined);
});
