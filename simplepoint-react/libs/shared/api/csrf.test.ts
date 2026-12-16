import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {addCsrfHeader, getCsrfToken} from './csrf';

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {'Content-Type': 'application/json'},
  });
}

describe('csrf', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    vi.restoreAllMocks();
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  describe('getCsrfToken', () => {
    it('fetches token with strict same-origin/no-store options and shares in-flight requests without caching', async () => {
      let resolveFirst!: (res: Response) => void;
      const fetchMock = vi
        .fn<typeof fetch>()
        .mockImplementationOnce(
          () =>
            new Promise<Response>((resolve) => {
              resolveFirst = resolve;
            }),
        )
        .mockResolvedValueOnce(
          jsonResponse({token: 'tok-2', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
        );
      globalThis.fetch = fetchMock;

      const p1 = getCsrfToken();
      const p2 = getCsrfToken();

      expect(fetchMock).toHaveBeenCalledTimes(1);
      const [url, init] = fetchMock.mock.calls[0];
      expect(url).toBe('/csrf');
      expect(init?.credentials).toBe('same-origin');
      expect(init?.cache).toBe('no-store');
      expect(init?.redirect).toBe('error');
      expect(init?.headers).toEqual({Accept: 'application/json'});
      expect(init?.signal).toBeInstanceOf(AbortSignal);

      resolveFirst(jsonResponse({token: 'tok-1', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}));
      await expect(Promise.all([p1, p2])).resolves.toEqual([
        {token: 'tok-1', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'},
        {token: 'tok-1', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'},
      ]);

      // Subsequent call must fetch a fresh token rather than reusing a cached one.
      await expect(getCsrfToken()).resolves.toEqual({
        token: 'tok-2',
        headerName: 'X-CSRF-TOKEN',
        parameterName: '_csrf',
      });
      expect(fetchMock).toHaveBeenCalledTimes(2);
    });

    it('throws when the /csrf endpoint fails and clears the in-flight promise for retries', async () => {
      const fetchMock = vi
        .fn<typeof fetch>()
        .mockResolvedValueOnce(new Response('forbidden', {status: 403}))
        .mockResolvedValueOnce(
          jsonResponse({token: 'fresh', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
        );
      globalThis.fetch = fetchMock;

      await expect(getCsrfToken()).rejects.toThrow('Session protection unavailable');
      await expect(getCsrfToken()).resolves.toEqual({
        token: 'fresh',
        headerName: 'X-CSRF-TOKEN',
        parameterName: '_csrf',
      });
    });

    it('rejects malformed or mismatched CSRF payloads', async () => {
      const invalidPayloads = [
        {token: '', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'},
        {token: 123, headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'},
        {token: 'ok', headerName: 'X-OTHER', parameterName: '_csrf'},
        {token: 'ok', headerName: 'X-CSRF-TOKEN', parameterName: 'csrf'},
      ];

      for (const payload of invalidPayloads) {
        globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse(payload));
        await expect(getCsrfToken()).rejects.toThrow('Invalid session protection response');
      }
    });
  });

  describe('addCsrfHeader', () => {
    it('skips safe HTTP methods without calling /csrf', async () => {
      const fetchMock = vi.fn<typeof fetch>();
      globalThis.fetch = fetchMock;

      for (const method of ['GET', 'get', 'HEAD', 'OPTIONS', 'TRACE']) {
        const headers = new Headers();
        await addCsrfHeader('/common/users', method, headers);
        expect(headers.has('X-CSRF-TOKEN')).toBe(false);
      }
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it('skips cross-origin URLs so tokens are never disclosed', async () => {
      const fetchMock = vi.fn<typeof fetch>();
      globalThis.fetch = fetchMock;
      const headers = new Headers();

      await addCsrfHeader('https://other-origin.example/api', 'POST', headers);

      expect(headers.has('X-CSRF-TOKEN')).toBe(false);
      expect(fetchMock).not.toHaveBeenCalled();
    });

    it('injects X-CSRF-TOKEN on same-origin mutating requests', async () => {
      globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async () =>
        jsonResponse({token: 'csrf-secret', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
      );

      const relHeaders = new Headers();
      await addCsrfHeader('/common/users', 'POST', relHeaders);
      expect(relHeaders.get('X-CSRF-TOKEN')).toBe('csrf-secret');

      const absHeaders = new Headers();
      await addCsrfHeader(`${window.location.origin}/common/users/1`, 'DELETE', absHeaders);
      expect(absHeaders.get('X-CSRF-TOKEN')).toBe('csrf-secret');
    });

    it('is a no-op when window is undefined', async () => {
      const originalWindow = globalThis.window;
      const fetchMock = vi.fn<typeof fetch>();
      globalThis.fetch = fetchMock;
      Object.defineProperty(globalThis, 'window', {configurable: true, value: undefined});
      try {
        const headers = new Headers();
        await addCsrfHeader('/common/users', 'POST', headers);
        expect(headers.has('X-CSRF-TOKEN')).toBe(false);
        expect(fetchMock).not.toHaveBeenCalled();
      } finally {
        Object.defineProperty(globalThis, 'window', {configurable: true, value: originalWindow});
      }
    });
  });
});
