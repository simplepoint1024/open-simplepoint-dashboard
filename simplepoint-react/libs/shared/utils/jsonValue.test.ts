import {describe, expect, it} from 'vitest';
import {emptyJsonValue, jsonValue} from './jsonValue.ts';

describe('jsonValue and emptyJsonValue', () => {
  describe('jsonValue canonicalization', () => {
    it('canonicalizes primitives, strings, escapes, valid surrogate pairs, arrays, and sorted-key objects', () => {
      expect(jsonValue('null')).toEqual({canonical: 'null', empty: true});
      expect(jsonValue('true')).toEqual({canonical: 'true', empty: false});
      expect(jsonValue('false')).toEqual({canonical: 'false', empty: false});

      expect(jsonValue('""')).toEqual({canonical: '""', empty: true});
      expect(jsonValue('"   \\t\\n"')).toEqual({canonical: '"   \\t\\n"', empty: true});
      expect(jsonValue('"hello \\"world\\" \\\\ 😀 \\uD83D\\uDE00"')).toEqual({
        canonical: '"hello \\"world\\" \\\\ 😀 😀"',
        empty: false,
      });

      expect(jsonValue('  {  }  ')).toEqual({canonical: '{}', empty: true});
      expect(jsonValue('\t[\r\n]\n')).toEqual({canonical: '[]', empty: true});
      expect(jsonValue('{"b": 2, "a": [true, false, null, "x"]}')).toEqual({
        canonical: '{"a":[true,false,null,"x"],"b":2}',
        empty: false,
      });
    });

    it('canonicalizes exact lossless decimal numbers without IEEE-754 coercion', () => {
      expect(jsonValue('0')).toEqual({canonical: '0', empty: false});
      expect(jsonValue('-0')).toEqual({canonical: '0', empty: false});
      expect(jsonValue('0.000')).toEqual({canonical: '0', empty: false});
      expect(jsonValue('-0e5')).toEqual({canonical: '0', empty: false});

      expect(jsonValue('1.500')).toEqual({canonical: '1.5', empty: false});
      expect(jsonValue('-1.500')).toEqual({canonical: '-1.5', empty: false});
      expect(jsonValue('100.0')).toEqual({canonical: '100', empty: false});
      expect(jsonValue('1e3')).toEqual({canonical: '1000', empty: false});
      expect(jsonValue('1.5e-3')).toEqual({canonical: '0.0015', empty: false});
      expect(jsonValue('-2.5E+2')).toEqual({canonical: '-250', empty: false});

      // Preserves precision well beyond Number.MAX_SAFE_INTEGER
      expect(jsonValue('90071992547409931234567890.000000000100')).toEqual({
        canonical: '90071992547409931234567890.0000000001',
        empty: false,
      });
    });

    it('rejects non-strings, syntax errors, duplicate keys, lone surrogates, and trailing garbage', () => {
      expect(() => jsonValue(null)).toThrow('Invalid JSON value');
      expect(() => jsonValue(123)).toThrow('Invalid JSON value');
      expect(() => jsonValue({})).toThrow('Invalid JSON value');
      expect(() => jsonValue(`"${'x'.repeat(1048575)}"`)).toThrow('Invalid JSON value');

      const invalidSources = [
        '',
        '   ',
        '"unterminated',
        '"lone high \\uD800"',
        '"lone high before char \\uD800a"',
        '"lone low \\uDC00"',
        '{a:1}',
        '{"a":1,"a":2}',
        '{"a" 1}',
        '{"a":1',
        '{"a":1,}',
        '{"a":1 "b":2}',
        '[1,2',
        '[1,]',
        '[1 2]',
        '01',
        '+1',
        'NaN',
        'undefined',
        '{} extra',
        '1 2',
      ];
      for (const bad of invalidSources) {
        expect(() => jsonValue(bad)).toThrow();
      }
    });

    it('enforces depth, node count, number scale, number length, and canonical output budgets', () => {
      // Exact depth boundary (64 containers with a scalar inside) succeeds; 65 fails
      const depth64 = `${'['.repeat(64)}0${']'.repeat(64)}`;
      expect(jsonValue(depth64)).toEqual({canonical: depth64, empty: false});
      expect(() => jsonValue(`[${depth64}]`)).toThrow('complexity budget');

      // Exact node boundary (1 array + 9999 elements = 10000 nodes) succeeds; 10001 fails
      expect(jsonValue(`[${'0,'.repeat(9998)}0]`).empty).toBe(false);
      expect(() => jsonValue(`[${'0,'.repeat(9999)}0]`)).toThrow('complexity budget');

      // Scale > 1000 before stripping trailing zeros
      expect(() => jsonValue(`0.${'0'.repeat(1000)}1`)).toThrow('complexity budget');
      // Scale becomes -1001 after stripping trailing zeros from 100e999
      expect(() => jsonValue('100e999')).toThrow('complexity budget');
      // Canonical number exceeds 2000 characters
      expect(() => jsonValue(`${'1'.repeat(1500)}e600`)).toThrow('complexity budget');
      expect(() => jsonValue('1'.repeat(2001))).toThrow();

      // Expanded canonical output exceeds 1,048,576 bytes from a compact scientific-notation array
      const hugeCanonical = `[${Array.from({length: 1050}, () => '1e1000').join(',')}]`;
      expect(hugeCanonical.length).toBeLessThan(1048576);
      expect(() => jsonValue(hugeCanonical)).toThrow('complexity budget');
    });
  });

  describe('emptyJsonValue', () => {
    it('classifies missing, blank, empty JSON containers/null/blank strings as empty, and populated or malformed inputs as non-empty', () => {
      for (const empty of [undefined, null, '', '   ', ' \u3000', '{}', '[]', 'null', '""', '"   "']) {
        expect(emptyJsonValue(empty)).toBe(true);
      }
      for (const nonEmpty of ['{"a":1}', '[0]', 'false', '0', '"x"', 'invalid', '{', {}, []]) {
        expect(emptyJsonValue(nonEmpty)).toBe(false);
      }
    });
  });
});
