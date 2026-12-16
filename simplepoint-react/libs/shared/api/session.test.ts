import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from './contextId';
import {rememberWorkspace} from '../preferences/workspace';

type SessionWindow = Window & {__simplepointSessionExiting?: boolean};

describe('session', () => {
  const originalFetch = globalThis.fetch;
  const originalCaches = globalThis.caches;
  const originalIndexedDB = globalThis.indexedDB;
  const originalServiceWorker = navigator.serviceWorker;

  beforeEach(() => {
    vi.resetModules();
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    delete (window as SessionWindow).__simplepointSessionExiting;
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    Object.defineProperty(globalThis, 'caches', {configurable: true, value: originalCaches});
    Object.defineProperty(globalThis, 'indexedDB', {configurable: true, value: originalIndexedDB});
    Object.defineProperty(navigator, 'serviceWorker', {configurable: true, value: originalServiceWorker});
    delete (window as SessionWindow).__simplepointSessionExiting;
    localStorage.clear();
    sessionStorage.clear();
    document.body.innerHTML = '';
    vi.useRealTimers();
  });

  describe('sanitizeReturnHash and consumeReturnHash', () => {
    it('accepts safe internal hash routes and rejects open-redirect or auth routes', async () => {
      const {sanitizeReturnHash} = await import('./session');

      expect(sanitizeReturnHash('#/dashboard')).toBe('#/dashboard');
      expect(sanitizeReturnHash('  #/users?page=2#top  ')).toBe('#/users?page=2#top');

      expect(sanitizeReturnHash(undefined)).toBeUndefined();
      expect(sanitizeReturnHash(null)).toBeUndefined();
      expect(sanitizeReturnHash('')).toBeUndefined();
      expect(sanitizeReturnHash('/dashboard')).toBeUndefined();
      expect(sanitizeReturnHash('#/')).toBeUndefined();
      expect(sanitizeReturnHash('#//evil.example')).toBeUndefined();
      expect(sanitizeReturnHash(`#/${'a'.repeat(515)}`)).toBeUndefined();
      expect(sanitizeReturnHash('#/ok\r\nSet-Cookie: x')).toBeUndefined();
      expect(sanitizeReturnHash('#/ok\u0000bad')).toBeUndefined();

      for (const disallowed of [
        '#/login',
        '#/LOGIN/callback',
        '#/logout',
        '#/register',
        '#/oauth2/authorize',
        '#/two-factor/verify',
      ]) {
        expect(sanitizeReturnHash(disallowed)).toBeUndefined();
      }
    });

    it('reads, validates, and removes saved return hash once from sessionStorage', async () => {
      const {consumeReturnHash} = await import('./session');

      expect(consumeReturnHash()).toBeUndefined();

      sessionStorage.setItem('sp.returnHash', '#/workflow/tasks?tab=todo');
      expect(consumeReturnHash()).toBe('#/workflow/tasks?tab=todo');
      expect(sessionStorage.getItem('sp.returnHash')).toBeNull();

      sessionStorage.setItem('sp.returnHash', '#/login');
      expect(consumeReturnHash()).toBeUndefined();
      expect(sessionStorage.getItem('sp.returnHash')).toBeNull();

      const spy = vi.spyOn(sessionStorage, 'getItem').mockImplementation(() => {
        throw new Error('denied');
      });
      expect(consumeReturnHash()).toBeUndefined();
      spy.mockRestore();
    });
  });

  describe('captureSessionSnapshot and clearClientCaches', () => {
    it('captures current tenant, role, and context snapshot', async () => {
      const {captureSessionSnapshot} = await import('./session');
      setStoredTenantId('t1');
      setStoredRoleId('r1', 't1');
      setStoredContextId('c1', 't1', 'r1');

      expect(captureSessionSnapshot()).toEqual({tenantId: 't1', roleId: 'r1', contextId: 'c1'});
    });

    it('clears browser caches, preserves workspace choices, and emits cleared events when preserveSessionContext is false', async () => {
      const {clearClientCaches} = await import('./session');

      setStoredTenantId('t1');
      setStoredRoleId('r1', 't1');
      setStoredContextId('c1', 't1', 'r1');
      rememberWorkspace('user-1', 't1');
      sessionStorage.setItem('temp', '1');

      const deletedCaches: string[] = [];
      Object.defineProperty(globalThis, 'caches', {
        configurable: true,
        value: {
          keys: vi.fn(async () => ['v1', 'v2']),
          delete: vi.fn(async (key: string) => {
            deletedCaches.push(key);
            return true;
          }),
        },
      });

      const unregister = vi.fn(async () => true);
      Object.defineProperty(navigator, 'serviceWorker', {
        configurable: true,
        value: {getRegistrations: vi.fn(async () => [{unregister}])},
      });

      const deletedDbs: string[] = [];
      Object.defineProperty(globalThis, 'indexedDB', {
        configurable: true,
        value: {
          databases: vi.fn(async () => [{name: 'db-ok'}, {name: 'db-err'}, {name: 'db-blocked'}, {name: 'db-throw'}, {}]),
          deleteDatabase: vi.fn((name: string) => {
            deletedDbs.push(name);
            if (name === 'db-throw') throw new Error('idb error');
            const req: {onsuccess?: () => void; onerror?: () => void; onblocked?: () => void} = {};
            queueMicrotask(() => {
              if (name === 'db-ok') req.onsuccess?.();
              else if (name === 'db-err') req.onerror?.();
              else req.onblocked?.();
            });
            return req;
          }),
        },
      });

      const tenantListener = vi.fn();
      const contextListener = vi.fn();
      window.addEventListener('sp-set-tenant', tenantListener);
      window.addEventListener('sp-set-context-id', contextListener);

      await clearClientCaches();

      window.removeEventListener('sp-set-tenant', tenantListener);
      window.removeEventListener('sp-set-context-id', contextListener);

      expect(sessionStorage.length).toBe(0);
      expect(localStorage.getItem('sp.tenantId')).toBeNull();
      expect(localStorage.getItem('sp.preference.workspace.v1')).toContain('user-1');
      expect(deletedCaches).toEqual(['v1', 'v2']);
      expect(unregister).toHaveBeenCalledTimes(1);
      expect(deletedDbs).toEqual(['db-ok', 'db-err', 'db-blocked', 'db-throw']);
      expect(tenantListener).toHaveBeenCalledTimes(1);
      expect(contextListener).toHaveBeenCalledTimes(1);
    });

    it('restores snapshot and optionally rebuilds contextId when preserveSessionContext is true', async () => {
      const {clearClientCaches} = await import('./session');
      setStoredTenantId('t1');
      setStoredRoleId('r1', 't1');
      setStoredContextId('old-ctx', 't1', 'r1');

      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response(JSON.stringify({contextId: 'rebuilt-ctx'}), {
          status: 200,
          headers: {'content-type': 'application/json'},
        }),
      );

      const contextEvents: unknown[] = [];
      const onContext = (e: Event) => contextEvents.push((e as CustomEvent).detail);
      window.addEventListener('sp-set-context-id', onContext);

      await clearClientCaches({preserveSessionContext: true, rebuildContextId: true});

      window.removeEventListener('sp-set-context-id', onContext);

      expect(localStorage.getItem('sp.tenantId')).toBe('t1');
      expect(localStorage.getItem('sp.contextId:t1:role:r1')).toBe('rebuilt-ctx');
      expect(contextEvents).toEqual([
        {tenantId: 't1', roleId: 'r1', contextId: 'old-ctx'},
        {tenantId: 't1', roleId: 'r1', contextId: 'rebuilt-ctx'},
      ]);
    });

    it('handles throwing browser cleanup APIs and event dispatchers gracefully', async () => {
      const {clearClientCaches} = await import('./session');
      const clearSpy = vi.spyOn(sessionStorage, 'clear').mockImplementation(() => {
        throw new Error('storage blocked');
      });
      const dispatchSpy = vi.spyOn(window, 'dispatchEvent').mockImplementation(() => {
        throw new Error('dispatch blocked');
      });
      Object.defineProperty(globalThis, 'caches', {
        configurable: true,
        value: {keys: vi.fn(async () => {
          throw new Error('cache blocked');
        })},
      });
      Object.defineProperty(navigator, 'serviceWorker', {
        configurable: true,
        value: {getRegistrations: vi.fn(async () => {
          throw new Error('sw blocked');
        })},
      });
      Object.defineProperty(globalThis, 'indexedDB', {
        configurable: true,
        value: {databases: vi.fn(async () => {
          throw new Error('idb blocked');
        })},
      });

      await expect(clearClientCaches({preserveSessionContext: false})).resolves.toBeUndefined();

      clearSpy.mockRestore();
      dispatchSpy.mockRestore();
    });
  });

  describe('redirectToLogin', () => {
    it('navigates immediately, saves return hash, deduplicates concurrent calls, and does not block on hanging caches', async () => {
      vi.useFakeTimers();
      const {redirectToLogin} = await import('./session');

      const assign = vi.fn();
      const originalLocation = window.location;
      Object.defineProperty(window, 'location', {
        configurable: true,
        value: {assign, href: '', hash: '#/users/list'},
      });
      Object.defineProperty(globalThis, 'caches', {
        configurable: true,
        value: {keys: () => new Promise(() => {})},
      });

      try {
        const first = redirectToLogin();
        const second = redirectToLogin();

        expect(first).toBe(second);
        expect(assign).toHaveBeenCalledTimes(1);
        expect(assign).toHaveBeenCalledWith('/login');
        expect((window as SessionWindow).__simplepointSessionExiting).toBe(true);
        expect(sessionStorage.getItem('sp.returnHash')).toBe('#/users/list');

        await vi.advanceTimersByTimeAsync(250);
        await expect(first).resolves.toBeUndefined();
      } finally {
        Object.defineProperty(window, 'location', {configurable: true, value: originalLocation});
      }
    });

    it('falls back to location.href when location.assign throws and tolerates storage errors', async () => {
      const {redirectToLogin} = await import('./session');
      const originalLocation = window.location;
      const locationMock = {
        assign: vi.fn(() => {
          throw new Error('assign unsupported');
        }),
        href: '',
        hash: '#/orders',
      };
      Object.defineProperty(window, 'location', {configurable: true, value: locationMock});
      const setItemSpy = vi.spyOn(sessionStorage, 'setItem').mockImplementation(() => {
        throw new Error('quota');
      });

      try {
        await redirectToLogin();
        expect(locationMock.href).toBe('/login');
      } finally {
        setItemSpy.mockRestore();
        Object.defineProperty(window, 'location', {configurable: true, value: originalLocation});
      }
    });
  });

  describe('redirectToLogout', () => {
    it('fetches CSRF token, clears caches, and submits a hidden POST /logout form', async () => {
      const {redirectToLogout} = await import('./session');
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response(
          JSON.stringify({token: 'logout-csrf', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
          {status: 200, headers: {'content-type': 'application/json'}},
        ),
      );
      localStorage.setItem('sp.tenantId', 't1');
      sessionStorage.setItem('k', 'v');

      const requestSubmitSpy = vi.spyOn(HTMLFormElement.prototype, 'requestSubmit').mockImplementation(() => {});

      await redirectToLogout();

      expect((window as SessionWindow).__simplepointSessionExiting).toBe(true);
      expect(localStorage.getItem('sp.tenantId')).toBeNull();
      expect(sessionStorage.length).toBe(0);
      expect(requestSubmitSpy).toHaveBeenCalledTimes(1);

      const form = document.body.querySelector('form');
      expect(form).not.toBeNull();
      expect(form?.method).toBe('post');
      expect(form?.getAttribute('action')).toBe('/logout');
      expect(form?.style.display).toBe('none');

      const input = form?.querySelector('input[type="hidden"]') as HTMLInputElement | null;
      expect(input?.name).toBe('_csrf');
      expect(input?.value).toBe('logout-csrf');
    });

    it('falls back to documentElement.appendChild and form.submit when body/requestSubmit throw', async () => {
      const {redirectToLogout} = await import('./session');
      globalThis.fetch = vi.fn<typeof fetch>().mockResolvedValue(
        new Response(
          JSON.stringify({token: 'tok', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
          {status: 200, headers: {'content-type': 'application/json'}},
        ),
      );

      const bodyAppendSpy = vi.spyOn(document.body, 'appendChild').mockImplementation(() => {
        throw new Error('body detached');
      });
      const requestSubmitSpy = vi.spyOn(HTMLFormElement.prototype, 'requestSubmit').mockImplementation(() => {
        throw new Error('unsupported');
      });
      const submitSpy = vi.spyOn(HTMLFormElement.prototype, 'submit').mockImplementation(() => {});

      await redirectToLogout();

      expect(submitSpy).toHaveBeenCalledTimes(1);
      const appendedForm = document.documentElement.querySelector(':scope > form');
      expect(appendedForm).not.toBeNull();
      appendedForm?.remove();

      bodyAppendSpy.mockRestore();
      requestSubmitSpy.mockRestore();
      submitSpy.mockRestore();
    });
  });
});
