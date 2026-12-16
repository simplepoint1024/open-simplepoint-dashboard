import {describe, expect, it, vi} from 'vitest';
import {createTranslator, interpolate, normalizeNamespaces} from './translator.ts';

describe('translator', () => {
  describe('interpolate', () => {
    it('returns template unchanged when params are omitted', () => {
      expect(interpolate('Hello {name}')).toBe('Hello {name}');
    });

    it('replaces flat, trimmed, direct-dotted, nested, and falsy parameters while keeping missing placeholders intact', () => {
      expect(interpolate('Hello { name }, count={count}', {name: 'Alice', count: 0})).toBe('Hello Alice, count=0');
      expect(interpolate('{flag}-{empty}-{nil}', {flag: false, empty: '', nil: null})).toBe('false--null');

      // Direct dotted property wins over nested lookup
      expect(interpolate('{a.b}', {'a.b': 'direct', a: {b: 'nested'}})).toBe('direct');
      // Nested object traversal
      expect(interpolate('{user.profile.name}', {user: {profile: {name: 'Bob'}}})).toBe('Bob');

      // Missing key or traversal across null/primitive preserves original placeholder
      expect(interpolate('{missing} {user.name} {num.deep}', {user: null, num: 42})).toBe(
        '{missing} {user.name} {num.deep}',
      );

      // Works safely with null-prototype params
      const nullProto = Object.assign(Object.create(null) as Record<string, unknown>, {key: 'val'});
      expect(interpolate('{key}-{other}', nullProto)).toBe('val-{other}');
    });
  });

  describe('createTranslator', () => {
    it('resolves existing messages with params without triggering onMissing', () => {
      const onMissing = vi.fn();
      const t = createTranslator(
        {
          'greeting.user': 'Welcome, {name}!',
          'items.count': 'Total: {count}',
        },
        {onMissing},
      );

      expect(t('greeting.user', {name: 'Jane'})).toBe('Welcome, Jane!');
      expect(t('items.count', 'Fallback {count}', {count: 5})).toBe('Total: 5');
      expect(onMissing).not.toHaveBeenCalled();
    });

    it('invokes onMissing, uses fallback or key, and ignores Object.prototype properties', () => {
      const onMissing = vi.fn();
      const t = createTranslator({known: 'Known'}, {onMissing});

      expect(t('missing.key')).toBe('missing.key');
      expect(t('missing.withFallback', 'Default {n}', {n: 3})).toBe('Default 3');
      expect(t('missing.withParams', {n: 9})).toBe('missing.withParams');
      expect(t('toString', 'Safe Fallback')).toBe('Safe Fallback');
      expect(t('constructor')).toBe('constructor');

      expect(onMissing).toHaveBeenCalledTimes(5);
      expect(onMissing).toHaveBeenCalledWith('missing.key');
      expect(onMissing).toHaveBeenCalledWith('toString');
      expect(onMissing).toHaveBeenCalledWith('constructor');
    });

    it('supports null-prototype message dictionaries and optional options', () => {
      const messages = Object.assign(Object.create(null) as Record<string, string>, {ok: 'OK'});
      const t = createTranslator(messages);
      expect(t('ok')).toBe('OK');
      expect(t('absent', 'None')).toBe('None');
    });
  });

  describe('normalizeNamespaces', () => {
    it('trims, removes blanks, deduplicates, and sorts namespaces', () => {
      expect(normalizeNamespaces([' common ', 'dna', '', '   ', 'common', 'audit', 'dna '])).toEqual([
        'audit',
        'common',
        'dna',
      ]);
      expect(normalizeNamespaces([])).toEqual([]);
    });
  });
});
