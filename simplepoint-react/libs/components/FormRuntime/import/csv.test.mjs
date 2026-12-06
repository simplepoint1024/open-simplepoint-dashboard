import test from 'node:test';
import assert from 'node:assert/strict';
import {templateCsv, correctionCsv, readImportFile, InvalidImportFile} from './csv.ts';

const page = {applicationId: 'app', pageId: 'page'};
const template = {runtime: {formId: 'form', formVersion: 7}, maxRows: 100,
  columns: [{fieldId: 'id-name', label: '=2+1'}, {fieldId: 'id-note', label: 'Note'}]};
const id = '4cc34fd6-cc88-4942-821a-4ebca7521955';
const headers = templateCsv(page, template, id, 'Row key', column => column.label);

test('UTF-8 spreadsheet template keeps stable batch and field identities; strings preserve commas, multiline text and leading zeros', () => {
  assert.ok(headers.includes(`"'=2+1"`));
  const file = readImportFile(headers + 'sp001,"供应商,一","A""B\nC"\r\n\r\nsp002,00023,end', page, template);
  assert.deepEqual(file.positions.map(row => row.number), [4,6]);
  assert.equal(file.batch.batchId, 'v2:' + id);
  assert.deepEqual(file.batch.columns,['id-name', 'id-note']);
  assert.deepEqual(file.batch.rows[0], {key: 'sp001', cells: ['供应商,一','A"B\nC']});
  assert.equal(file.batch.rows[1].cells[0], '00023');
});

test('rejects invalid format, discarded cells, duplicate headers, oversized and stale or cross-page templates', () => {
  for (const input of [headers + 'abc,missing', headers + 'abc,"unfinished,end', headers + 'abc,"closed"oops,end',
    headers.replace('id:id-note','id:id-name') + 'a,b,c', headers]) {
    assert.throws(() => readImportFile(input, page, template), InvalidImportFile);
  }
  assert.throws(() => readImportFile(headers + 'a,b,c', {...page,pageId:'other'}, template), /scope/);
  assert.throws(() => readImportFile(headers + 'a,b,c', page, {...template,runtime:{...template.runtime,formVersion:8}}), /scope/);
  assert.throws(() => readImportFile(headers + 'a,b,c\n'.repeat(101), page, template), /size/);
});

test('old templates keep their receipt namespace and blank spreadsheet rows do not consume the data budget', () => {
  const original = headers.replace('SimplePoint CSV v2', 'SimplePoint CSV v1');
  assert.equal(readImportFile(original + 'a,b,c', page, template).batch.batchId, id);
  const file = readImportFile(headers + 'a,b,c\r\n' + ',,\r\n'.repeat(200) + 'z,y,x', page, {...template, maxRows: 2});
  assert.deepEqual(file.positions.map(row => row.number), [4, 205]);
  assert.throws(() => readImportFile(headers + 'a,b,c\nz,y,x\nk,k,k', page, {...template, maxRows: 2}), /size/);
});

test('correction download replaces only confirmed rejected row keys in the original uploaded text', () => {
  const source = headers + 'ok,=sum(A1),00023\r\n\r\n"with,comma",  -2,"multi\nline"\r\nnot-yet,plain,@literal\n"last",A,B';
  const file = readImportFile(source, page, template);
  const results = [{row: 4, status: 'INVALID', retryKey: 'key4'}, {row: 2, status: 'INVALID', retryKey: 'key2'},
    {row: 1, status: 'SAVED'}, {row: 3, status: 'READY'}];
  const copy = correctionCsv(file, results);
  assert.equal(copy, source.replace('"with,comma"', '"key2"').replace('"last"', '"key4"'));
  const parsed = readImportFile(copy, page, template);
  assert.equal(parsed.batch.batchId, file.batch.batchId);
  assert.deepEqual(parsed.batch.rows.map(r => r.cells), file.batch.rows.map(r => r.cells));
  assert.equal(correctionCsv(file, []), source);
});
