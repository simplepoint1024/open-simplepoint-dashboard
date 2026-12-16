import {describe, expect, it} from 'vitest';
import {compareDecimals, exactDecimal} from './decimal.ts';

describe('exactDecimal and compareDecimals', () => {
  describe('exactDecimal', () => {
    it('parses integers, signed decimals, leading/trailing dots, scientific notation, and high-precision strings', () => {
      expect(exactDecimal(0)).toEqual({coefficient: 0n, scale: 0});
      expect(exactDecimal(-42)).toEqual({coefficient: -42n, scale: 0});
      expect(exactDecimal(3.14)).toEqual({coefficient: 314n, scale: 2});
      expect(exactDecimal('+123.45')).toEqual({coefficient: 12345n, scale: 2});
      expect(exactDecimal('-0.001')).toEqual({coefficient: -1n, scale: 3});
      expect(exactDecimal('.5')).toEqual({coefficient: 5n, scale: 1});
      expect(exactDecimal('5.')).toEqual({coefficient: 5n, scale: 0});
      expect(exactDecimal('1.5e-3')).toEqual({coefficient: 15n, scale: 4});
      expect(exactDecimal('1.5E+3')).toEqual({coefficient: 15n, scale: -2});
      expect(exactDecimal('1e1000')).toEqual({coefficient: 1n, scale: -1000});
      expect(exactDecimal('1e-1000')).toEqual({coefficient: 1n, scale: 1000});

      // Exact precision beyond IEEE-754 double (53 bits)
      const huge = exactDecimal('123456789012345678901234567890.00000000000000000001');
      expect(huge).toEqual({
        coefficient: 12345678901234567890123456789000000000000000000001n,
        scale: 20,
      });

      // Maximum allowed length (2000 chars) succeeds
      expect(exactDecimal('1'.repeat(2000)).scale).toBe(0);
    });

    it('rejects non-numeric types, malformed strings, NaN/Infinity, oversized inputs, and out-of-bounds exponents', () => {
      for (const bad of [
        null,
        undefined,
        true,
        {},
        [],
        1n,
        '',
        '.',
        '+',
        '-',
        'abc',
        '1.2.3',
        '1e',
        ' 123',
        '123 ',
        Number.NaN,
        Number.POSITIVE_INFINITY,
        Number.NEGATIVE_INFINITY,
        '1'.repeat(2001),
      ]) {
        expect(() => exactDecimal(bad)).toThrow('Invalid decimal value');
      }

      expect(() => exactDecimal('1e1001')).toThrow('Decimal exponent out of bounds');
      expect(() => exactDecimal('1e-1001')).toThrow('Decimal exponent out of bounds');
      expect(() => exactDecimal(`1e${'9'.repeat(400)}`)).toThrow('Decimal exponent out of bounds');
    });
  });

  describe('compareDecimals', () => {
    it('compares exact values across differing scales, signs, and arbitrary precision', () => {
      expect(compareDecimals(exactDecimal('1.50'), exactDecimal('1.5'))).toBe(0);
      expect(compareDecimals(exactDecimal('100'), exactDecimal('1e2'))).toBe(0);
      expect(compareDecimals(exactDecimal('0'), exactDecimal('-0.000'))).toBe(0);

      expect(compareDecimals(exactDecimal('1.499999999999999999999'), exactDecimal('1.5'))).toBe(-1);
      expect(compareDecimals(exactDecimal('1.500000000000000000001'), exactDecimal('1.5'))).toBe(1);

      expect(compareDecimals(exactDecimal('-10.5'), exactDecimal('-2.5'))).toBe(-1);
      expect(compareDecimals(exactDecimal('-2.5'), exactDecimal('-10.5'))).toBe(1);
    });
  });
});
