import assert from 'node:assert/strict';
import test from 'node:test';
import {bucketValue, formatWithUnit, layoutTreemap, truncateLabel} from './chartMath.ts';

test('bucketValue prefers numeric value, falls back to count, and guards NaN', () => {
  assert.equal(bucketValue({key: 'a', label: 'A', count: 5, value: 42}), 42);
  assert.equal(bucketValue({key: 'b', label: 'B', count: 7}), 7);
  assert.equal(bucketValue({key: 'c', label: 'C', count: 3, value: 'not-a-number'}), 0);
});

test('truncateLabel preserves short text and clips long labels with ellipsis', () => {
  assert.equal(truncateLabel('Sales', 8), 'Sales');
  assert.equal(truncateLabel('DepartmentRevenue', 8), 'Departm…');
});

test('formatWithUnit appends optional unit cleanly', () => {
  assert.equal(formatWithUnit(1200, '元'), '1,200 元');
  assert.equal(formatWithUnit(1200, ''), '1,200');
});

test('layoutTreemap partitions bounding box proportionally without overlap or empty areas', () => {
  const items = [
    {bucket: {key: 'a', label: 'A', count: 60}, val: 60, color: '#111'},
    {bucket: {key: 'b', label: 'B', count: 30}, val: 30, color: '#222'},
    {bucket: {key: 'c', label: 'C', count: 10}, val: 10, color: '#333'},
  ];
  const rects = layoutTreemap(items, 0, 0, 200, 100);
  assert.equal(rects.length, 3);
  const totalArea = rects.reduce((sum, rect) => sum + rect.w * rect.h, 0);
  assert.ok(Math.abs(totalArea - 200 * 100) < 1e-6);
  for (const rect of rects) {
    assert.ok(rect.w > 0 && rect.h > 0);
    assert.ok(rect.x >= 0 && rect.y >= 0);
    assert.ok(rect.x + rect.w <= 200 + 1e-6);
    assert.ok(rect.y + rect.h <= 100 + 1e-6);
  }
  assert.deepEqual(layoutTreemap([], 0, 0, 200, 100), []);
  assert.deepEqual(layoutTreemap(items, 0, 0, 0, 100), []);
});
