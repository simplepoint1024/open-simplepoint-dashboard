import assert from 'node:assert/strict';
import test from 'node:test';
import {
  applyColumnWidth,
  clampColumnWidth,
  computeResizedWidth,
  estimateTableScrollX,
  parseColumnPixelWidth,
} from './resizable.ts';

test('clampColumnWidth and computeResizedWidth enforce bounds and round pixels', () => {
  assert.equal(clampColumnWidth(40), 80);
  assert.equal(clampColumnWidth(2000), 1200);
  assert.equal(clampColumnWidth(182.6), 183);
  assert.equal(computeResizedWidth(150, 45.4), 195);
  assert.equal(computeResizedWidth(150, -120), 80);
});

test('parseColumnPixelWidth parses numeric and px values only', () => {
  assert.equal(parseColumnPixelWidth(200), 200);
  assert.equal(parseColumnPixelWidth('240px'), 240);
  assert.equal(parseColumnPixelWidth('12.5px'), 12.5);
  assert.equal(parseColumnPixelWidth('30%'), undefined);
  assert.equal(parseColumnPixelWidth(undefined), undefined);
});

test('estimateTableScrollX totals explicit and fallback widths with extra gutter', () => {
  assert.equal(estimateTableScrollX([{width: 120}, {width: '180px'}, {}], 150, 48), 498);
});

test('applyColumnWidth updates only the target column with clamped width', () => {
  const initial = [
    {key: 'name', label: 'Name', visible: true, width: 150},
    {key: 'code', label: 'Code', visible: true, width: 120},
  ];
  const next = applyColumnWidth(initial, 'code', 320.4);
  assert.deepEqual(next, [
    {key: 'name', label: 'Name', visible: true, width: 150},
    {key: 'code', label: 'Code', visible: true, width: 320},
  ]);
});
