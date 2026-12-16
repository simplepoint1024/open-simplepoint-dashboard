import assert from 'node:assert/strict';
import test from 'node:test';
import {hasOwn} from './hasOwn.ts';

test('hasOwn checks own properties across plain, shadowed, and null-prototype objects', () => {
  const plain = {a: 1, b: undefined};
  assert.equal(hasOwn(plain, 'a'), true);
  assert.equal(hasOwn(plain, 'b'), true);
  assert.equal(hasOwn(plain, 'toString'), false);

  const nullProto = Object.assign(Object.create(null), {key: 'value'});
  assert.equal(hasOwn(nullProto, 'key'), true);
  assert.equal(hasOwn(nullProto, 'missing'), false);

  const shadowed = {hasOwnProperty: () => false, present: true};
  assert.equal(hasOwn(shadowed, 'present'), true);
  assert.equal(hasOwn(shadowed, 'hasOwnProperty'), true);
  assert.equal(hasOwn(shadowed, 'absent'), false);
});
