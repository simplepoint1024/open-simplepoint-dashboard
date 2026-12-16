import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {cachedPreference, cachedPreferenceUser, preferenceCacheKey} from './cache';

describe('preference cache helpers', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    vi.restoreAllMocks();
  });

  it('formats versioned per-user cache keys', () => {
    expect(preferenceCacheKey('u1', 'table.users')).toBe('sp.preference.v1.u1.table.users');
  });

  it('reads and normalizes version-1 preference caches and ignores invalid or corrupt entries', () => {
    const normalize = (v: unknown) => ({count: typeof (v as {count?: unknown})?.count === 'number' ? (v as {count: number}).count : 0});

    expect(cachedPreference('missing', normalize)).toBeUndefined();

    localStorage.setItem('bad-json', '{not-json');
    expect(cachedPreference('bad-json', normalize)).toBeUndefined();

    localStorage.setItem('wrong-version', JSON.stringify({version: 2, value: {count: 5}, dirty: false}));
    expect(cachedPreference('wrong-version', normalize)).toBeUndefined();

    localStorage.setItem('clean', JSON.stringify({version: 1, value: {count: 7}, dirty: false}));
    expect(cachedPreference('clean', normalize)).toEqual({value: {count: 7}, dirty: false});

    localStorage.setItem('seeded', JSON.stringify({version: 1, value: {count: 9}, dirty: true, seedIfMissing: true}));
    expect(cachedPreference('seeded', normalize)).toEqual({value: {count: 9}, dirty: true, seedIfMissing: true});

    const spy = vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    expect(cachedPreference('clean', normalize)).toBeUndefined();
    spy.mockRestore();
  });

  it('extracts cached user identifier from sessionStorage in priority order and tolerates invalid data', () => {
    expect(cachedPreferenceUser()).toBeUndefined();

    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'sub-1', id: 'id-1', username: 'u', preferred_username: 'p'}));
    expect(cachedPreferenceUser()).toBe('sub-1');

    sessionStorage.setItem('sp.userinfo', JSON.stringify({id: 42, username: 'u'}));
    expect(cachedPreferenceUser()).toBe('42');

    sessionStorage.setItem('sp.userinfo', JSON.stringify({username: 'bob', preferred_username: 'bobby'}));
    expect(cachedPreferenceUser()).toBe('bob');

    sessionStorage.setItem('sp.userinfo', JSON.stringify({preferred_username: 'bobby'}));
    expect(cachedPreferenceUser()).toBe('bobby');

    sessionStorage.setItem('sp.userinfo', JSON.stringify({}));
    expect(cachedPreferenceUser()).toBeUndefined();

    sessionStorage.setItem('sp.userinfo', '{corrupt');
    expect(cachedPreferenceUser()).toBeUndefined();
  });
});
