import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

vi.mock('../api/methods', () => ({
  get: vi.fn(),
}));

import {get} from '../api/methods';
import {
  PLUGINS_CHANGED_EVENT,
  PluginRemoteError,
  REMOTE_CIRCUIT_COOLDOWN_MS,
  appendPluginCacheBust,
  bindHostModuleFederationBridge,
  clearPluginRemoteModuleCache,
  getActivePluginRemoteManifest,
  getActivePluginRemoteManifests,
  getHostModuleFederationBridge,
  getPluginRemoteRuntimeGeneration,
  getRemoteCircuitState,
  isPluginRemoteActive,
  loadDynamicPluginRemote,
  normalizeRemoteSpec,
  notifyPluginsChanged,
  resetPluginRemoteRuntimeForTests,
  resetRemoteCircuit,
  resolvePluginRemoteSpec,
  syncActivePluginRemotes,
  validateRemoteEntryUrl,
  type HostModuleFederationBridge,
  type PluginRemoteManifestView,
} from './dynamicRemoteRuntime';

const mockedGet = vi.mocked(get);

function createManifest(overrides: Partial<PluginRemoteManifestView> = {}): PluginRemoteManifestView {
  return {
    pluginId: 'com.acme.crm',
    pluginVersion: '1.0.0',
    tier: 'REMOTE_SERVICE',
    remoteName: 'acmeCrm',
    entryUrl: '/plugins/acme-crm/mf/mf-manifest.json',
    mfVersion: '2.0',
    integrity: null,
    exposes: [
      {
        extensionType: 'PORTAL_WIDGET',
        extensionKey: 'crm.pipeline@1',
        remoteComponent: 'acmeCrm/PipelineWidget',
        routePath: null,
        title: 'CRM Pipeline',
        config: null,
      },
    ],
    ...overrides,
  };
}

