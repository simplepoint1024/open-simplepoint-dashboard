import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {act, renderHook, waitFor} from '@testing-library/react';
import React, {type ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from '../api/contextId';
import {createTranslator} from '../i18n/translator';
import {PageLifecycleContext} from '../page/context';
import {sortSchemaProperties, type TableSchemaProps, useSchema} from './useSchema';

function jsonResponse(body: unknown) {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: {'content-type': 'application/json'},
  });
}

describe('useSchema', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('t1');
    setStoredRoleId('r1', 't1');
    setStoredContextId('c1', 't1', 'r1');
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

  describe('sortSchemaProperties', () => {
    it('sorts object properties, nested items, and array schemas by x-order while preserving tie order', () => {
      expect(sortSchemaProperties('primitive')).toBe('primitive');
      expect(sortSchemaProperties(null)).toBeNull();

      const schema = {
        type: 'object',
        properties: {
          c: {'x-order': 3, type: 'string'},
          d: {type: 'string'},
          a: {'x-order': 1, type: 'string'},
          b: {'x-order': 1, type: 'string'},
          nested: {
            'x-order': 2,
            type: 'array',
            items: [
              {'x-order': 2, type: 'string'},
              {'x-order': 1, type: 'number'},
            ],
          },
        },
      };

      const sorted = sortSchemaProperties(schema);
      expect(Object.keys(sorted.properties)).toEqual(['a', 'b', 'nested', 'c', 'd']);
      expect(sorted.properties.nested.items.map((item) => item.type)).toEqual(['number', 'string']);
    });
  });

  describe('useSchema hook', () => {
    it('normalizes i18n, sorts properties/buttons, resolves icons, localizes titles, and enriches dictionaries', async () => {
      const messages = {
        'user.title': '用户表单',
        'user.desc': '维护用户信息',
        'user.name': '用户名',
        'user.btn.add': '新增',
        'user.btn.del': '删除',
      };
      window.spI18n = {
        locale: 'en-US',
        messages,
        t: createTranslator(messages),
        setLocale: vi.fn(),
        ensure: vi.fn(),
      };

      const rawPayload: TableSchemaProps = {
        schema: {
          type: 'object',
          title: 'i18n:user.title',
          description: 'i18n:user.desc',
          properties: {
            status: {
              type: ['integer', 'null'] as unknown as 'integer',
              'x-order': 2,
              'x-dictionary-code': 'STATUS',
              enum: ['old'],
              'x-title-localization': {
                defaultValue: '状态',
                defaultLocale: 'zh-CN',
                translations: {'en-US': 'Status'},
              },
            },
            score: {
              type: 'number',
              'x-order': 3,
              'x-ui': {dictCode: 'SCORE', widget: 'radio'},
            },
            enabled: {
              type: 'boolean',
              'x-order': 4,
              'x-ui': {'dict-code': 'BOOL'},
            },
            tags: {
              type: 'array',
              'x-order': 5,
              'x-dictionary-code': 'TAGS',
              items: {type: 'string', enum: ['legacy']},
            },
            emptyDict: {
              type: 'string',
              'x-order': 6,
              'x-dictionary-code': 'EMPTY',
            },
            cachedDict: {
              'x-order': 8,
              'x-dictionary-code': 'TAGS',
            },
            name: {
              type: 'string',
              'x-order': 1,
              schema: 'i18n:user.name',
            } as unknown as TableSchemaProps['schema'],
            tuple: {
              type: 'array',
              'x-order': 7,
              items: [{type: 'string', title: 'i18n:user.name'}],
            },
          },
          oneOf: [{const: 'a', title: 'i18n:user.name'}],
          $defs: {
            sub: {type: 'string', title: 'i18n:user.desc'},
          },
        },
        buttons: [
          {
            key: 'del',
            sort: 2,
            title: 'i18n:user.btn.del',
            icon: undefined,
            'x-order': 2,
          } as unknown as TableSchemaProps['buttons'][number],
          {
            key: 'add',
            sort: 1,
            title: 'i18n:user.btn.add',
            icon: 'PlusOutlined',
            'x-order': 1,
          } as unknown as TableSchemaProps['buttons'][number],
        ],
      };

      const dictCalls: string[] = [];
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        const url = String(input);
        if (url.startsWith('/workflow/users/schema')) {
          return jsonResponse(rawPayload);
        }
        if (url.startsWith('/common/platform/dictionaries/options')) {
          const code = new URL(url, 'http://localhost').searchParams.get('dictionaryCode') ?? '';
          dictCalls.push(code);
          if (code === 'STATUS') {
            return jsonResponse([
              {value: '1.9', label: 'Active'},
              {value: 'not-a-number', label: 'Other'},
              {value: null, label: 'None'},
            ]);
          }
          if (code === 'SCORE') {
            return jsonResponse([
              {value: '3.5', label: 'High'},
              {value: 'bad', label: 'Bad'},
            ]);
          }
          if (code === 'BOOL') {
            return jsonResponse([
              {value: true, label: 'YesBool'},
              {value: 'true', label: 'YesStr'},
              {value: 'false', label: 'NoStr'},
              {value: 99, label: 'Fallback'},
            ]);
          }
          if (code === 'TAGS') {
            return jsonResponse([
              {value: 'vip', label: 'VIP'},
              {value: 10, label: 'Ten'},
            ]);
          }
          return jsonResponse([]);
        }
        return jsonResponse({});
      });

      const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
      const {result} = renderHook(() => useSchema('/workflow/users', undefined, {scene: 'list'}), {
        wrapper: createWrapper(client),
      });

      await waitFor(() => expect(result.current.isSuccess).toBe(true));
      await waitFor(() => expect(result.current.dictionariesLoading).toBe(false));

      const data = result.current.data!;
      expect(data.schema.title).toBe('用户表单');
      expect(data.schema.description).toBe('维护用户信息');
      expect(Object.keys(data.schema.properties!)).toEqual([
        'name',
        'status',
        'score',
        'enabled',
        'tags',
        'emptyDict',
        'tuple',
        'cachedDict',
      ]);
      expect(data.schema.properties!.name.title).toBe('用户名');
      expect(data.schema.properties!.status.title).toBe('Status');
      expect(data.schema.properties!.status.oneOf).toEqual([
        {const: 1, title: 'Active'},
        {const: 'not-a-number', title: 'Other'},
        {const: null, title: 'None'},
      ]);
      expect(data.schema.properties!.status.enum).toBeUndefined();
      expect((data.schema.properties!.status as Record<string, unknown>)['x-ui']).toEqual({widget: 'select'});

      expect(data.schema.properties!.score.oneOf).toEqual([
        {const: 3.5, title: 'High'},
        {const: 'bad', title: 'Bad'},
      ]);
      expect((data.schema.properties!.score as Record<string, unknown>)['x-ui']).toEqual({
        dictCode: 'SCORE',
        widget: 'radio',
      });

      expect(data.schema.properties!.enabled.oneOf).toEqual([
        {const: true, title: 'YesBool'},
        {const: true, title: 'YesStr'},
        {const: false, title: 'NoStr'},
        {const: '99', title: 'Fallback'},
      ]);

      expect(data.schema.properties!.tags.uniqueItems).toBe(true);
      expect((data.schema.properties!.tags.items as {oneOf?: unknown[]; enum?: unknown[]}).oneOf).toEqual([
        {const: 'vip', title: 'VIP'},
        {const: '10', title: 'Ten'},
      ]);
      expect((data.schema.properties!.tags.items as {enum?: unknown[]}).enum).toBeUndefined();

      expect(data.schema.oneOf?.[0].title).toBe('用户名');
      expect(data.schema.$defs?.sub.title).toBe('维护用户信息');

      // Buttons sorted by x-order, i18n resolved, icon converted
      expect(data.buttons.map((b) => b.key)).toEqual(['add', 'del']);
      expect(data.buttons[0].title).toBe('新增');
      expect(data.buttons[0].text).toBe('新增');
      expect(React.isValidElement(data.buttons[0].icon)).toBe(true);
      expect(data.buttons[1].icon).toBeUndefined();
      expect(dictCalls.sort()).toEqual(['BOOL', 'EMPTY', 'SCORE', 'STATUS', 'TAGS']);
      client.clear();
    });

    it('reacts to tenant, role, and context events for tenant schemas and ignores them for global schemas', async () => {
      const fetchMock = vi
        .fn<typeof fetch>()
        .mockImplementation(async () => jsonResponse({schema: {type: 'object', properties: {}}, buttons: []}));
      globalThis.fetch = fetchMock;

      const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
      let baseUrl = '/workflow/items';
      const {result, rerender} = renderHook(() => useSchema(baseUrl), {wrapper: createWrapper(client)});

      await waitFor(() => expect(result.current.isSuccess).toBe(true));
      const initialCalls = fetchMock.mock.calls.length;

      // Role event for a different tenant must be ignored
      act(() => {
        window.dispatchEvent(new CustomEvent('sp-set-role', {detail: {tenantId: 'other', roleId: 'r9'}}));
      });
      // Context event for different tenant or role must be ignored
      act(() => {
        window.dispatchEvent(
          new CustomEvent('sp-set-context-id', {detail: {tenantId: 'other', roleId: 'r1', contextId: 'c9'}}),
        );
        window.dispatchEvent(
          new CustomEvent('sp-set-context-id', {detail: {tenantId: 't1', roleId: 'other', contextId: 'c9'}}),
        );
      });
      expect(fetchMock.mock.calls.length).toBe(initialCalls);

      // Context event with matching tenant/role updates key and refetches
      act(() => {
        setStoredContextId('c2', 't1', 'r1');
        window.dispatchEvent(
          new CustomEvent('sp-set-context-id', {detail: {tenantId: 't1', roleId: 'r1', contextId: 'c2'}}),
        );
      });
      await waitFor(() => expect(fetchMock.mock.calls.length).toBeGreaterThan(initialCalls));

      // Non-object context event reads from storage
      act(() => {
        setStoredContextId('c3', 't1', 'r1');
        window.dispatchEvent(new CustomEvent('sp-set-context-id', {detail: null}));
      });

      // Role event for matching tenant
      act(() => {
        setStoredRoleId('r2', 't1');
        setStoredContextId('c4', 't1', 'r2');
        window.dispatchEvent(new CustomEvent('sp-set-role', {detail: {tenantId: 't1', roleId: 'r2'}}));
      });

      // Tenant event
      act(() => {
        setStoredTenantId('t2');
        setStoredRoleId('r3', 't2');
        setStoredContextId('c5', 't2', 'r3');
        window.dispatchEvent(new CustomEvent('sp-set-tenant', {detail: 't2'}));
      });

      // Switch to global URL -> clears tenant/role/context state
      act(() => {
        baseUrl = '/common/mobile-releases';
        rerender();
      });
      await waitFor(() =>
        expect(fetchMock.mock.calls.some(([url]) => String(url) === '/common/mobile-releases/schema')).toBe(true),
      );
      client.clear();
    });

    it('handles initial global schema mount, empty storage events, and missing i18n/buttons gracefully', async () => {
      localStorage.clear();
      delete window.spI18n;
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async () =>
        jsonResponse({
          schema: {type: 'object', title: 'i18n:unknown.missing.key', properties: {plain: {title: 'Plain'}}},
        }),
      );

      const client = new QueryClient({defaultOptions: {queries: {retry: false}}});
      const {result: globalResult} = renderHook(() => useSchema('/common/mobile-releases'), {
        wrapper: createWrapper(client),
      });
      await waitFor(() => expect(globalResult.current.isSuccess).toBe(true));
      expect(globalResult.current.data?.schema.title).toBe('unknown.missing.key');
      expect(globalResult.current.data?.buttons).toEqual([]);

      // Mount tenant schema with empty storage and fire events with undefined detail fields
      const {result: tenantResult} = renderHook(() => useSchema('/workflow/empty', {enabled: false}), {
        wrapper: createWrapper(client),
      });
      act(() => {
        window.dispatchEvent(new CustomEvent('sp-set-tenant'));
        window.dispatchEvent(new CustomEvent('sp-set-role', {detail: {}}));
        window.dispatchEvent(new CustomEvent('sp-set-context-id', {detail: {}}));
        window.dispatchEvent(new CustomEvent('sp-set-context-id', {detail: null}));
      });
      expect(tenantResult.current.data).toBeUndefined();
      client.clear();
    });
  });
});
