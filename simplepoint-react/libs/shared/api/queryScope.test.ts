import {CancelledError, QueryClient} from '@tanstack/react-query';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from './contextId';
import {
  bindQueryScope,
  cancelInactiveScopedQuery,
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  type QueryScope,
  scopedPagePlaceholder,
  scopedQueryKey,
  scopedQueryOptions,
  subscribeQueryScope,
} from './queryScope';

describe('queryScope', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
  });

  describe('getQueryScopeSnapshot and scopedQueryKey', () => {
    it('builds stable scope snapshots and keys from stored tenant, role, and context', () => {
      expect(getQueryScopeSnapshot()).toBe(EMPTY_QUERY_SCOPE);

      setStoredTenantId('t1');
      expect(getQueryScopeSnapshot()).toBe(JSON.stringify(['t1', null, null]));

      setStoredRoleId('r1', 't1');
      expect(getQueryScopeSnapshot()).toBe(JSON.stringify(['t1', 'r1', null]));

      setStoredContextId('c1', 't1', 'r1');
      expect(getQueryScopeSnapshot()).toBe(JSON.stringify(['t1', 'r1', 'c1']));

      expect(scopedQueryKey(['t1', 'r1', 'c1'], ['users', 1])).toEqual([
        'simplepoint.query-scope',
        't1',
        'r1',
        'c1',
        'users',
        1,
      ]);
    });
  });

  describe('subscribeQueryScope', () => {
    it('notifies only when the active snapshot actually changes and cleans up on unsubscribe', () => {
      const onChange = vi.fn();
      const unsubscribe = subscribeQueryScope(onChange);

      // Event with unchanged storage must be ignored.
      window.dispatchEvent(new CustomEvent('sp-set-tenant', {detail: 'ignored'}));
      expect(onChange).not.toHaveBeenCalled();

      setStoredTenantId('t1');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));
      expect(onChange).toHaveBeenCalledTimes(1);

      setStoredRoleId('r1', 't1');
      window.dispatchEvent(new CustomEvent('sp-set-role'));
      expect(onChange).toHaveBeenCalledTimes(2);

      setStoredContextId('c1', 't1', 'r1');
      window.dispatchEvent(new CustomEvent('sp-set-context-id'));
      expect(onChange).toHaveBeenCalledTimes(3);

      setStoredTenantId('t2');
      window.dispatchEvent(new Event('storage'));
      expect(onChange).toHaveBeenCalledTimes(4);

      unsubscribe();
      setStoredTenantId('t3');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));
      expect(onChange).toHaveBeenCalledTimes(4);
    });

    it('returns a no-op unsubscribe when window is undefined', () => {
      const originalWindow = globalThis.window;
      Object.defineProperty(globalThis, 'window', {configurable: true, value: undefined});
      try {
        const unsub = subscribeQueryScope(vi.fn());
        expect(() => unsub()).not.toThrow();
      } finally {
        Object.defineProperty(globalThis, 'window', {configurable: true, value: originalWindow});
      }
    });
  });

  describe('scopedPagePlaceholder', () => {
    it('retains previous page data only for identical scope and resource prefix', () => {
      setStoredTenantId('t1');
      setStoredRoleId('r1', 't1');
      setStoredContextId('c1', 't1', 'r1');
      const scope: QueryScope = ['t1', 'r1', 'c1'];
      const placeholder = scopedPagePlaceholder<string[]>(scope, ['users']);

      expect(placeholder(['a'], {queryKey: scopedQueryKey(scope, ['users', {page: 1}])})).toEqual(['a']);
      expect(placeholder(['a'], {queryKey: scopedQueryKey(scope, ['roles', {page: 1}])})).toBeUndefined();
      expect(placeholder(['a'], undefined)).toBeUndefined();

      // Drift scope
      setStoredTenantId('t2');
      expect(placeholder(['a'], {queryKey: scopedQueryKey(scope, ['users', {page: 1}])})).toBeUndefined();
    });
  });

  describe('scopedQueryOptions', () => {
    it('runs fetchFn when scope matches and signal is not aborted', async () => {
      setStoredTenantId('t1');
      const scope: QueryScope = ['t1', null, null];
      const fetchFn = vi.fn(async () => 'payload');
      const opts = scopedQueryOptions(scope, ['items'], fetchFn);

      const controller = new AbortController();
      const result = await opts.queryFn({
        queryKey: opts.queryKey,
        signal: controller.signal,
        meta: undefined,
        client: new QueryClient(),
      });

      expect(result).toBe('payload');
      expect(fetchFn).toHaveBeenCalledTimes(1);
    });

    it('throws CancelledError before calling fetchFn when scope changed or signal is already aborted', async () => {
      setStoredTenantId('t2');
      const scope: QueryScope = ['t1', null, null];
      const fetchFn = vi.fn(async () => 'should-not-run');
      const opts = scopedQueryOptions(scope, ['items'], fetchFn);
      const client = new QueryClient();

      await expect(
        opts.queryFn({queryKey: opts.queryKey, signal: new AbortController().signal, meta: undefined, client}),
      ).rejects.toBeInstanceOf(CancelledError);
      expect(fetchFn).not.toHaveBeenCalled();

      // Same scope, already aborted
      setStoredTenantId('t1');
      const aborted = new AbortController();
      aborted.abort();
      await expect(
        opts.queryFn({queryKey: opts.queryKey, signal: aborted.signal, meta: undefined, client}),
      ).rejects.toBeInstanceOf(CancelledError);
      expect(fetchFn).not.toHaveBeenCalled();
    });

    it('throws CancelledError after fetchFn resolves if signal aborted mid-flight', async () => {
      setStoredTenantId('t1');
      const scope: QueryScope = ['t1', null, null];
      const controller = new AbortController();
      const opts = scopedQueryOptions(scope, ['items'], async () => {
        controller.abort();
        return 'late-result';
      });

      await expect(
        opts.queryFn({
          queryKey: opts.queryKey,
          signal: controller.signal,
          meta: undefined,
          client: new QueryClient(),
        }),
      ).rejects.toBeInstanceOf(CancelledError);
    });
  });

  describe('cancelInactiveScopedQuery and bindQueryScope', () => {
    it('cancels only inactive exact scoped queries', async () => {
      const client = new QueryClient();
      const scope: QueryScope = ['t1', null, null];
      const spy = vi.spyOn(client, 'cancelQueries');

      client.setQueryData(scopedQueryKey(scope, ['target']), 'value');
      await cancelInactiveScopedQuery(client, scope, ['target']);

      expect(spy).toHaveBeenCalledTimes(1);
      const filter = spy.mock.calls[0][0];
      expect(filter?.exact).toBe(true);
      expect(filter?.queryKey).toEqual(scopedQueryKey(scope, ['target']));
      // Verify predicate evaluates isActive()
      expect(filter?.predicate?.({isActive: () => false} as never)).toBe(true);
      expect(filter?.predicate?.({isActive: () => true} as never)).toBe(false);
      client.clear();
    });

    it('purges stale scoped queries on install and on scope changes while preserving global queries', () => {
      const client = new QueryClient();
      setStoredTenantId('t1');
      const scope1: QueryScope = ['t1', null, null];
      const scopeOld: QueryScope = ['t0', null, null];

      client.setQueryData(['global-userinfo'], {name: 'Alice'});
      client.setQueryData(scopedQueryKey(scopeOld, ['users']), ['old']);
      client.setQueryData(scopedQueryKey(scope1, ['users']), ['current']);

      const unbind = bindQueryScope(client);

      expect(client.getQueryData(['global-userinfo'])).toEqual({name: 'Alice'});
      expect(client.getQueryData(scopedQueryKey(scopeOld, ['users']))).toBeUndefined();
      expect(client.getQueryData(scopedQueryKey(scope1, ['users']))).toEqual(['current']);

      // Switch to t2
      setStoredTenantId('t2');
      window.dispatchEvent(new CustomEvent('sp-set-tenant'));

      expect(client.getQueryData(['global-userinfo'])).toEqual({name: 'Alice'});
      expect(client.getQueryData(scopedQueryKey(scope1, ['users']))).toBeUndefined();

      unbind();
      client.clear();
    });
  });
});
