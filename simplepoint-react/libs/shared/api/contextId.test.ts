import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {
  ensureContextId,
  getStoredContextId,
  getStoredRoleId,
  getStoredTenantId,
  resolveApiScope,
  setStoredContextId,
  setStoredRoleId,
  setStoredTenantId,
  shouldAutoEnsureContextId,
  shouldUseTenantContext,
} from './contextId';

describe('contextId', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    localStorage.clear();
  });

  describe('storage accessors', () => {
    it('stores, trims, reads, and clears tenant, role, and context IDs with per-tenant isolation', () => {
      expect(getStoredTenantId()).toBeUndefined();
      expect(getStoredRoleId()).toBeUndefined();
      expect(getStoredContextId()).toBeUndefined();

      setStoredTenantId('  tenant-a  ');
      expect(getStoredTenantId()).toBe('tenant-a');

      setStoredRoleId(' role-1 ', ' tenant-a ');
      expect(getStoredRoleId('tenant-a')).toBe('role-1');
      // Global legacy key is also written, while another tenant must not inherit tenant-a's role.
      expect(getStoredRoleId()).toBe('role-1');
      expect(getStoredRoleId('tenant-b')).toBeUndefined();

      setStoredContextId('ctx-tr', 'tenant-a', 'role-1');
      expect(getStoredContextId('tenant-a', 'role-1')).toBe('ctx-tr');
      expect(getStoredContextId()).toBe('ctx-tr');

      setStoredContextId('ctx-t', 'tenant-a');
      expect(getStoredContextId('tenant-a')).toBe('ctx-t');

      setStoredContextId('ctx-global');
      expect(getStoredContextId()).toBe('ctx-global');

      // Clearing values removes keys cleanly
      setStoredRoleId('   ', 'tenant-a');
      expect(getStoredRoleId('tenant-a')).toBeUndefined();
      expect(getStoredRoleId()).toBeUndefined();

      setStoredRoleId('role-global');
      expect(getStoredRoleId()).toBe('role-global');

      setStoredContextId(undefined, 'tenant-a', 'role-1');
      expect(getStoredContextId('tenant-a', 'role-1')).toBeUndefined();

      setStoredTenantId('   ');
      expect(getStoredTenantId()).toBeUndefined();
    });

    it('tolerates localStorage exceptions gracefully', () => {
      const getSpy = vi.spyOn(localStorage, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      const setSpy = vi.spyOn(localStorage, 'setItem').mockImplementation(() => {
        throw new Error('quota');
      });
      const removeSpy = vi.spyOn(localStorage, 'removeItem').mockImplementation(() => {
        throw new Error('blocked');
      });

      expect(getStoredTenantId()).toBeUndefined();
      expect(() => setStoredTenantId('t1')).not.toThrow();
      expect(() => setStoredTenantId(undefined)).not.toThrow();

      getSpy.mockRestore();
      setSpy.mockRestore();
      removeSpy.mockRestore();
    });
  });

  describe('resolveApiScope, shouldUseTenantContext, and shouldAutoEnsureContextId', () => {
    it('classifies exact global endpoints, prefix global endpoints, tenant overrides, and malformed URLs', () => {
      expect(resolveApiScope('/userinfo')).toBe('global');
      expect(resolveApiScope('/userinfo/extra')).toBe('tenant');
      expect(resolveApiScope('/common/users/preferences')).toBe('global');
      expect(resolveApiScope('/common/users/preferences/child')).toBe('tenant');

      expect(resolveApiScope('/common/resources')).toBe('tenant');
      expect(resolveApiScope('/common/resources/123')).toBe('tenant');
      expect(resolveApiScope('/common/resources/service-routes')).toBe('tenant');
      expect(resolveApiScope('/common/resources/service-routes/42')).toBe('tenant');
      expect(resolveApiScope('/common/oidc/clients')).toBe('tenant');
      expect(resolveApiScope('/common/oidc/external-providers')).toBe('tenant');
      expect(resolveApiScope('/common/ops/microapps')).toBe('tenant');
      expect(resolveApiScope('/common/i18n/messages?locale=zh-CN')).toBe('tenant');
      expect(resolveApiScope('/common/i18n/languages')).toBe('tenant');

      expect(resolveApiScope('/common/i18n/messages/mapping?locale=zh-CN')).toBe('global');
      expect(resolveApiScope('/common/i18n/languages/mapping')).toBe('global');
      expect(resolveApiScope('/common/oidc/account/bindings')).toBe('global');
      expect(resolveApiScope('https://example.com/common/platform/dictionaries/options')).toBe('global');
      expect(resolveApiScope('/common/platform/applications')).toBe('tenant');
      expect(resolveApiScope('/workflow/definitions')).toBe('tenant');

      expect(shouldUseTenantContext('/userinfo')).toBe(false);
      expect(shouldUseTenantContext('/workflow/definitions')).toBe(true);
      // Malformed URL falls back to raw string matching
      expect(shouldUseTenantContext('http://[::1')).toBe(true);
    });

    it('determines when X-Context-Id should be auto-ensured', () => {
      expect(shouldAutoEnsureContextId('/userinfo', null)).toBe(false);
      expect(shouldAutoEnsureContextId('/common/tenants/authorization-context-id?tenantId=t1', null)).toBe(false);
      expect(shouldAutoEnsureContextId('http://[::1/common/tenants/authorization-context-id', null)).toBe(false);
      expect(shouldAutoEnsureContextId('/workflow/definitions', null)).toBe(true);
      expect(shouldAutoEnsureContextId('/workflow/definitions', undefined)).toBe(true);
      expect(shouldAutoEnsureContextId('/workflow/definitions', '')).toBe(true);
      expect(shouldAutoEnsureContextId('/workflow/definitions', '   ')).toBe(true);
      expect(shouldAutoEnsureContextId('/workflow/definitions', 'ctx-123')).toBe(false);
    });
  });

  describe('ensureContextId', () => {
    it('returns undefined when tenantId is missing or blank', async () => {
      const fetchMock = vi.fn<typeof fetch>();
      globalThis.fetch = fetchMock;

      await expect(ensureContextId(undefined)).resolves.toBeUndefined();
      await expect(ensureContextId('   ')).resolves.toBeUndefined();
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it('reuses cached contextId unless force is true', async () => {
      setStoredRoleId('r1', 't1');
      setStoredContextId('cached-ctx', 't1', 'r1');

      const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
        new Response(JSON.stringify({contextId: 'fresh-ctx'}), {
          status: 200,
          headers: {'content-type': 'application/json'},
        }),
      );
      globalThis.fetch = fetchMock;

      await expect(ensureContextId('t1')).resolves.toBe('cached-ctx');
      expect(fetchMock).not.toHaveBeenCalled();

      await expect(ensureContextId('t1', {force: true})).resolves.toBe('fresh-ctx');
      expect(fetchMock).toHaveBeenCalledTimes(1);
      expect(getStoredContextId('t1', 'r1')).toBe('fresh-ctx');
    });

    it('deduplicates concurrent in-flight calls and keeps preflight calls isolated from persistence', async () => {
      let resolveNormal!: (res: Response) => void;
      let resolvePreflight!: (res: Response) => void;
      const fetchMock = vi
        .fn<typeof fetch>()
        .mockImplementationOnce(
          () =>
            new Promise<Response>((r) => {
              resolveNormal = r;
            }),
        )
        .mockImplementationOnce(
          () =>
            new Promise<Response>((r) => {
              resolvePreflight = r;
            }),
        );
      globalThis.fetch = fetchMock;

      const p1 = ensureContextId('t1', {roleId: 'r2'});
      const p2 = ensureContextId('t1', {roleId: 'r2'});
      const preflight = ensureContextId('t1', {roleId: 'r2', persist: false});

      expect(fetchMock).toHaveBeenCalledTimes(2);
      expect(fetchMock.mock.calls[0][0]).toBe('/common/tenants/authorization-context-id?tenantId=t1&roleId=r2');
      expect(fetchMock.mock.calls[0][1]?.headers).toEqual({
        'Content-Type': 'application/json',
        'X-Tenant-Id': 't1',
        'X-Role-Id': 'r2',
      });

      resolvePreflight(new Response('"preflight-ctx"', {status: 200, headers: {'content-type': 'application/json'}}));
      await expect(preflight).resolves.toBe('preflight-ctx');
      expect(getStoredContextId('t1', 'r2')).toBeUndefined();

      resolveNormal(new Response('  plain-ctx  ', {status: 200, headers: {'content-type': 'text/plain'}}));
      await expect(Promise.all([p1, p2])).resolves.toEqual(['plain-ctx', 'plain-ctx']);
      expect(getStoredContextId('t1', 'r2')).toBe('plain-ctx');
    });

    it('parses JSON strings, JSON objects, malformed JSON, empty bodies, and non-string contextId fields', async () => {
      // JSON string
      globalThis.fetch = vi
        .fn<typeof fetch>()
        .mockResolvedValue(
          new Response(JSON.stringify('str-ctx'), {status: 200, headers: {'content-type': 'application/json'}}),
        );
      await expect(ensureContextId('t-str', {persist: false})).resolves.toBe('str-ctx');

      // JSON object with non-string contextId
      globalThis.fetch = vi
        .fn<typeof fetch>()
        .mockResolvedValue(
          new Response(JSON.stringify({contextId: 123}), {status: 200, headers: {'content-type': 'application/json'}}),
        );
      await expect(ensureContextId('t-num', {persist: false})).resolves.toBeUndefined();

      // JSON object without contextId
      globalThis.fetch = vi
        .fn<typeof fetch>()
        .mockResolvedValue(
          new Response(JSON.stringify({other: 'x'}), {status: 200, headers: {'content-type': 'application/json'}}),
        );
      await expect(ensureContextId('t-other', {persist: false})).resolves.toBeUndefined();

      // Empty JSON body
      globalThis.fetch = vi
        .fn<typeof fetch>()
        .mockResolvedValue(new Response('', {status: 200, headers: {'content-type': 'application/json'}}));
      await expect(ensureContextId('t-empty', {persist: false})).resolves.toBeUndefined();

      // Malformed JSON falls back to raw trimmed text
      globalThis.fetch = vi
        .fn<typeof fetch>()
        .mockResolvedValue(
          new Response('raw-fallback-ctx', {status: 200, headers: {'content-type': 'application/json'}}),
        );
      await expect(ensureContextId('t-badjson', {persist: false})).resolves.toBe('raw-fallback-ctx');
    });

    it('returns undefined on HTTP failure or authentication redirect responses', async () => {
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response('denied', {status: 403}));
      await expect(ensureContextId('t-403', {persist: false})).resolves.toBeUndefined();

      // Redirected to /login
      const loginRedirect = new Response('<html>login</html>', {
        status: 200,
        headers: {'content-type': 'text/plain'},
      });
      Object.defineProperty(loginRedirect, 'redirected', {value: true});
      Object.defineProperty(loginRedirect, 'url', {value: `${window.location.origin}/login`});
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(loginRedirect);
      await expect(ensureContextId('t-login', {persist: false})).resolves.toBeUndefined();

      // Redirected to /oauth2/authorization/...
      const oauthRedirect = new Response('ctx', {status: 200});
      Object.defineProperty(oauthRedirect, 'redirected', {value: true});
      Object.defineProperty(oauthRedirect, 'url', {value: `${window.location.origin}/oauth2/authorization/idp`});
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(oauthRedirect);
      await expect(ensureContextId('t-oauth', {persist: false})).resolves.toBeUndefined();

      // Redirected to HTML with malformed URL
      const htmlRedirect = new Response('<html>sso</html>', {
        status: 200,
        headers: {'content-type': 'text/html; charset=utf-8'},
      });
      Object.defineProperty(htmlRedirect, 'redirected', {value: true});
      Object.defineProperty(htmlRedirect, 'url', {value: 'http://[::1'});
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(htmlRedirect);
      await expect(ensureContextId('t-html', {persist: false})).resolves.toBeUndefined();
    });

    it('swallows fetch errors by default and rethrows when throwOnError is true', async () => {
      const networkError = new TypeError('network down');
      globalThis.fetch = vi.fn<typeof fetch>().mockRejectedValue(networkError);

      await expect(ensureContextId('t-err', {persist: false})).resolves.toBeUndefined();
      await expect(ensureContextId('t-err', {persist: false, throwOnError: true})).rejects.toBe(networkError);
    });
  });
});
