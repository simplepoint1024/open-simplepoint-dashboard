import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {renderHook, waitFor} from '@testing-library/react';
import type {ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredTenantId} from '../api/contextId';
import {createTranslator} from '../i18n/translator';
import {PageLifecycleContext} from '../page/context';
import {usePermissionLabels} from './usePermissionLabels';

describe('usePermissionLabels', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
    setStoredContextId('c1', 't1');
  });

  afterEach(() => {
    delete window.spI18n;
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

  it('does not fetch or ensure namespaces when enabled is false', async () => {
    const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const ensureMock = vi.fn();
    window.spI18n = {
      locale: 'zh-CN',
      messages: {},
      t: createTranslator({}),
      setLocale: vi.fn(),
      ensure: ensureMock,
    };
    const fetchMock = vi.fn<typeof fetch>();
    globalThis.fetch = fetchMock;

    renderHook(() => usePermissionLabels(false), {wrapper: createWrapper(client)});
    await new Promise((r) => setTimeout(r, 20));

    expect(fetchMock).not.toHaveBeenCalled();
    expect(ensureMock).not.toHaveBeenCalled();
    client.clear();
  });

  it('fetches presentation metadata, ensures derived i18n namespaces, and builds permission labels', async () => {
    const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
    const ensureMock = vi.fn(async (_ns: string[]) => {});
    const messages = {
      'users.title': '用户管理',
      'custom.field.email': '邮箱地址',
    };
    window.spI18n = {
      locale: 'perm-labels-zh',
      messages,
      t: createTranslator(messages),
      setLocale: vi.fn(),
      ensure: ensureMock,
    };

    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          pages: {
            'users.view': {
              title: 'i18n:users.title',
              models: [
                {
                  model: 'User',
                  properties: {
                    email: {title: 'i18n:custom.field.email'},
                    plain: {title: '普通字段'},
                  },
                },
              ],
            },
          },
          dataRules: {},
          fieldRules: {},
          organizations: {},
        }),
        {status: 200, headers: {'content-type': 'application/json'}},
      ),
    );
    globalThis.fetch = fetchMock;

    const {result} = renderHook(() => usePermissionLabels(), {wrapper: createWrapper(client)});

    await waitFor(() => expect(result.current.isSuccess).toBe(true));
    expect(fetchMock).toHaveBeenCalledWith('/common/data-scopes/presentation', expect.anything());
    expect(result.current.labels.page('users.view')).toBe('用户管理');
    expect(result.current.labels.fieldKey('User#email', 'users.view')).toBe('邮箱地址');

    await waitFor(() => {
      const ensuredSets = ensureMock.mock.calls.map(([ns]) => ns);
      expect(ensuredSets.some((ns: string[]) => ns.includes('custom') && ns.includes('users'))).toBe(true);
    });
    client.clear();
  });
});
