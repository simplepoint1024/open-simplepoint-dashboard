import {describe, expect, it, vi} from 'vitest';
import {businessPattern, validateBusinessPatterns} from './businessPattern.ts';

describe('businessPattern and validateBusinessPatterns', () => {
  describe('businessPattern', () => {
    it('compiles bounded RE2 expressions with Unicode code points and linear-time nested quantifiers', () => {
      const unicode = businessPattern('^[汉字日本語😀]+$');
      expect(unicode.matcher('日本語😀').find()).toBe(true);
      expect(unicode.matcher('ASCII').find()).toBe(false);

      // Nested quantifier evaluates safely in linear time without backtracking blowup
      const nested = businessPattern('^(a+)+$');
      expect(nested.matcher(`${'a'.repeat(10000)}!`).find()).toBe(false);
      expect(nested.matcher('aaa').find()).toBe(true);
    });

    it('caches compiled patterns and evicts the oldest entry beyond 128 distinct patterns', () => {
      const first = businessPattern('^cache-hit-test-[0-9]+$');
      expect(businessPattern('^cache-hit-test-[0-9]+$')).toBe(first);

      // Insert 130 unique patterns to trigger cache eviction at size >= 128
      for (let i = 0; i < 130; i += 1) {
        const compiled = businessPattern(`^evict-pattern-${i}$`);
        expect(compiled.matcher(`evict-pattern-${i}`).find()).toBe(true);
      }
      // Recompiling the evicted pattern produces a fresh valid instance
      const recompiled = businessPattern('^cache-hit-test-[0-9]+$');
      expect(recompiled.matcher('cache-hit-test-42').find()).toBe(true);
      expect(recompiled).not.toBe(first);
    });

    it('rejects blank, oversized, unsupported-syntax, or overly complex patterns', () => {
      expect(() => businessPattern('')).toThrow('Invalid business pattern');
      expect(() => businessPattern('   ')).toThrow('Invalid business pattern');
      expect(() => businessPattern('a'.repeat(513))).toThrow('Invalid business pattern');
      // Lookahead and backreference are rejected by RE2
      expect(() => businessPattern('(?=a)')).toThrow();
      expect(() => businessPattern('(a)\\1')).toThrow();
      // Bounded repetition expanding beyond 4096 RE2 instructions exceeds complexity budget
      expect(() => businessPattern('a{1000}b{1000}c{1000}d{1000}e{500}')).toThrow(
        'Business pattern exceeds complexity budget',
      );
    });
  });

  describe('validateBusinessPatterns', () => {
    it('validates nested objects and inline detail arrays while honoring custom text, fallbacks, and protected fields', () => {
      const codeErrors: string[] = [];
      const fallbackErrors: string[] = [];
      const brokenMetaErrors: string[] = [];
      const protectedAddError = vi.fn();

      const schema = {
        properties: {
          detail: {
            items: {
              properties: {
                values: {
                  properties: {
                    code: {
                      'x-business-pattern': '^[A-Z]{2}-[0-9]+$',
                      'x-validation-text': {pattern: '编号格式为 AB-123'},
                      'x-field-access': 'EDITABLE',
                    },
                    tag: {
                      'x-business-pattern': '^[a-z]+$',
                      'x-validation-text': {pattern: ''},
                    },
                    brokenMeta: {
                      'x-business-pattern': '(?=unsupported)',
                    },
                    secretReadOnly: {
                      readOnly: true,
                      'x-business-pattern': '^x$',
                    },
                    secretMasked: {
                      'x-field-access': 'MASKED',
                      'x-business-pattern': '^x$',
                    },
                    optionalEmpty: {
                      'x-business-pattern': '^[0-9]+$',
                    },
                  },
                },
              },
            },
          },
        },
      };

      validateBusinessPatterns(
        schema,
        {
          detail: [
            {
              values: {
                code: 'bad',
                tag: 'INVALID',
                brokenMeta: 'anything',
                secretReadOnly: 'masked',
                secretMasked: '***',
                optionalEmpty: '',
              },
            },
            {
              values: {
                code: 'AB-123',
                tag: 'valid',
                optionalEmpty: 123,
              },
            },
          ],
        },
        {
          detail: {
            0: {
              values: {
                code: {addError: (msg: string) => codeErrors.push(msg)},
                tag: {addError: (msg: string) => fallbackErrors.push(msg)},
                brokenMeta: {addError: (msg: string) => brokenMetaErrors.push(msg)},
                secretReadOnly: {addError: protectedAddError},
                secretMasked: {addError: protectedAddError},
                optionalEmpty: {addError: protectedAddError},
              },
            },
            1: {
              values: {
                code: {addError: protectedAddError},
                tag: {addError: protectedAddError},
                optionalEmpty: {addError: protectedAddError},
              },
            },
          },
        },
        'fallback-invalid',
      );

      expect(codeErrors).toEqual(['编号格式为 AB-123']);
      expect(fallbackErrors).toEqual(['fallback-invalid']);
      expect(brokenMetaErrors).toEqual(['fallback-invalid']);
      expect(protectedAddError).not.toHaveBeenCalled();
    });

    it('handles non-record schemas and missing error buckets safely without throwing', () => {
      expect(() => validateBusinessPatterns(null, 'bad', null, 'invalid')).not.toThrow();
      expect(() => validateBusinessPatterns([], 'bad', {}, 'invalid')).not.toThrow();
      expect(() =>
        validateBusinessPatterns({'x-business-pattern': '^[0-9]+$'}, 'abc', null, 'invalid'),
      ).not.toThrow();
      expect(() =>
        validateBusinessPatterns(
          {properties: {name: {'x-business-pattern': '^[0-9]+$'}}},
          {name: 'abc'},
          undefined,
          'invalid',
        ),
      ).not.toThrow();
    });
  });
});
