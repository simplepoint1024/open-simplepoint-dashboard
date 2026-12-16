import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {renderHook, waitFor} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {PageLifecycleContext, type PageLifecycle} from '../page/context';
import {setStoredContextId, setStoredTenantId} from './contextId';
import {del, get, post, put, useData, usePage} from './methods';

function createWrapper(client: QueryClient, active = true) {
  const lifecycle: PageLifecycle = {
    active,
    location: '/users',
    reportRetention: () => {},
  };
  return function Wrapper({children}: {children: ReactNode}) {
    return (
      <QueryClientProvider client={client}>
        <PageLifecycleContext.Provider value={lifecycle}>{children}</PageLifecycleContext.Provider>
      </QueryClientProvider>
    );
  };
}

describe('api methods and query hooks', () => {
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

  describe('HTTP helpers (get, post, put, del)', () => {
    it('delegates GET, POST, PUT, and DELETE requests with expected URLs, methods, and bodies', async () => {
      const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/csrf') {
          return new Response(
            JSON.stringify({token: 't', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
            {status: 200, headers: {'content-type': 'application/json'}},
          );
        }
        return new Response(JSON.stringify({ok: true}), {
          status: 200,
          headers: {'content-type': 'application/json'},
        });
      });
      globalThis.fetch = fetchMock;

      await get('/common/i18n/messages', {locale: 'en-US'});
      expect(fetchMock).toHaveBeenCalledWith('/common/i18n/messages?locale=en-US', expect.objectContaining({method: 'GET'}));

      await post('/workflow/items', {title: 'New'});
      const postCall = fetchMock.mock.calls.find(([url]) => url === '/workflow/items');
      expect(postCall?.[1]?.method).toBe('POST');
      expect(postCall?.[1]?.body).toBe('{"title":"New"}');

      await put('/workflow/items/1', {title: 'Updated'});
      const putCall = fetchMock.mock.calls.find(([url]) => url === '/workflow/items/1');
      expect(putCall?.[1]?.method).toBe('PUT');
      expect(putCall?.[1]?.body).toBe('{"title":"Updated"}');

      await del('/workflow/items', 'id-1');
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/workflow/items?ids=id-1' && init?.method === 'DELETE')).toBe(true);

      await del('/workflow/items', [1, '2']);
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/workflow/items?ids=1%2C2' && init?.method === 'DELETE')).toBe(true);

      await del('/workflow/items', []);
      expect(fetchMock.mock.calls.some(([url, init]) => url === '/workflow/items' && init?.method === 'DELETE')).toBe(true);
    });
  });

  describe('useData and usePage', () => {
    it('runs scoped queries for string and tuple keys when page is active and enabled', async () => {
      const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
      const dataFetch = vi.fn(async () => ({name: 'Alice'}));
      const pageFetch = vi.fn(async () => ({
        content: [{id: '1'}],
        page: {size: 50, number: 0, totalElements: 1, totalPages: 1},
      }));

      const {result: dataHook} = renderHook(() => useData('user-detail', dataFetch), {
        wrapper: createWrapper(client, true),
      });
      const {result: pageHook} = renderHook(
        () => usePage(['users', 0], pageFetch, {enabled: () => true}),
        {wrapper: createWrapper(client, true)},
      );

      await waitFor(() => expect(dataHook.current.isSuccess).toBe(true));
      await waitFor(() => expect(pageHook.current.isSuccess).toBe(true));

      expect(dataHook.current.data).toEqual({name: 'Alice'});
      expect(pageHook.current.data?.content).toEqual([{id: '1'}]);
      client.clear();
    });

    it('disables queries when page is inactive or options.enabled returns false', async () => {
      const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
      const inactiveFetch = vi.fn(async () => 'never');
      const disabledPageFetch = vi.fn(async () => ({
        content: [],
        page: {size: 50, number: 0, totalElements: 0, totalPages: 0},
      }));

      renderHook(() => useData(['inactive-data'], inactiveFetch), {
        wrapper: createWrapper(client, false),
      });
      renderHook(() => usePage('disabled-page', disabledPageFetch, {enabled: false}), {
        wrapper: createWrapper(client, true),
      });
      renderHook(() => useData('fn-disabled', inactiveFetch, {enabled: () => false}), {
        wrapper: createWrapper(client, true),
      });

      await new Promise((r) => setTimeout(r, 20));
      expect(inactiveFetch).not.toHaveBeenCalled();
      expect(disabledPageFetch).not.toHaveBeenCalled();
      client.clear();
    });
  });
});
