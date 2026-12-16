import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from './contextId';
import {type FeedbackBridge, registerFeedbackBridge} from './feedbackBridge';

const redirectToLoginMock = vi.fn(async () => {});

vi.mock('./session', () => ({
  redirectToLogin: () => redirectToLoginMock(),
}));

import {appendQueryParams, HttpError, isHttpError, request, resolveApiErrorMessage} from './client';

function jsonRes(body: unknown, status = 200, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    statusText: status === 200 ? 'OK' : 'Error',
    headers: {'content-type': 'application/json', ...headers},
  });
}

function csrfResponse() {
  return jsonRes({token: 'csrf-token-1', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'});
}

function makeBridge(errorFn: ReturnType<typeof vi.fn>): FeedbackBridge {
  return {
    message: {
      error: errorFn,
      info: vi.fn(),
      success: vi.fn(),
      warning: vi.fn(),
      loading: vi.fn(),
      open: vi.fn(),
      destroy: vi.fn(),
    },
    modal: {confirm: vi.fn(), info: vi.fn(), success: vi.fn(), error: vi.fn(), warning: vi.fn()},
  } as unknown as FeedbackBridge;
}

describe('api client', () => {
  const originalFetch = globalThis.fetch;
  let unregisterBridge: (() => void) | undefined;

  beforeEach(() => {
    localStorage.clear();
    redirectToLoginMock.mockClear();
    vi.spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    unregisterBridge?.();
    unregisterBridge = undefined;
    delete (window as Window & {spI18n?: unknown}).spI18n;
    globalThis.fetch = originalFetch;
    localStorage.clear();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  describe('HttpError and isHttpError', () => {
    it('constructs HttpError with status label, metadata, and cause', () => {
      const cause = new Error('root');
      const httpErr = new HttpError(404, 'Not Found', 'missing', {
        method: 'GET',
        url: '/items/1',
        code: 'NOT_FOUND',
        requestId: 'req-1',
        userMessage: 'Item missing',
        cause,
      });

      expect(httpErr.message).toBe('HTTP 404 Not Found');
      expect(httpErr.name).toBe('HttpError');
      expect(httpErr.kind).toBe('http');
      expect((httpErr as Error & {cause?: unknown}).cause).toBe(cause);
      expect(isHttpError(httpErr)).toBe(true);

      const clientErr = new HttpError(0, 'Network failed', undefined, {kind: 'network'});
      expect(clientErr.message).toBe('Network failed');
      expect(isHttpError(clientErr)).toBe(true);

      // Cross-realm duck-typed HttpError
      expect(
        isHttpError({
          __simplepointHttpError: true,
          status: 500,
          statusText: 'Internal Server Error',
        }),
      ).toBe(true);

      expect(isHttpError(new Error('plain'))).toBe(false);
      expect(isHttpError(null)).toBe(false);
      expect(isHttpError('err')).toBe(false);
    });
  });

  describe('appendQueryParams', () => {
    it('serializes objects, arrays, Dates, URLSearchParams, skips nullish values, and preserves hash fragments', () => {
      expect(appendQueryParams('/api/items')).toBe('/api/items');
      expect(appendQueryParams('/api/items', {empty: undefined, nil: null})).toBe('/api/items');

      const date = new Date('2026-01-02T03:04:05.000Z');
      expect(
        appendQueryParams('/api/items#section', {
          q: 'hello',
          page: 2,
          active: true,
          since: date,
          tags: ['a', null, 'b', undefined],
          skip: undefined,
        }),
      ).toBe('/api/items?q=hello&page=2&active=true&since=2026-01-02T03%3A04%3A05.000Z&tags=a&tags=b#section');

      const sp = new URLSearchParams({k: 'v'});
      expect(appendQueryParams('/api/items?existing=1', sp)).toBe('/api/items?existing=1&k=v');
      expect(appendQueryParams('/api/items?', {a: '1'})).toBe('/api/items?a=1');
      expect(appendQueryParams('/api/items?x=1&', {a: '2'})).toBe('/api/items?x=1&a=2');
    });
  });

  describe('tenant context headers and body serialization', () => {
    it('throws context HttpError when tenant endpoint is called without stored tenantId', async () => {
      const fetchMock = vi.fn<typeof fetch>();
      globalThis.fetch = fetchMock;

      await expect(request('/workflow/definitions')).rejects.toMatchObject({
        kind: 'context',
        status: 0,
        userMessage: '请选择租户后再操作',
      });
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it('sends global endpoints and skipTenantContext requests without tenant headers', async () => {
      setStoredTenantId('t1');
      const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => jsonRes({sub: 'u1'}));
      globalThis.fetch = fetchMock;

      await expect(request('/userinfo')).resolves.toEqual({sub: 'u1'});
      const headers1 = fetchMock.mock.calls[0][1]?.headers as Headers;
      expect(headers1.has('X-Tenant-Id')).toBe(false);
      expect(headers1.get('Accept')).toBe('application/json, text/plain, */*');

      await request('/workflow/definitions', {skipTenantContext: true, headers: {Accept: 'text/plain'}});
      const skippedCall = fetchMock.mock.calls.find(([u]) => u === '/workflow/definitions');
      const headers2 = skippedCall?.[1]?.headers as Headers;
      expect(headers2.has('X-Tenant-Id')).toBe(false);
      expect(headers2.get('Accept')).toBe('text/plain');
    });

    it('injects X-Tenant-Id, X-Role-Id, auto-ensured X-Context-Id, and CSRF token on POST requests', async () => {
      setStoredTenantId('t1');
      setStoredRoleId('r1', 't1');

      const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        const url = String(input);
        if (url.startsWith('/common/tenants/authorization-context-id')) {
          return jsonRes({contextId: 'auto-ctx'});
        }
        if (url === '/csrf') {
          return csrfResponse();
        }
        return jsonRes({created: true});
      });
      globalThis.fetch = fetchMock;

      const data = await request('/workflow/definitions', {method: 'POST', json: {name: 'Leave'}});
      expect(data).toEqual({created: true});

      const postCall = fetchMock.mock.calls.find(([url]) => url === '/workflow/definitions');
      expect(postCall).toBeDefined();
      const headers = postCall?.[1]?.headers as Headers;
      expect(headers.get('X-Tenant-Id')).toBe('t1');
      expect(headers.get('X-Role-Id')).toBe('r1');
      expect(headers.get('X-Context-Id')).toBe('auto-ctx');
      expect(headers.get('X-CSRF-TOKEN')).toBe('csrf-token-1');
      expect(headers.get('Content-Type')).toBe('application/json');
      expect(postCall?.[1]?.body).toBe('{"name":"Leave"}');
    });

    it('proceeds best-effort if auto-ensure contextId fails and preserves caller headers', async () => {
      setStoredTenantId('t2');
      const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input).startsWith('/common/tenants/authorization-context-id')) {
          throw new Error('context service down');
        }
        return jsonRes({ok: true});
      });
      globalThis.fetch = fetchMock;

      await expect(request('/workflow/items')).resolves.toEqual({ok: true});
      const apiCall = fetchMock.mock.calls.find(([url]) => url === '/workflow/items');
      const headers = apiCall?.[1]?.headers as Headers;
      expect(headers.get('X-Tenant-Id')).toBe('t2');
      expect(headers.has('X-Context-Id')).toBe(false);
    });

    it('formats FormData, URLSearchParams, binary bodies, and plain string bodies accurately', async () => {
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');
      const capturedHeaders: Headers[] = [];
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
        if (String(input) === '/csrf') return csrfResponse();
        capturedHeaders.push(init?.headers as Headers);
        return new Response(null, {status: 204});
      });

      const fd = new FormData();
      fd.append('file', 'abc');
      await request('/workflow/upload', {
        method: 'POST',
        body: fd,
        headers: {'Content-Type': 'multipart/form-data'},
      });
      expect(capturedHeaders[0].has('Content-Type')).toBe(false);

      await request('/workflow/form', {method: 'POST', body: new URLSearchParams({a: '1'})});
      expect(capturedHeaders[1].get('Content-Type')).toBe('application/x-www-form-urlencoded;charset=UTF-8');

      await request('/workflow/blob', {method: 'POST', body: new Blob(['bin'])});
      expect(capturedHeaders[2].has('Content-Type')).toBe(false);

      await request('/workflow/buf', {method: 'POST', body: new ArrayBuffer(4)});
      expect(capturedHeaders[3].has('Content-Type')).toBe(false);

      await request('/workflow/view', {method: 'POST', body: new Uint8Array([1, 2])});
      expect(capturedHeaders[4].has('Content-Type')).toBe(false);

      await request('/workflow/stream', {method: 'POST', body: new ReadableStream()});
      expect(capturedHeaders[5].has('Content-Type')).toBe(false);

      await request('/workflow/raw', {method: 'POST', body: '{"a":1}'});
      expect(capturedHeaders[6].get('Content-Type')).toBe('application/json');

      // Explicit Content-Type is preserved for json and URLSearchParams bodies
      await request('/workflow/custom-json', {
        method: 'POST',
        json: {a: 1},
        headers: {'Content-Type': 'application/merge-patch+json'},
      });
      expect(capturedHeaders[7].get('Content-Type')).toBe('application/merge-patch+json');

      await request('/workflow/custom-form', {
        method: 'POST',
        body: new URLSearchParams({a: '1'}),
        headers: {'Content-Type': 'application/x-www-form-urlencoded'},
      });
      expect(capturedHeaders[8].get('Content-Type')).toBe('application/x-www-form-urlencoded');
    });
  });

  describe('responseType parsing', () => {
    it('supports response, void, blob, arrayBuffer, text, json, auto, empty body, and parse error', async () => {
      // responseType: response
      const rawResp = jsonRes({a: 1});
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(rawResp);
      await expect(request('/userinfo', {responseType: 'response'})).resolves.toBe(rawResp);

      // responseType: void & 204/205/content-length:0/whitespace
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(jsonRes({a: 1}));
      await expect(request('/userinfo', {responseType: 'void'})).resolves.toBeUndefined();

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, {status: 204}));
      await expect(request('/userinfo')).resolves.toBeUndefined();

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('   ', {status: 200, headers: {'content-type': 'text/plain'}}),
      );
      await expect(request('/userinfo')).resolves.toBeUndefined();

      // blob
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response('blob-data', {status: 200}));
      const blob = await request<Blob>('/userinfo', {responseType: 'blob'});
      expect(blob).toBeInstanceOf(Blob);

      // arrayBuffer
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response('abc', {status: 200}));
      const ab = await request<ArrayBuffer>('/userinfo', {responseType: 'arrayBuffer'});
      expect(ab.byteLength).toBe(3);

      // text (even if JSON-looking)
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(jsonRes({k: 1}));
      await expect(request<string>('/userinfo', {responseType: 'text'})).resolves.toBe('{"k":1}');

      // auto with plain text vs JSON-looking text without json header vs +json header
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('hello world', {status: 200, headers: {'content-type': 'text/plain'}}),
      );
      await expect(request<string>('/userinfo')).resolves.toBe('hello world');

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('[1,2,3]', {status: 200, headers: {'content-type': 'text/plain'}}),
      );
      await expect(request<number[]>('/userinfo')).resolves.toEqual([1, 2, 3]);

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('{"problem":true}', {status: 200, headers: {'content-type': 'application/problem+json'}}),
      );
      await expect(request('/userinfo')).resolves.toEqual({problem: true});

      // Invalid JSON triggers kind: 'parse'
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('{broken', {
          status: 200,
          statusText: '',
          headers: {'content-type': 'application/json', 'x-request-id': 'req-parse'},
        }),
      );
      await expect(request('/userinfo', {responseType: 'json'})).rejects.toMatchObject({
        kind: 'parse',
        requestId: 'req-parse',
        userMessage: '服务返回数据格式不正确',
      });
    });
  });

  describe('error extraction, status fallbacks, and resolveApiErrorMessage', () => {
    it('maps HTTP statuses to localized fallbacks and extracts codes/requestIds/messages', async () => {
      const expectedByStatus: Array<[number, string]> = [
        [400, '请求参数不正确'],
        [401, '登录状态已失效'],
        [403, '无使用权限'],
        [404, '页面不存在'],
        [409, '数据已被修改，请刷新后重试'],
        [413, '文件超过服务端上传大小限制，请缩小文件后重试'],
        [422, '提交的数据不合法'],
        [429, '请求过于频繁，请稍后再试'],
        [502, '服务暂时不可用'],
        [418, '请求失败'],
      ];

      for (const [status, expected] of expectedByStatus) {
        globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
          new Response('Bad Request', {status, headers: {'x-correlation-id': `corr-${status}`}}),
        );
        await expect(
          request('/userinfo', {handleUnauthorized: false}),
        ).rejects.toMatchObject({
          status,
          userMessage: expected,
          requestId: `corr-${status}`,
        });
      }
    });

    it('extracts structured server messages, validation arrays, and messageKey translations while filtering HTML/stacks', async () => {
      window.spI18n = {
        locale: 'zh-CN',
        messages: {'domain.conflict': '领域冲突'},
        t: (key: string, fallback?: string | Record<string, unknown>) =>
          key === 'domain.conflict' ? '领域冲突' : (typeof fallback === 'string' ? fallback : key),
        setLocale: vi.fn(),
        ensure: vi.fn(),
      };

      // Translated messageKey
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({messageKey: 'domain.conflict', message: 'English fallback', code: 'DOMAIN_CONFLICT', traceId: 'tr-1'}, 409),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({
        userMessage: '领域冲突',
        code: 'DOMAIN_CONFLICT',
        requestId: 'tr-1',
      });

      // Untranslated valid messageKey suppresses English message fallback
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({messageKey: 'unknown.key', message: 'Raw English'}, 400),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '请求参数不正确'});

      // Array violations with strings and objects (capped at 3)
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({
          violations: [
            'First issue',
            {defaultMessage: 'Second issue'},
            {reason: 'Third issue'},
            {detail: 'Fourth ignored'},
            123,
          ],
        }, 422),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({
        userMessage: 'First issue; Second issue; Third issue',
      });

      // String JSON payload
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(jsonRes('Custom string message', 400));
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: 'Custom string message'});

      // Machine code message is suppressed; empty arrays fall through to fieldErrors and title
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({message: 'ERR_MACHINE_CODE', errors: [], violations: [], fieldErrors: [{message: '字段非法'}]}, 422),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '字段非法'});

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        jsonRes({message: 'ERR_MACHINE_CODE', errors: [], title: '资源标题冲突'}, 409),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '资源标题冲突'});

      // Non-plain-object data falls back to raw response body text
      expect(
        resolveApiErrorMessage(new HttpError(400, 'Bad Request', 'Plain text server error')),
      ).toBe('Plain text server error');

      // Suppresses HTML error pages, stack traces, and overlong bodies
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('<!DOCTYPE html><html><body>502</body></html>', {status: 502}),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '服务暂时不可用'});

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response('NullPointerException\n\tat com.example.Main(Main.java:10)', {status: 500}),
      );
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '服务暂时不可用'});

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response('x'.repeat(301), {status: 400}));
      await expect(request('/userinfo')).rejects.toMatchObject({userMessage: '请求参数不正确'});
    });

    it('resolves messages cleanly for HttpError, standard Error, and unknown values', () => {
      const httpError = new HttpError(400, 'Bad Request', undefined, {
        data: {message: '名称重复'},
        code: 'DUPLICATE_NAME',
        userMessage: '名称重复',
      });
      expect(resolveApiErrorMessage(httpError, '保存失败')).toBe('名称重复');
      expect(resolveApiErrorMessage(new Error('boom'), 'fallback')).toBe('boom');
      expect(resolveApiErrorMessage({unknown: true}, '自定义兜底')).toBe('自定义兜底');
      expect(resolveApiErrorMessage(null)).toBe('请求失败');
    });
  });

  describe('authentication redirect, 401 session probe & recovery, and network/timeout/abort', () => {
    it('treats redirected HTML login response as 401 and redirects to login', async () => {
      const redirected = new Response('<html>Login</html>', {
        status: 200,
        headers: {'content-type': 'text/html'},
      });
      Object.defineProperty(redirected, 'redirected', {value: true});
      Object.defineProperty(redirected, 'url', {value: `${window.location.origin}/login`});

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(redirected);

      await expect(request('/userinfo')).rejects.toMatchObject({
        status: 401,
        __notified: true,
        userMessage: '登录状态已失效',
      });
      expect(redirectToLoginMock).toHaveBeenCalledTimes(1);
    });

    it('recovers GET 401 when /userinfo probe confirms session is active and retry succeeds', async () => {
      vi.useFakeTimers();
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');

      let attempts = 0;
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        const url = String(input);
        if (url === '/userinfo') {
          return jsonRes({sub: 'u1'});
        }
        attempts += 1;
        if (attempts === 1) return new Response('unauthorized', {status: 401});
        return jsonRes({recovered: true});
      });

      const promise = request<{recovered: boolean}>('/workflow/tasks');
      await vi.advanceTimersByTimeAsync(250);
      await expect(promise).resolves.toEqual({recovered: true});
      expect(redirectToLoginMock).not.toHaveBeenCalled();
    });

    it('marks sessionActive and avoids login redirect when retry still returns 401 on active session', async () => {
      vi.useFakeTimers();
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');

      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/userinfo') return jsonRes({sub: 'u1'});
        return new Response('unauthorized', {status: 401});
      });

      const promise = request('/workflow/tasks');
      const assertion = expect(promise).rejects.toMatchObject({
        status: 401,
        sessionActive: true,
        userMessage: '登录状态仍然有效，但服务授权状态暂未同步，请稍后重试',
      });
      await vi.advanceTimersByTimeAsync(250);
      await assertion;
      expect(redirectToLoginMock).not.toHaveBeenCalled();
    });

    it('returns non-401 retry error when active session retry fails with 500', async () => {
      vi.useFakeTimers();
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');

      let apiCalls = 0;
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/userinfo') return jsonRes({sub: 'u1'});
        apiCalls += 1;
        return new Response('err', {status: apiCalls === 1 ? 401 : 500});
      });

      const promise = request('/workflow/tasks');
      const assertion = expect(promise).rejects.toMatchObject({status: 500, sessionActive: undefined});
      await vi.advanceTimersByTimeAsync(250);
      await assertion;
      expect(redirectToLoginMock).not.toHaveBeenCalled();
    });

    it('redirects to login on GET 401 when session probe reports inactive or repeatedly unknown, deduplicating concurrent probes', async () => {
      vi.useFakeTimers();
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');

      let probeCount = 0;
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/userinfo') {
          probeCount += 1;
          return new Response('server error', {status: 503});
        }
        return new Response('unauthorized', {status: 401});
      });

      const p1 = request('/workflow/a');
      const p2 = request('/workflow/b');
      const assertAll = Promise.all([
        expect(p1).rejects.toMatchObject({status: 401}),
        expect(p2).rejects.toMatchObject({status: 401}),
      ]);

      // Probe retries at delays 0ms, 250ms, 750ms -> total 1000ms, shared across p1 & p2
      await vi.advanceTimersByTimeAsync(1100);
      await assertAll;

      expect(probeCount).toBe(3);
      expect(redirectToLoginMock).toHaveBeenCalled();
    });

    it('does not probe/recover on POST 401 or when recoverUnauthorized is false or on /userinfo itself', async () => {
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');

      const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/csrf') return csrfResponse();
        return new Response('unauthorized', {status: 401});
      });
      globalThis.fetch = fetchMock;

      await expect(request('/workflow/items', {method: 'POST', json: {x: 1}})).rejects.toMatchObject({status: 401});
      expect(fetchMock.mock.calls.some(([url]) => url === '/userinfo')).toBe(false);
      expect(redirectToLoginMock).toHaveBeenCalledTimes(1);

      await expect(request('/workflow/items', {recoverUnauthorized: false})).rejects.toMatchObject({status: 401});
      expect(fetchMock.mock.calls.some(([url]) => url === '/userinfo')).toBe(false);

      await expect(request('/userinfo')).rejects.toMatchObject({status: 401});
    });

    it('handles abort, timeout, and network errors (upgrading network error to 401 if session probe is inactive)', async () => {
      vi.useFakeTimers();

      // Abort error: control flow, must not log or notify
      const warnSpy = vi.spyOn(console, 'warn');
      const ac = new AbortController();
      ac.abort();
      globalThis.fetch = vi.fn<typeof fetch>().mockRejectedValue(new DOMException('Aborted', 'AbortError'));
      await expect(
        request('/userinfo', {signal: ac.signal, notifyOnError: true}),
      ).rejects.toMatchObject({kind: 'abort', userMessage: '请求已取消'});
      expect(warnSpy).not.toHaveBeenCalled();

      // Timeout error
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(
        (_input, init) =>
          new Promise<Response>((_resolve, reject) => {
            init?.signal?.addEventListener('abort', () => reject(init.signal?.reason));
          }),
      );
      const timeoutReq = request('/userinfo', {timeoutMs: 100});
      const timeoutAssert = expect(timeoutReq).rejects.toMatchObject({
        kind: 'timeout',
        userMessage: '请求超时，请稍后再试',
      });
      await vi.advanceTimersByTimeAsync(100);
      await timeoutAssert;

      // Network error on tenant URL when session probe returns 401 -> upgraded to 401 + redirectToLogin
      setStoredTenantId('t1');
      setStoredContextId('c1', 't1');
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/userinfo') return new Response('no session', {status: 401});
        throw new TypeError('Failed to fetch');
      });
      await expect(request('/workflow/items')).rejects.toMatchObject({
        status: 401,
        kind: 'http',
      });
      expect(redirectToLoginMock).toHaveBeenCalledTimes(1);

      // Network error when session probe returns active -> stays kind: 'network'
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input) => {
        if (String(input) === '/userinfo') return jsonRes({sub: 'u1'});
        throw new TypeError('Failed to fetch');
      });
      await expect(request('/workflow/items')).rejects.toMatchObject({
        kind: 'network',
        userMessage: '网络错误',
      });

      // Network error when probe throws -> unknown -> stays kind: 'network'
      globalThis.fetch = vi.fn<typeof fetch>().mockRejectedValue(new TypeError('offline'));
      const offlinePromise = request('/workflow/items');
      const offlineAssert = expect(offlinePromise).rejects.toMatchObject({kind: 'network'});
      await vi.advanceTimersByTimeAsync(1100);
      await offlineAssert;
    });
  });

  describe('notifyOnError and feedback bridge deduplication', () => {
    it('notifies once per 3000ms window and tolerates bridge/console failures', async () => {
      vi.useFakeTimers();
      vi.setSystemTime(new Date('2026-06-01T00:00:00Z'));

      const errorToast = vi.fn();
      unregisterBridge = registerFeedbackBridge(makeBridge(errorToast));

      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async () =>
        jsonRes({message: '重复提示测试'}, 400),
      );

      await expect(request('/userinfo', {notifyOnError: true})).rejects.toMatchObject({__notified: true});
      expect(errorToast).toHaveBeenCalledTimes(1);
      expect(errorToast).toHaveBeenCalledWith('重复提示测试');

      // Within 3000ms window -> deduplicated
      await vi.advanceTimersByTimeAsync(1000);
      await expect(request('/userinfo', {notifyOnError: true})).rejects.toMatchObject({status: 400});
      expect(errorToast).toHaveBeenCalledTimes(1);

      // After 3000ms window -> notifies again
      await vi.advanceTimersByTimeAsync(2500);
      await expect(request('/userinfo', {notifyOnError: true})).rejects.toMatchObject({__notified: true});
      expect(errorToast).toHaveBeenCalledTimes(2);

      // Throwing bridge and throwing console.warn must not shadow the HttpError
      errorToast.mockImplementation(() => {
        throw new Error('bridge crash');
      });
      vi.spyOn(console, 'warn').mockImplementation(() => {
        throw new Error('console crash');
      });
      await vi.advanceTimersByTimeAsync(3500);
      await expect(request('/userinfo', {notifyOnError: true})).rejects.toMatchObject({
        status: 400,
        userMessage: '重复提示测试',
      });

      // Already-notified 401 skips duplicate toast even with notifyOnError: true
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(new Response('expired', {status: 401}));
      await expect(request('/userinfo', {notifyOnError: true})).rejects.toMatchObject({
        status: 401,
        __notified: true,
      });

      // Without registered bridge, waits for waitForFeedbackBridge timeout cleanly
      unregisterBridge?.();
      unregisterBridge = undefined;
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(jsonRes({message: '无桥接提示'}, 400));
      const noBridgePromise = request('/userinfo', {notifyOnError: true});
      const noBridgeAssert = expect(noBridgePromise).rejects.toMatchObject({
        status: 400,
        userMessage: '无桥接提示',
      });
      await vi.advanceTimersByTimeAsync(1000);
      await noBridgeAssert;
    });
  });
});