describe('dynamicRemoteRuntime', () => {
  beforeEach(() => {
    resetPluginRemoteRuntimeForTests();
    mockedGet.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
    resetPluginRemoteRuntimeForTests();
  });

  describe('validateRemoteEntryUrl', () => {
    it('allows safe same-origin relative paths and HTTPS URLs', () => {
      expect(validateRemoteEntryUrl('/plugins/crm/mf-manifest.json')).toEqual({
        valid: true,
        url: '/plugins/crm/mf-manifest.json',
      });
      expect(validateRemoteEntryUrl('/plugins/crm/mf-manifest.json?channel=stable')).toEqual({
        valid: true,
        url: '/plugins/crm/mf-manifest.json?channel=stable',
      });
      expect(validateRemoteEntryUrl('https://cdn.acme.example.com/mf/mf-manifest.json')).toEqual({
        valid: true,
        url: 'https://cdn.acme.example.com/mf/mf-manifest.json',
      });
    });

    it('allows plain HTTP only when hostname matches current window.location.hostname', () => {
      const localHost = window.location.hostname || 'localhost';
      const localHttp = validateRemoteEntryUrl(`http://${localHost}:4001/mf/mf-manifest.json`);
      expect(localHttp.valid).toBe(true);

      const remoteHttp = validateRemoteEntryUrl('http://untrusted-external.example.com/mf-manifest.json');
      expect(remoteHttp.valid).toBe(false);
    });

    it('rejects protocol-relative URLs, path traversal, encoded traversal, backslashes, whitespace, and control chars', () => {
      expect(validateRemoteEntryUrl('//evil.example.com/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/../secret/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/%2e%2e/secret/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/%2E%2E/secret/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/a\\b/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/crm /mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/crm\n/mf-manifest.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('https://cdn.example.com/a/../b/mf.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('https://user:pass@cdn.example.com/mf.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('').valid).toBe(false);
    });

    it('explicitly rejects dangerous URI schemes', () => {
      expect(validateRemoteEntryUrl('javascript:alert(1)').valid).toBe(false);
      expect(validateRemoteEntryUrl('JAVASCRIPT:void(0)').valid).toBe(false);
      expect(validateRemoteEntryUrl('data:text/javascript,alert(1)').valid).toBe(false);
      expect(validateRemoteEntryUrl('vbscript:msgbox(1)').valid).toBe(false);
      expect(validateRemoteEntryUrl('file:///etc/passwd').valid).toBe(false);
    });
  });

  describe('spec & cache-bust helpers', () => {
    it('appends cache-busting query params preserving relative and absolute URLs', () => {
      expect(appendPluginCacheBust('/plugins/crm/mf.json', 'com.acme.crm', '1.2.3')).toBe(
        '/plugins/crm/mf.json?_sp_plugin=com.acme.crm&_sp_v=1.2.3',
      );
      expect(appendPluginCacheBust('/plugins/crm/mf.json?env=prod', 'com.acme.crm', '1.2.3')).toBe(
        '/plugins/crm/mf.json?env=prod&_sp_plugin=com.acme.crm&_sp_v=1.2.3',
      );
      expect(appendPluginCacheBust('https://cdn.example.com/mf.json', 'com.acme.crm', '2.0.0')).toBe(
        'https://cdn.example.com/mf.json?_sp_plugin=com.acme.crm&_sp_v=2.0.0',
      );
    });

    it('normalizes mf:// and ./ specs consistently', () => {
      expect(normalizeRemoteSpec('mf://acmeCrm/PipelineWidget')).toEqual({
        normalizedSpec: 'acmeCrm/PipelineWidget',
        remoteName: 'acmeCrm',
      });
      expect(resolvePluginRemoteSpec('acmeCrm', './PipelineWidget')).toBe('acmeCrm/PipelineWidget');
      expect(resolvePluginRemoteSpec('acmeCrm', 'mf://acmeCrm/PipelineWidget')).toBe('acmeCrm/PipelineWidget');
    });
  });

  describe('syncActivePluginRemotes & version cache-busting', () => {
    it('fetches active remotes, filters unsafe URLs, appends cache-busting params, and registers via host bridge', async () => {
      const registerRemotes = vi.fn();
      const loadRemote = vi.fn();
      bindHostModuleFederationBridge({registerRemotes, loadRemote});

      const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
      mockedGet.mockResolvedValueOnce([
        createManifest(),
        createManifest({
          pluginId: 'com.evil.xss',
          remoteName: 'evilRemote',
          entryUrl: 'javascript:alert(1)',
        }),
      ]);

      const synced = await syncActivePluginRemotes();

      expect(mockedGet).toHaveBeenCalledWith(
        '/common/plugins/extensions/remotes',
        undefined,
        expect.objectContaining({notifyOnError: false}),
      );
      expect(synced).toHaveLength(1);
      expect(getActivePluginRemoteManifests()).toHaveLength(1);
      expect(registerRemotes).toHaveBeenCalledTimes(1);
      expect(registerRemotes).toHaveBeenCalledWith([
        {
          name: 'acmeCrm',
          entry: '/plugins/acme-crm/mf/mf-manifest.json?_sp_plugin=com.acme.crm&_sp_v=1.0.0',
        },
      ]);
      warnSpy.mockRestore();
    });

    it('re-registers with bumped version and evicts stale module cache when a plugin is upgraded', async () => {
      const registerRemotes = vi.fn();
      const v1Module = {default: () => 'v1'};
      const v2Module = {default: () => 'v2'};
      const loadRemote = vi.fn().mockResolvedValueOnce(v1Module).mockResolvedValueOnce(v2Module);
      bindHostModuleFederationBridge({registerRemotes, loadRemote});

      mockedGet.mockResolvedValueOnce([createManifest({pluginVersion: '1.0.0'})]);
      await syncActivePluginRemotes();

      const first = await loadDynamicPluginRemote('acmeCrm/PipelineWidget', {pluginId: 'com.acme.crm'});
      const cached = await loadDynamicPluginRemote('acmeCrm/PipelineWidget', {pluginId: 'com.acme.crm'});
      expect(first).toBe(v1Module);
      expect(cached).toBe(v1Module);
      expect(loadRemote).toHaveBeenCalledTimes(1);

      // Upgrade to v2.0.0
      mockedGet.mockResolvedValueOnce([createManifest({pluginVersion: '2.0.0'})]);
      await syncActivePluginRemotes();

      expect(registerRemotes).toHaveBeenCalledTimes(2);
      expect(registerRemotes).toHaveBeenLastCalledWith([
        {
          name: 'acmeCrm',
          entry: '/plugins/acme-crm/mf/mf-manifest.json?_sp_plugin=com.acme.crm&_sp_v=2.0.0',
        },
      ]);

      const second = await loadDynamicPluginRemote('acmeCrm/PipelineWidget', {pluginId: 'com.acme.crm'});
      expect(second).toBe(v2Module);
      expect(loadRemote).toHaveBeenCalledTimes(2);
    });
  });

  describe('circuit breaker & retry', () => {
    it('opens circuit after 3 consecutive failures, fails fast for 60s, and recovers after resetRemoteCircuit', async () => {
      vi.useFakeTimers();
      vi.setSystemTime(new Date('2026-12-17T10:00:00Z'));

      const registerRemotes = vi.fn();
      const loadRemote = vi
        .fn()
        .mockRejectedValueOnce(new Error('network error 1'))
        .mockRejectedValueOnce(new Error('network error 2'))
        .mockRejectedValueOnce(new Error('network error 3'))
        .mockResolvedValueOnce({default: () => 'recovered'});
      bindHostModuleFederationBridge({registerRemotes, loadRemote});

      mockedGet.mockResolvedValue([createManifest()]);
      await syncActivePluginRemotes();

      // Failures 1 and 2 keep circuit CLOSED
      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toThrow('network error 1');
      expect(getRemoteCircuitState('acmeCrm').status).toBe('CLOSED');
      expect(getRemoteCircuitState('acmeCrm').consecutiveFailures).toBe(1);

      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toThrow('network error 2');
      expect(getRemoteCircuitState('acmeCrm').status).toBe('CLOSED');
      expect(getRemoteCircuitState('acmeCrm').consecutiveFailures).toBe(2);

      // Failure 3 trips circuit OPEN
      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toThrow('network error 3');
      const openState = getRemoteCircuitState('acmeCrm');
      expect(openState.status).toBe('OPEN');
      expect(openState.consecutiveFailures).toBe(3);
      expect(openState.cooldownUntil).toBe(Date.now() + REMOTE_CIRCUIT_COOLDOWN_MS);

      // Subsequent load fails fast without calling bridge.loadRemote
      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toMatchObject({
        code: 'CIRCUIT_OPEN',
      });
      expect(loadRemote).toHaveBeenCalledTimes(3);

      // Manual reset allows immediate retry to succeed
      resetRemoteCircuit('acmeCrm');
      expect(getRemoteCircuitState('acmeCrm').status).toBe('CLOSED');
      expect(getRemoteCircuitState('acmeCrm').consecutiveFailures).toBe(0);

      const recovered = await loadDynamicPluginRemote('acmeCrm/Widget');
      expect(recovered).toEqual({default: expect.any(Function)});
      expect(loadRemote).toHaveBeenCalledTimes(4);
    });

    it('closes circuit automatically after 60s cooldown expires', async () => {
      vi.useFakeTimers();
      vi.setSystemTime(new Date('2026-12-17T10:00:00Z'));

      const loadRemote = vi
        .fn()
        .mockRejectedValueOnce(new Error('err-1'))
        .mockRejectedValueOnce(new Error('err-2'))
        .mockRejectedValueOnce(new Error('err-3'))
        .mockResolvedValueOnce({default: () => 'after-cooldown'});
      bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote});

      mockedGet.mockResolvedValue([createManifest()]);
      await syncActivePluginRemotes();

      for (let i = 0; i < 3; i++) {
        await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toThrow();
      }
      expect(getRemoteCircuitState('acmeCrm').status).toBe('OPEN');

      // Advance past 60s cooldown
      vi.advanceTimersByTime(REMOTE_CIRCUIT_COOLDOWN_MS + 1);
      expect(getRemoteCircuitState('acmeCrm').status).toBe('CLOSED');

      const result = await loadDynamicPluginRemote('acmeCrm/Widget');
      expect(result).toEqual({default: expect.any(Function)});
      expect(getRemoteCircuitState('acmeCrm').consecutiveFailures).toBe(0);
    });
  });

  describe('timeout handling', () => {
    it('rejects with TIMEOUT error when bridge.loadRemote hangs past timeoutMs', async () => {
      vi.useFakeTimers();

      const hangingPromise = new Promise<null>(() => {
        // intentionally never settles
      });
      const bridge: HostModuleFederationBridge = {
        registerRemotes: vi.fn(),
        loadRemote: vi.fn().mockReturnValue(hangingPromise),
      };
      bindHostModuleFederationBridge(bridge);
      mockedGet.mockResolvedValue([createManifest()]);
      await syncActivePluginRemotes();

      const loadPromise = loadDynamicPluginRemote('acmeCrm/SlowWidget', {timeoutMs: 1500});
      const expectation = expect(loadPromise).rejects.toMatchObject({
        name: 'PluginRemoteError',
        code: 'TIMEOUT',
        remoteName: 'acmeCrm',
      });
      await vi.advanceTimersByTimeAsync(1500);
      await expectation;
      expect(getRemoteCircuitState('acmeCrm').consecutiveFailures).toBe(1);
    });
  });

  describe('sp:plugins-changed event cache eviction & re-sync', () => {
    it('evicts cached modules and blocks uninstalled plugin remotes when sp:plugins-changed fires', async () => {
      const registerRemotes = vi.fn();
      const v1Module = {default: () => 'v1'};
      const loadRemote = vi.fn().mockResolvedValue(v1Module);
      bindHostModuleFederationBridge({registerRemotes, loadRemote});

      // Initially active
      mockedGet.mockResolvedValueOnce([createManifest()]);
      const loaded = await loadDynamicPluginRemote('acmeCrm/PipelineWidget', {
        pluginId: 'com.acme.crm',
      });
      expect(loaded).toBe(v1Module);
      expect(loadRemote).toHaveBeenCalledTimes(1);

      // Plugin is uninstalled -> next remotes fetch returns empty list
      mockedGet.mockResolvedValueOnce([]);
      const eventSpy = vi.fn();
      window.addEventListener(PLUGINS_CHANGED_EVENT, eventSpy);
      notifyPluginsChanged({reason: 'uninstall', pluginId: 'com.acme.crm'});
      window.removeEventListener(PLUGINS_CHANGED_EVENT, eventSpy);
      expect(eventSpy).toHaveBeenCalledTimes(1);

      // Subsequent load must reject with PLUGIN_INACTIVE instead of serving stale cache
      await expect(
        loadDynamicPluginRemote('acmeCrm/PipelineWidget', {pluginId: 'com.acme.crm'}),
      ).rejects.toBeInstanceOf(PluginRemoteError);
      await expect(loadDynamicPluginRemote('acmeCrm/PipelineWidget', {pluginId: 'com.acme.crm'})).rejects.toMatchObject(
        {code: 'PLUGIN_INACTIVE'},
      );
      // Even without pluginId, known uninstalled plugin remote is rejected
      await expect(loadDynamicPluginRemote('acmeCrm/PipelineWidget')).rejects.toMatchObject({
        code: 'PLUGIN_INACTIVE',
      });
      expect(loadRemote).toHaveBeenCalledTimes(1);
    });

    it('still loads built-in host remotes that are not managed by the plugin registry', async () => {
      const builtInMod = {default: () => 'builtin'};
      const loadRemote = vi.fn().mockResolvedValue(builtInMod);
      bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote});

      mockedGet.mockResolvedValueOnce([]);
      const result = await loadDynamicPluginRemote('common/BuiltinWidget');
      expect(result).toBe(builtInMod);
      expect(loadRemote).toHaveBeenCalledWith('common/BuiltinWidget');
    });

    it('covers URL validation, spec helpers, bridge lifecycle, cache eviction, and error branches', async () => {
      const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});

      // Additional URL validation edge cases
      expect(validateRemoteEntryUrl('/plugins/%E0%A4%A/mf.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('/plugins/a%5cb/mf.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('not-a-valid-url').valid).toBe(false);
      expect(validateRemoteEntryUrl('ftp://cdn.example.com/mf.json').valid).toBe(false);
      expect(validateRemoteEntryUrl('https://cdn.example.com').valid).toBe(true);
      expect(validateRemoteEntryUrl('blob:https://example.com/123').valid).toBe(false);

      // Additional spec helper branches
      expect(normalizeRemoteSpec('acmeCrm')).toEqual({normalizedSpec: 'acmeCrm', remoteName: 'acmeCrm'});
      expect(normalizeRemoteSpec(null as unknown as string)).toEqual({normalizedSpec: '', remoteName: ''});
      expect(resolvePluginRemoteSpec('acmeCrm', '/acmeCrm/Widget')).toBe('acmeCrm/Widget');
      expect(resolvePluginRemoteSpec('acmeCrm', 'Widget')).toBe('acmeCrm/Widget');

      // Error guards before bridge binding
      await expect(loadDynamicPluginRemote('invalid-no-slash')).rejects.toMatchObject({code: 'INVALID_SPEC'});
      await expect(loadDynamicPluginRemote('')).rejects.toMatchObject({code: 'INVALID_SPEC', remoteName: 'unknown'});
      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toMatchObject({code: 'BRIDGE_UNBOUND'});

      // Sync BEFORE binding bridge -> deferred registration happens when bridge binds
      mockedGet.mockResolvedValueOnce([
        null as unknown as PluginRemoteManifestView,
        {
          pluginId: '  ',
          pluginVersion: 123 as unknown as string,
          remoteName: '123-bad',
          entryUrl: null as unknown as string,
        } as unknown as PluginRemoteManifestView,
        createManifest({exposes: null as unknown as PluginRemoteManifestView['exposes']}),
      ]);
      const syncedBeforeBind = await syncActivePluginRemotes();
      expect(syncedBeforeBind).toHaveLength(1);
      expect(getActivePluginRemoteManifest('acmeCrm')?.pluginId).toBe('com.acme.crm');
      expect(isPluginRemoteActive('acmeCrm')).toBe(true);
      expect(isPluginRemoteActive('com.acme.crm')).toBe(true);
      expect(isPluginRemoteActive('missing')).toBe(false);
      expect(getHostModuleFederationBridge()).toBeNull();

      const registerRemotes = vi.fn();
      const loadRemote = vi
        .fn()
        .mockResolvedValueOnce(null)
        .mockRejectedValueOnce('string-failure')
        .mockResolvedValueOnce({default: () => 'ok'});
      const bridge: HostModuleFederationBridge = {registerRemotes, loadRemote};
      const unbind = bindHostModuleFederationBridge(bridge);
      expect(getHostModuleFederationBridge()).toBe(bridge);
      expect(registerRemotes).toHaveBeenCalledTimes(1);

      // Empty module & non-Error rejection & timeoutMs=0 bypass
      await expect(loadDynamicPluginRemote('acmeCrm/EmptyWidget', {timeoutMs: 0})).rejects.toMatchObject({
        code: 'EMPTY_MODULE',
      });
      await expect(loadDynamicPluginRemote('acmeCrm/StringErr')).rejects.toMatchObject({
        code: 'LOAD_FAILED',
      });
      const loaded = await loadDynamicPluginRemote('acmeCrm/OkWidget');
      expect(loaded).toEqual({default: expect.any(Function)});

      // Cache clearing (single remote and full clear)
      clearPluginRemoteModuleCache('acmeCrm');
      clearPluginRemoteModuleCache();

      // Re-binding the same bridge does not duplicate registration; unbinding old bridge is safe
      const otherBridge: HostModuleFederationBridge = {registerRemotes: vi.fn(), loadRemote};
      const unbindOther = bindHostModuleFederationBridge(otherBridge);
      unbind();
      expect(getHostModuleFederationBridge()).toBe(otherBridge);
      unbindOther();
      expect(getHostModuleFederationBridge()).toBeNull();

      // Aborted signal & non-array response
      const ac = new AbortController();
      ac.abort();
      mockedGet.mockResolvedValueOnce([createManifest()]);
      expect(await syncActivePluginRemotes(ac.signal)).toEqual([]);

      mockedGet.mockResolvedValueOnce({invalid: true} as unknown as PluginRemoteManifestView[]);
      expect(await syncActivePluginRemotes()).toEqual([]);

      // Concurrent sync deduplication & generation-mismatch guard
      let resolvePending!: (value: PluginRemoteManifestView[]) => void;
      const pendingPromise = new Promise<PluginRemoteManifestView[]>((resolve) => {
        resolvePending = resolve;
      });
      mockedGet.mockReturnValueOnce(pendingPromise);
      const genBefore = getPluginRemoteRuntimeGeneration();
      const callsBefore = mockedGet.mock.calls.length;
      const p1 = syncActivePluginRemotes();
      const p2 = syncActivePluginRemotes();
      expect(mockedGet).toHaveBeenCalledTimes(callsBefore + 1);
      // Dispatch global plugins-changed without detail (clears all circuits and bumps generation)
      notifyPluginsChanged();
      expect(getPluginRemoteRuntimeGeneration()).not.toBe(genBefore);
      resolvePending([createManifest()]);
      await Promise.all([p1, p2]);

      // Dispatch plugins-changed with non-matching pluginId when bridge is bound (triggers background sync failure catch)
      bindHostModuleFederationBridge(otherBridge);
      mockedGet.mockRejectedValueOnce(new Error('sync offline'));
      notifyPluginsChanged({pluginId: 'com.other.unmatched'});
      await Promise.resolve();

      // Lazy initial sync fails gracefully for built-in host remotes
      resetPluginRemoteRuntimeForTests();
      const builtInLoad = vi.fn().mockResolvedValue({default: 'host-ok'});
      bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote: builtInLoad});
      mockedGet.mockRejectedValueOnce(new Error('discovery down'));
      expect(await loadDynamicPluginRemote('common/FallbackWidget')).toEqual({default: 'host-ok'});

      warnSpy.mockRestore();
    });
  });
});
