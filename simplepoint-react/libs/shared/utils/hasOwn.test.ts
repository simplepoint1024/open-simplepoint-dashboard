import {describe, expect, it} from 'vitest';
import {hasOwn} from './hasOwn.ts';

describe('hasOwn', () => {
  it('detects own properties including undefined values, numeric keys, and symbol keys while ignoring inherited ones', () => {
    const sym = Symbol('tag');
    const plain = {a: 1, b: undefined, 0: 'zero', [sym]: true};

    expect(hasOwn(plain, 'a')).toBe(true);
    expect(hasOwn(plain, 'b')).toBe(true);
    expect(hasOwn(plain, 0)).toBe(true);
    expect(hasOwn(plain, sym)).toBe(true);
    expect(hasOwn(plain, 'missing')).toBe(false);
    expect(hasOwn(plain, 'toString')).toBe(false);
    expect(hasOwn(plain, 'valueOf')).toBe(false);
  });

  it('works safely on null-prototype objects and objects shadowing hasOwnProperty', () => {
    const sym = Symbol('nullProtoSym');
    const nullProto = Object.assign(Object.create(null) as Record<PropertyKey, unknown>, {
      key: 'value',
      [sym]: 42,
    });
    expect(hasOwn(nullProto, 'key')).toBe(true);
    expect(hasOwn(nullProto, sym)).toBe(true);
    expect(hasOwn(nullProto, 'missing')).toBe(false);

    const shadowed = {hasOwnProperty: () => false, present: true};
    expect(hasOwn(shadowed, 'present')).toBe(true);
    expect(hasOwn(shadowed, 'hasOwnProperty')).toBe(true);
    expect(hasOwn(shadowed, 'absent')).toBe(false);
  });
});
