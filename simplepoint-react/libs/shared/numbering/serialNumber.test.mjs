import assert from 'node:assert/strict';
import test from 'node:test';
import {customNumberPreset, previewSerialNumber} from './serialNumber.ts';

test('daily numbering uses the selected business date and pads both example counters', () => {
  const rule = {...customNumberPreset('DAY', 'Asia/Shanghai'), expression: '采购-{date:yyyyMMdd}-{seq:4}', start: 7};
  assert.deepEqual(previewSerialNumber(rule, new Date('2026-12-03T16:00:00Z'))?.samples,
    ['采购-20261204-0007', '采购-20261204-0008']);
});

test('invalid tokens, incomplete periods and excessive widths cannot be applied', () => {
  const rule = customNumberPreset('DAY');
  for (const expression of ['{seq:4}', '{date:yyMMdd}-{seq:4}', '{date:yyyyMMdd}-{seq:4}-{seq:4}',
    '{date:yyyyMMdd}-{seq:19}', '{date:yyyyMMdd}-{eval:code}', '{date:yyyyMMdd}\n{seq:4}']) {
    assert.equal(previewSerialNumber({...rule, expression}), undefined);
  }
  assert.equal(previewSerialNumber(rule, new Date(), 20), undefined);
});

test('visual formats round-trip without changing advanced or invalid expressions', async () => {
  const {serialFormatInput, serialExpression, serialPresetFormat} = await import('./serialNumber.ts');
  for (const reset of ['NEVER', 'DAY', 'MONTH', 'YEAR']) {
    const parts = serialPresetFormat(reset);
    assert.equal(parts.kind, 'parts');
    assert.deepEqual(serialFormatInput(serialExpression(parts)), parts);
  }
  const rule = '采购-{date:yyyy-MM}-{seq:5}';
  assert.deepEqual(serialFormatInput(rule), {kind: 'parts', prefix: '采购-', date: 'yyyy-MM', separator: '-', width: 5});
  for (const expression of ['{seq:1}2', '{date:yyyy}{date:yyyyMMdd}{seq:3}', '{seq:0}', '{seq:1}\n', '{date:bad}{seq:1}']) {
    assert.deepEqual(serialFormatInput(expression), {kind: 'expression', expression});
    assert.equal(serialExpression(serialFormatInput(expression)), expression);
  }
});
