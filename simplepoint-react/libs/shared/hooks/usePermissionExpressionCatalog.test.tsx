import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {renderHook, waitFor} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredTenantId} from '../api/contextId';
import {type PermissionCatalog, permissionCatalogKey} from '../api/permissionCatalog';
import {scopedQueryKey} from '../api/queryScope';
import {PageLifecycleContext} from '../page/context';
import {usePermissionExpressionCatalog} from './usePermissionExpressionCatalog';

describe('usePermissionExpressionCatalog', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
    setStoredContextId('c1', 't1');
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    localStorage.clear();
    vi.restoreAllMocks();
  });

  function createWrapper(client: QueryClient) {
    return function Wrapper({children}: {children: ReactNode}) {
      return (
        <QueryClientProvider client={client}>
          <PageLifecycleContext.Provider value={{active: true, reportRetention: () => {}}}>
            {children}
          </PageLifecycleContext.Provider>
        </QueryClientProvider>
      );
    };
  }

  it('stays disabled when resourceCode is absent and fetches catalog when provided', async () => {
    const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          'users.view': {
            models: [{properties: {name: {type: 'string', title: 'Name', operators: ['EQ'], values: []}}}],
          },
        }),
        {status: 200, headers: {'content-type': 'application/json'}},
      ),
    );
    globalThis.fetch = fetchMock;

    renderHook(() => usePermissionExpressionCatalog(undefined), {wrapper: createWrapper(client)});
    await new Promise((r) => setTimeout(r, 20));
    expect(fetchMock).not.toHaveBeenCalled();

    const {result} = renderHook(() => usePermissionExpressionCatalog('users.view'), {
      wrapper: createWrapper(client),
    });

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(fetchMock).toHaveBeenCalledWith(
      '/common/data-scopes/expression/catalog?resourceCode=users.view',
      expect.anything(),
    );
    expect(result.current.data?.['users.view']?.models[0].properties.name.title).toBe('Name');
    client.clear();
  });

  it('seeds initialData from a fresh cached full permission catalog snapshot without immediate refetch', () => {
    const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const fetchMock = vi.fn<typeof fetch>();
    globalThis.fetch = fetchMock;

    const fullCatalog: PermissionCatalog = {
      'roles.view': {
        models: [{properties: {code: {type: 'string', title: 'Code', operators: ['EQ'], values: []}}}],
      },
    };
    client.setQueryData(scopedQueryKey(['t1', null, 'c1'], permissionCatalogKey), fullCatalog, {
      updatedAt: Date.now(),
    });

    const {result} = renderHook(() => usePermissionExpressionCatalog('roles.view'), {
      wrapper: createWrapper(client),
    });

    expect(result.current.data).toEqual(fullCatalog);
    expect(fetchMock).not.toHaveBeenCalled();
    client.clear();
  });
});
