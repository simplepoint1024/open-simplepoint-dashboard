import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {
  adoptLegacyAppearance,
  APPEARANCE_KEY,
  appearanceCaches,
  DEFAULT_APPEARANCE,
  initialAppearance,
  normalizeAppearance,
} from './appearance';
import {preferenceCacheKey} from './cache';

describe('appearance preferences', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  describe('normalizeAppearance', () => {
    it('accepts valid presets, modes, and sizes and defaults invalid values', () => {
      expect(normalizeAppearance({preset: 'google', mode: 'dark', size: 'small'})).toEqual({
        preset: 'google',
        mode: 'dark',
        size: 'small',
      });
      expect(normalizeAppearance({preset: 'classic', mode: 'system', size: 'large'})).toEqual({
        preset: 'classic',
        mode: 'system',
        size: 'large',
      });
      expect(normalizeAppearance({preset: 'unknown', mode: 'sepia', size: 'huge'})).toEqual(DEFAULT_APPEARANCE);
      expect(normalizeAppearance(null)).toEqual(DEFAULT_APPEARANCE);
      expect(normalizeAppearance(undefined)).toEqual(DEFAULT_APPEARANCE);
    });
  });

  describe('initialAppearance', () => {
    it('prefers cached user preference, falls back to legacy keys, then defaults', () => {
      expect(initialAppearance()).toEqual(DEFAULT_APPEARANCE);

      localStorage.setItem('sp.theme', 'dark');
      localStorage.setItem('sp.globalSize', 'small');
      expect(initialAppearance('alice')).toEqual({preset: 'classic', mode: 'dark', size: 'small'});

      localStorage.setItem(
        preferenceCacheKey('alice', APPEARANCE_KEY),
        JSON.stringify({version: 1, value: {preset: 'google', mode: 'system', size: 'large'}, dirty: false}),
      );
      expect(initialAppearance('alice')).toEqual({preset: 'google', mode: 'system', size: 'large'});
    });

    it('falls back to DEFAULT_APPEARANCE when localStorage throws', () => {
      const spy = vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      expect(initialAppearance('alice')).toEqual(DEFAULT_APPEARANCE);
      spy.mockRestore();
    });
  });

  describe('adoptLegacyAppearance', () => {
    it('does nothing when no legacy keys exist', () => {
      adoptLegacyAppearance('alice');
      expect(localStorage.length).toBe(0);
    });

    it('adopts non-default legacy choices with seedIfMissing: true and clears legacy keys', () => {
      localStorage.setItem('sp.theme', 'dark');
      localStorage.setItem('sp.globalSize', 'large');

      adoptLegacyAppearance('alice');

      const stored = JSON.parse(localStorage.getItem(preferenceCacheKey('alice', APPEARANCE_KEY)) ?? '{}');
      expect(stored).toEqual({
        version: 1,
        value: {preset: 'classic', mode: 'dark', size: 'large'},
        dirty: false,
        seedIfMissing: true,
      });
      expect(localStorage.getItem('sp.theme')).toBeNull();
      expect(localStorage.getItem('sp.globalSize')).toBeNull();
    });

    it('sets seedIfMissing: false when legacy keys match defaults and does not overwrite existing user cache', () => {
      localStorage.setItem('sp.theme', 'light');
      localStorage.setItem('sp.globalSize', 'middle');
      adoptLegacyAppearance('bob');

      expect(JSON.parse(localStorage.getItem(preferenceCacheKey('bob', APPEARANCE_KEY)) ?? '{}')).toEqual({
        version: 1,
        value: DEFAULT_APPEARANCE,
        dirty: false,
        seedIfMissing: false,
      });

      // Existing user cache must not be overwritten
      const existing = {version: 1, value: {preset: 'google', mode: 'dark', size: 'small'}, dirty: true};
      localStorage.setItem(preferenceCacheKey('bob', APPEARANCE_KEY), JSON.stringify(existing));
      localStorage.setItem('sp.theme', 'system');
      adoptLegacyAppearance('bob');

      expect(JSON.parse(localStorage.getItem(preferenceCacheKey('bob', APPEARANCE_KEY)) ?? '{}')).toEqual(existing);
      expect(localStorage.getItem('sp.theme')).toBeNull();
    });

    it('tolerates read-only storage errors during adoption', () => {
      localStorage.setItem('sp.theme', 'dark');
      const setSpy = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
        throw new Error('readonly');
      });
      expect(() => adoptLegacyAppearance('alice')).not.toThrow();
      setSpy.mockRestore();
    });
  });

  describe('appearanceCaches', () => {
    it('collects only valid serialized appearance caches for the specified users', () => {
      const aliceKey = preferenceCacheKey('alice', APPEARANCE_KEY);
      localStorage.setItem(
        aliceKey,
        JSON.stringify({version: 1, value: {preset: 'google', mode: 'dark', size: 'small'}, dirty: true}),
      );
      localStorage.setItem(preferenceCacheKey('charlie', APPEARANCE_KEY), JSON.stringify({version: 2, value: {}}));

      const collected = appearanceCaches(['alice', 'bob', 'charlie']);
      expect([...collected.keys()]).toEqual([aliceKey]);
      expect(JSON.parse(collected.get(aliceKey) ?? '{}')).toEqual({
        version: 1,
        value: {preset: 'google', mode: 'dark', size: 'small'},
        dirty: true,
      });
    });
  });
});
