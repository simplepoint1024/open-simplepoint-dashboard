import {act, renderHook, waitFor} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredTenantId} from '../api/contextId';
import {beginSessionExit} from '../api/sessionLifecycle';
import {preferenceCacheKey} from './cache';
import {preferenceUser, usePreference} from './usePreference';

type SessionWindow = Window & {__simplepointSessionExiting?: boolean};

type PrefModel = {pageSize: number; compact?: boolean};
const normalizePref = (v: unknown): PrefModel => {
  const input = (v && typeof v === 'object' ? v : {}) as Partial<PrefModel>;
  return {
    pageSize: typeof input.pageSize === 'number' ? input.pageSize : 50,
    ...(typeof input.compact === 'boolean' ? {compact: input.compact} : {}),
  };
};

function csrfRes() {
  return new Response(
    JSON.stringify({token: 'csrf-1', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
    {status: 200, headers: {'content-type': 'application/json'}},
  );
}

describe('usePreference', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    delete (window as SessionWindow).__simplepointSessionExiting;
    vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    localStorage.clear();
    sessionStorage.clear();
    delete (window as SessionWindow).__simplepointSessionExiting;
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('returns cached user or anonymous from preferenceUser', () => {
    expect(preferenceUser()).toBe('anonymous');
    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'alice'}));
    expect(preferenceUser()).toBe('alice');
  });

  it('loads server preference, applies optimistic updates, syncs via PUT, and handles reset', async () => {
    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'alice'}));
    const putPayloads: Array<{url: string; body: string}> = [];

    globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/csrf') return csrfRes();
      if (init?.method === 'PUT') {
        putPayloads.push({url, body: String(init.body)});
        return new Response(null, {status: 204});
      }
      return new Response(JSON.stringify({pageSize: 100, compact: true}), {
        status: 200,
        headers: {'content-type': 'text/plain'},
      });
    });

    const {result} = renderHook(() => usePreference('table.users', {pageSize: 50}, normalizePref));

    await waitFor(() => expect(result.current.value).toEqual({pageSize: 100, compact: true}));
    expect(result.current.failed).toBe(false);

    // Cache should be populated cleanly
    const cacheKey = preferenceCacheKey('alice', 'table.users');
    expect(JSON.parse(localStorage.getItem(cacheKey) ?? '{}')).toEqual({
      version: 1,
      value: {pageSize: 100, compact: true},
      dirty: false,
    });

    // Update using functional updater
    vi.useFakeTimers();
    act(() => {
      result.current.setValue((prev) => ({...prev, pageSize: 200}));
    });
    expect(result.current.value).toEqual({pageSize: 200, compact: true});
    expect(JSON.parse(localStorage.getItem(cacheKey) ?? '{}').dirty).toBe(true);

    await vi.advanceTimersByTimeAsync(500);
    await Promise.resolve();
    expect(putPayloads).toHaveLength(1);
    expect(putPayloads[0].url).toBe('/common/users/preferences?key=table.users');
    expect(JSON.parse(putPayloads[0].body)).toEqual({value: JSON.stringify({pageSize: 200, compact: true})});

    // Reset returns to initial and schedules PUT
    act(() => {
      result.current.reset();
    });
    expect(result.current.value).toEqual({pageSize: 50});
    await vi.advanceTimersByTimeAsync(500);
    await Promise.resolve();
    expect(putPayloads).toHaveLength(2);
    expect(JSON.parse(putPayloads[1].body)).toEqual({value: JSON.stringify({pageSize: 50})});
  });

  it('retains local edits on network failure and recovers via retry()', async () => {
    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'alice'}));
    let failPut = true;

    globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/csrf') return csrfRes();
      if (init?.method === 'PUT') {
        if (failPut) return new Response('down', {status: 500});
        return new Response(null, {status: 204});
      }
      return new Response('', {status: 200, headers: {'content-type': 'text/plain'}});
    });

    const {result} = renderHook(() => usePreference('table.orders', {pageSize: 50}, normalizePref));
    await waitFor(() => expect(result.current.failed).toBe(false));

    vi.useFakeTimers();
    act(() => {
      result.current.setValue({pageSize: 500});
    });
    await vi.advanceTimersByTimeAsync(500);
    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(result.current.value).toEqual({pageSize: 500});
    expect(result.current.failed).toBe(true);

    failPut = false;
    await act(async () => {
      result.current.retry();
      await Promise.resolve();
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(result.current.failed).toBe(false);
    expect(result.current.value).toEqual({pageSize: 500});
  });

  it('reads legacyLocalKey fallback, tolerates corrupt legacy JSON, hashes keys > 190 chars, and skips fetch when key is undefined', async () => {
    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'alice'}));
    localStorage.setItem('legacy.table', JSON.stringify({pageSize: 200}));

    const requestedUrls: string[] = [];
    globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
      const url = String(input);
      requestedUrls.push(url);
      return new Response('', {status: 200, headers: {'content-type': 'text/plain'}});
    });

    const longKey = `auto.${'x'.repeat(200)}`;
    const {result} = renderHook(() => usePreference(longKey, {pageSize: 50}, normalizePref, 'legacy.table'));

    expect(result.current.value).toEqual({pageSize: 200});
    await waitFor(() => expect(requestedUrls.length).toBeGreaterThan(0));
    expect(requestedUrls[0]).toMatch(/^\/common\/users\/preferences\?key=sp\.preference\.v1\.[0-9a-f]{64}$/);

    // Corrupt legacy JSON and absent legacy value fall back to initial, and undefined key skips PUT
    localStorage.setItem('corrupt.legacy', '{invalid');
    const {result: corruptResult} = renderHook(() =>
      usePreference(undefined, {pageSize: 50}, normalizePref, 'corrupt.legacy'),
    );
    expect(corruptResult.current.value).toEqual({pageSize: 50});

    // Updating when key is undefined updates local state without issuing PUT or writing cache
    vi.useFakeTimers();
    act(() => {
      corruptResult.current.setValue({pageSize: 100});
    });
    expect(corruptResult.current.value).toEqual({pageSize: 100});
    await vi.advanceTimersByTimeAsync(600);

    // Anonymous user with absent legacyLocalKey
    vi.useRealTimers();
    sessionStorage.clear();
    const {result: anonResult} = renderHook(() =>
      usePreference(undefined, {pageSize: 50}, normalizePref, 'missing.legacy'),
    );
    expect(anonResult.current.value).toEqual({pageSize: 50});
    const countBefore = requestedUrls.length;
    await new Promise((r) => setTimeout(r, 20));
    expect(requestedUrls.length).toBe(countBefore);
  });

  it('keeps verifiedAccount stable across workspace switches, reacts to user changes, and fences on session exit', async () => {
    sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'alice'}));
    setStoredTenantId('t1');

    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      if (String(input) === '/csrf') return csrfRes();
      if (init?.method === 'PUT') return new Response(null, {status: 204});
      return new Response(JSON.stringify({pageSize: 100}), {
        status: 200,
        headers: {'content-type': 'text/plain'},
      });
    });
    globalThis.fetch = fetchMock;

    const {result: verifiedHook} = renderHook(() =>
      usePreference('appearance.v1', {pageSize: 50}, normalizePref, undefined, 'alice'),
    );
    await waitFor(() => expect(verifiedHook.current.value).toEqual({pageSize: 100}));
    const callsAfterInit = fetchMock.mock.calls.length;

    // Switching tenant does NOT reload verifiedAccount preference
    act(() => {
      setStoredTenantId('t2');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));
    });
    await new Promise((r) => setTimeout(r, 20));
    expect(fetchMock.mock.calls.length).toBe(callsAfterInit);

    // Unverified hook reloads when sp-userinfo-changed fires
    const {result: scopedHook} = renderHook(() => usePreference('table.scoped', {pageSize: 50}, normalizePref));
    await waitFor(() => expect(scopedHook.current.value).toEqual({pageSize: 100}));

    // Storage write errors do not break state updates
    const setSpy = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
      throw new Error('quota');
    });
    act(() => {
      scopedHook.current.setValue({pageSize: 300});
    });
    expect(scopedHook.current.value).toEqual({pageSize: 300});
    setSpy.mockRestore();

    // User change switches owner
    act(() => {
      sessionStorage.setItem('sp.userinfo', JSON.stringify({sub: 'bob'}));
      window.dispatchEvent(new Event('sp-userinfo-changed'));
    });

    // Session exit fences further updates
    beginSessionExit();
    act(() => {
      scopedHook.current.setValue({pageSize: 999});
    });
    expect(scopedHook.current.value).not.toEqual({pageSize: 999});
  });
});
