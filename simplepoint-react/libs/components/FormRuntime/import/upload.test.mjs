import test from 'node:test';
import assert from 'node:assert/strict';
import {
  classifyImportFilename,
  isSignedTemplateCsv,
  parseContentDispositionFilename,
  spreadsheetColumnLetter,
  summarizeImportResults,
} from './upload.ts';

test('classifies .xlsx and .csv filenames case-insensitively and rejects unsupported extensions', () => {
  assert.equal(classifyImportFilename('orders.xlsx'), 'xlsx');
  assert.equal(classifyImportFilename('  ORDERS.XLSX  '), 'xlsx');
  assert.equal(classifyImportFilename('records.CSV'), 'csv');
  assert.equal(classifyImportFilename('archive.xls'), 'unsupported');
  assert.equal(classifyImportFilename('payload.json'), 'unsupported');
});

test('detects SimplePoint signed CSV templates while leaving plain CSV files for direct upload', () => {
  assert.equal(isSignedTemplateCsv('\uFEFF"SimplePoint CSV v2","uuid","app","page","form","1"\r\n'), true);
  assert.equal(isSignedTemplateCsv('"SimplePoint CSV v1","uuid","app","page","form","1"\n'), true);
  assert.equal(isSignedTemplateCsv('SimplePoint CSV v2,uuid,app,page,form,1\n'), true);
  assert.equal(isSignedTemplateCsv('\uFEFF*名称,金额,状态\r\n办公用品,100,草稿\r\n'), false);
  assert.equal(isSignedTemplateCsv('title,amount\nTest,12\n'), false);
});

test('parses RFC 5987 and quoted Content-Disposition filenames safely', () => {
  assert.equal(
    parseContentDispositionFilename(
      `attachment; filename="fallback.xlsx"; filename*=UTF-8''%E9%87%87%E8%B4%AD%E5%8D%95-import-template.xlsx`,
      'default.xlsx',
    ),
    '采购单-import-template.xlsx',
  );
  assert.equal(
    parseContentDispositionFilename('attachment; filename="orders-import-template.xlsx"', 'default.xlsx'),
    'orders-import-template.xlsx',
  );
  assert.equal(
    parseContentDispositionFilename('attachment; filename="../../evil/orders.xlsx"', 'default.xlsx'),
    'orders.xlsx',
  );
  assert.equal(parseContentDispositionFilename(null, '采购单-import-template.xlsx'), '采购单-import-template.xlsx');
});

test('maps spreadsheet column letters and summarizes row statuses', () => {
  assert.equal(spreadsheetColumnLetter(1), 'A');
  assert.equal(spreadsheetColumnLetter(26), 'Z');
  assert.equal(spreadsheetColumnLetter(27), 'AA');
  assert.equal(spreadsheetColumnLetter(0), '');

  const summary = summarizeImportResults([
    {row: 1, status: 'READY', issues: []},
    {row: 2, status: 'READY', issues: []},
    {row: 3, status: 'INVALID', issues: [{column: 1, messageKey: 'app.import.missingValue'}]},
    {row: 4, status: 'SAVED', issues: []},
  ]);
  assert.deepEqual(summary, {total: 4, ready: 2, saved: 1, invalid: 1});
});
