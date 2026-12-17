import {get} from '../api/methods';

/** Custom DOM event dispatched whenever plugin installation, activation, upgrade, or uninstall state changes. */
export const PLUGINS_CHANGED_EVENT = 'sp:plugins-changed';

/** Maximum consecutive remote load failures before the circuit breaker opens for the remote. */
export const REMOTE_CIRCUIT_FAILURE_THRESHOLD = 3;

/** Duration (ms) a tripped remote circuit breaker remains OPEN before allowing a probe retry. */
export const REMOTE_CIRCUIT_COOLDOWN_MS = 60_000;

/** Default timeout (ms) applied to dynamic remote module loads. */
export const DEFAULT_REMOTE_LOAD_TIMEOUT_MS = 10_000;

const REMOTE_NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_-]{0,63}$/;
const DANGEROUS_SCHEME_PATTERN = /^(?:javascript|data|vbscript|file|blob):/i;
const CONTROL_OR_WHITESPACE_PATTERN = /[\u0000-\u001f\u007f\s\\]/;
const ENCODED_TRAVERSAL_PATTERN = /(?:%2e%2e|%2e\.|\.%2e|%252e)/i;

export interface PluginsChangedDetail {
  reason?: string;
  pluginId?: string;
}

export interface PluginRemoteExposeView {
  extensionType: string;
  extensionKey: string;
  remoteComponent: string;
  routePath?: string | null;
  title?: string | null;
  config?: Record<string, unknown> | null;
}

export interface PluginRemoteManifestView {
  pluginId: string;
  pluginVersion: string;
  tier: string;
  remoteName: string;
  entryUrl: string;
  mfVersion: string;
  integrity?: string | null;
  exposes: PluginRemoteExposeView[];
}

export interface HostModuleFederationBridge {
  registerRemotes: (remotes: Array<{name: string; entry: string; alias?: string}>) => void;
  loadRemote: <T = unknown>(spec: string) => Promise<T | null>;
  preloadRemote?: (spec: string) => Promise<void>;
}

export type RemoteUrlValidationResult = {valid: true; url: string} | {valid: false; reason: string};

export type CircuitStatus = 'CLOSED' | 'OPEN';

export interface RemoteCircuitState {
  remoteName: string;
  status: CircuitStatus;
  consecutiveFailures: number;
  openedAt: number | null;
  cooldownUntil: number | null;
  lastError: string | null;
}

export type PluginRemoteErrorCode =
  'BRIDGE_UNBOUND' | 'INVALID_SPEC' | 'PLUGIN_INACTIVE' | 'CIRCUIT_OPEN' | 'TIMEOUT' | 'EMPTY_MODULE' | 'LOAD_FAILED';

export class PluginRemoteError extends Error {
  readonly code: PluginRemoteErrorCode;
  readonly remoteName: string;
  readonly cause?: unknown;

  constructor(code: PluginRemoteErrorCode, remoteName: string, message: string, cause?: unknown) {
    super(message);
    this.name = 'PluginRemoteError';
    this.code = code;
    this.remoteName = remoteName;
    if (cause !== undefined) {
      this.cause = cause;
    }
  }
}

interface InternalCircuitEntry {
  consecutiveFailures: number;
  openedAt: number | null;
  cooldownUntil: number | null;
  lastError: string | null;
}

interface PluginRemoteRuntimeSingleton {
  bridge: HostModuleFederationBridge | null;
  activeRemotes: Map<string, PluginRemoteManifestView>;
  knownPluginRemotes: Set<string>;
  registeredSignatures: Map<string, string>;
  moduleCache: Map<string, Promise<unknown>>;
  circuits: Map<string, InternalCircuitEntry>;
  syncedOnce: boolean;
  syncInFlight: Promise<PluginRemoteManifestView[]> | null;
  eventListenerBound: boolean;
  eventHandler: ((event: Event) => void) | null;
  generation: number;
}

declare global {
  // eslint-disable-next-line no-var
  var __SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__: PluginRemoteRuntimeSingleton | undefined;
}

let runtimeEpoch = 0;

function getRuntimeState(): PluginRemoteRuntimeSingleton {
  let state = globalThis.__SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__;
  if (!state) {
    state = {
      bridge: null,
      activeRemotes: new Map(),
      knownPluginRemotes: new Set(),
      registeredSignatures: new Map(),
      moduleCache: new Map(),
      circuits: new Map(),
      syncedOnce: false,
      syncInFlight: null,
      eventListenerBound: false,
      eventHandler: null,
      generation: 0,
    };
    globalThis.__SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__ = state;
  }

  if (typeof window !== 'undefined' && !state.eventListenerBound) {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent<PluginsChangedDetail | undefined>).detail;
      handlePluginsChanged(detail);
    };
    window.addEventListener(PLUGINS_CHANGED_EVENT, handler);
    state.eventHandler = handler;
    state.eventListenerBound = true;
  }

  return state;
}

function handlePluginsChanged(detail?: PluginsChangedDetail) {
  const state = globalThis.__SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__;
  if (!state) return;

  state.generation += 1;
  state.moduleCache.clear();
  state.syncedOnce = false;
  state.syncInFlight = null;

  if (detail?.pluginId) {
    let matched = false;
    for (const [remoteName, manifest] of state.activeRemotes.entries()) {
      if (manifest.pluginId === detail.pluginId) {
        state.circuits.delete(remoteName);
        state.registeredSignatures.delete(remoteName);
        matched = true;
      }
    }
    if (!matched) {
      state.circuits.clear();
    }
  } else {
    state.circuits.clear();
  }

  if (state.bridge) {
    void syncActivePluginRemotes().catch(() => {
      // Background re-sync after plugin mutation is non-blocking.
    });
  }
}

/** Dispatches the global `sp:plugins-changed` notification so host and remotes refresh dynamic plugin state. */
export function notifyPluginsChanged(detail?: PluginsChangedDetail): void {
  if (typeof window === 'undefined') return;
  try {
    window.dispatchEvent(new CustomEvent<PluginsChangedDetail>(PLUGINS_CHANGED_EVENT, {detail: detail ?? {}}));
  } catch {
    // Ignore dispatch errors in restricted non-browser runtimes.
  }
}

function hasPathTraversal(input: string): boolean {
  if (input.includes('..') || ENCODED_TRAVERSAL_PATTERN.test(input)) {
    return true;
  }
  try {
    const decoded = decodeURIComponent(input);
    if (decoded.includes('..') || decoded.includes('\\')) {
      return true;
    }
  } catch {
    // Malformed percent-encoding is unsafe in remote entry URLs.
    return true;
  }
  return false;
}

/**
 * Validates a Module Federation remote entry URL before registration:
 * - Allows same-origin relative paths starting with `/` (rejecting `//`, `..`, `%2e%2e`, backslashes, whitespace, control chars).
 * - Allows `https:` URLs (and `http:` only when hostname matches `window.location.hostname` for local development).
 * - Explicitly rejects `javascript:`, `data:`, `vbscript:`, `file:`, and `blob:` schemes.
 */
export function validateRemoteEntryUrl(entryUrl: string): RemoteUrlValidationResult {
  if (typeof entryUrl !== 'string' || entryUrl.length === 0) {
    return {valid: false, reason: 'Remote entry URL must be a non-empty string'};
  }

  if (CONTROL_OR_WHITESPACE_PATTERN.test(entryUrl)) {
    return {valid: false, reason: 'Remote entry URL contains whitespace, control characters, or backslashes'};
  }

  if (DANGEROUS_SCHEME_PATTERN.test(entryUrl)) {
    return {valid: false, reason: 'Remote entry URL uses a forbidden scheme'};
  }

  if (entryUrl.startsWith('/')) {
    if (entryUrl.startsWith('//')) {
      return {valid: false, reason: 'Protocol-relative remote entry URLs are forbidden'};
    }
    const pathPart = entryUrl.split(/[?#]/, 1)[0];
    if (hasPathTraversal(pathPart)) {
      return {valid: false, reason: 'Remote entry path contains traversal segments'};
    }
    try {
      const origin = 'https://simplepoint.local';
      const parsed = new URL(entryUrl, origin);
      if (parsed.origin !== origin || !parsed.pathname.startsWith('/')) {
        return {valid: false, reason: 'Relative remote entry URL escaped same-origin boundary'};
      }
      return {valid: true, url: entryUrl};
    } catch {
      return {valid: false, reason: 'Relative remote entry URL is malformed'};
    }
  }

  let parsed: URL;
  try {
    parsed = new URL(entryUrl);
  } catch {
    return {valid: false, reason: 'Remote entry URL is not a valid URL'};
  }

  const protocol = parsed.protocol.toLowerCase();
  if (DANGEROUS_SCHEME_PATTERN.test(protocol)) {
    return {valid: false, reason: `Forbidden protocol: ${protocol}`};
  }

  if (parsed.username || parsed.password) {
    return {valid: false, reason: 'Remote entry URL must not embed credentials'};
  }

  if (protocol === 'http:') {
    const currentHostname =
      typeof window !== 'undefined' && window.location?.hostname ? window.location.hostname.toLowerCase() : '';
    if (!currentHostname || parsed.hostname.toLowerCase() !== currentHostname) {
      return {
        valid: false,
        reason: 'Plain HTTP remote entry URLs are only permitted on the current local hostname',
      };
    }
  } else if (protocol !== 'https:') {
    return {valid: false, reason: `Unsupported protocol: ${protocol}`};
  }

  const rawAfterAuthority = entryUrl.slice(protocol.length + 2);
  const pathStart = rawAfterAuthority.indexOf('/');
  const rawPathPart = pathStart >= 0 ? rawAfterAuthority.slice(pathStart).split(/[?#]/, 1)[0] : '';
  if (hasPathTraversal(rawPathPart) || hasPathTraversal(parsed.pathname)) {
    return {valid: false, reason: 'Remote entry URL pathname contains traversal segments'};
  }

  return {valid: true, url: parsed.toString()};
}

/** Appends deterministic plugin identity and version cache-busting query parameters to a validated entry URL. */
export function appendPluginCacheBust(entryUrl: string, pluginId: string, pluginVersion: string): string {
  const isRelative = entryUrl.startsWith('/');
  const parsed = isRelative ? new URL(entryUrl, 'https://simplepoint.local') : new URL(entryUrl);
  parsed.searchParams.set('_sp_plugin', pluginId);
  parsed.searchParams.set('_sp_v', pluginVersion);
  return isRelative ? `${parsed.pathname}${parsed.search}${parsed.hash}` : parsed.toString();
}

/** Normalizes a Module Federation remote coordinate (`mf://remote/Comp` or `remote/Comp`) and extracts its container name. */
export function normalizeRemoteSpec(remoteSpec: string): {normalizedSpec: string; remoteName: string} {
  const trimmed = typeof remoteSpec === 'string' ? remoteSpec.trim() : '';
  const withoutScheme = trimmed.replace(/^mf:\/\//i, '').replace(/^\/+/, '');
  const slashIdx = withoutScheme.indexOf('/');
  const remoteName = slashIdx > 0 ? withoutScheme.slice(0, slashIdx) : withoutScheme;
  return {normalizedSpec: withoutScheme, remoteName};
}

/** Resolves an expose component path (`./Widget`, `mf://remote/Widget`, or `remote/Widget`) against its container name. */
export function resolvePluginRemoteSpec(remoteName: string, remoteComponent: string): string {
  const trimmedComponent = remoteComponent.trim();
  if (/^mf:\/\//i.test(trimmedComponent)) {
    return normalizeRemoteSpec(trimmedComponent).normalizedSpec;
  }
  if (trimmedComponent.startsWith('./')) {
    return `${remoteName.trim()}/${trimmedComponent.slice(2)}`;
  }
  if (trimmedComponent.includes('/')) {
    return trimmedComponent.replace(/^\/+/, '');
  }
  return `${remoteName.trim()}/${trimmedComponent}`;
}

function evictModuleCacheForRemote(state: PluginRemoteRuntimeSingleton, remoteName: string): void {
  const prefix = `${remoteName}/`;
  for (const key of state.moduleCache.keys()) {
    if (key.startsWith(prefix) || key.startsWith(`${remoteName}::`)) {
      state.moduleCache.delete(key);
    }
  }
}

/**
 * Binds the host application's `@module-federation/runtime` instance into the global singleton bridge.
 * Returns an unbind callback that cleans up only if this bridge is still active.
 */
export function bindHostModuleFederationBridge(bridge: HostModuleFederationBridge): () => void {
  const state = getRuntimeState();
  state.bridge = bridge;

  // Register any active plugin remotes that were already synced before the bridge finished binding.
  if (state.activeRemotes.size > 0) {
    const pending: Array<{name: string; entry: string; alias?: string}> = [];
    for (const manifest of state.activeRemotes.values()) {
      const validation = validateRemoteEntryUrl(manifest.entryUrl);
      if (!validation.valid) continue;
      const entry = appendPluginCacheBust(validation.url, manifest.pluginId, manifest.pluginVersion);
      const signature = `${manifest.pluginId}@${manifest.pluginVersion}@${entry}`;
      if (state.registeredSignatures.get(manifest.remoteName) !== signature) {
        pending.push({name: manifest.remoteName, entry});
        state.registeredSignatures.set(manifest.remoteName, signature);
      }
    }
    if (pending.length > 0) {
      bridge.registerRemotes(pending);
    }
  }

  return () => {
    if (state.bridge === bridge) {
      state.bridge = null;
    }
  };
}

/** Returns the currently bound host Module Federation bridge, if any. */
export function getHostModuleFederationBridge(): HostModuleFederationBridge | null {
  return getRuntimeState().bridge;
}

/** Returns all currently active validated plugin remote manifests. */
export function getActivePluginRemoteManifests(): PluginRemoteManifestView[] {
  return Array.from(getRuntimeState().activeRemotes.values());
}

/** Returns the active manifest for a single remote container name, if registered and active. */
export function getActivePluginRemoteManifest(remoteName: string): PluginRemoteManifestView | undefined {
  return getRuntimeState().activeRemotes.get(remoteName);
}

/** Checks whether a given remote container name or logical pluginId is currently active. */
export function isPluginRemoteActive(remoteNameOrPluginId: string): boolean {
  const state = getRuntimeState();
  if (state.activeRemotes.has(remoteNameOrPluginId)) {
    return true;
  }
  for (const manifest of state.activeRemotes.values()) {
    if (manifest.pluginId === remoteNameOrPluginId) {
      return true;
    }
  }
  return false;
}

/** Clears cached module promises for a single remote container or all containers. */
export function clearPluginRemoteModuleCache(remoteName?: string): void {
  const state = getRuntimeState();
  if (!remoteName) {
    state.moduleCache.clear();
    return;
  }
  evictModuleCacheForRemote(state, remoteName);
}

/** Returns the live circuit breaker state for a remote container. */
export function getRemoteCircuitState(remoteName: string, now = Date.now()): RemoteCircuitState {
  const state = getRuntimeState();
  const entry = state.circuits.get(remoteName);
  if (!entry) {
    return {
      remoteName,
      status: 'CLOSED',
      consecutiveFailures: 0,
      openedAt: null,
      cooldownUntil: null,
      lastError: null,
    };
  }
  if (entry.cooldownUntil !== null && now < entry.cooldownUntil) {
    return {
      remoteName,
      status: 'OPEN',
      consecutiveFailures: entry.consecutiveFailures,
      openedAt: entry.openedAt,
      cooldownUntil: entry.cooldownUntil,
      lastError: entry.lastError,
    };
  }
  // Cooldown has expired (or threshold not yet reached); allow the next attempt through.
  return {
    remoteName,
    status: 'CLOSED',
    consecutiveFailures: entry.consecutiveFailures,
    openedAt: null,
    cooldownUntil: null,
    lastError: entry.lastError,
  };
}

/** Returns a monotonic runtime revision token that advances on plugin changes, tenant sync deltas, or circuit resets. */
export function getPluginRemoteRuntimeGeneration(): string {
  const state = getRuntimeState();
  return `${runtimeEpoch}:${state.generation}`;
}

/** Resets the circuit breaker and evicts stale cached modules for a remote so an operator retry can proceed. */
export function resetRemoteCircuit(remoteName: string): void {
  const state = getRuntimeState();
  state.circuits.delete(remoteName);
  evictModuleCacheForRemote(state, remoteName);
  state.generation += 1;
}

function recordRemoteFailure(state: PluginRemoteRuntimeSingleton, remoteName: string, error: unknown): void {
  const now = Date.now();
  const previous = state.circuits.get(remoteName);
  const consecutiveFailures = (previous?.consecutiveFailures ?? 0) + 1;
  const lastError = error instanceof Error ? error.message : String(error ?? 'Unknown remote load error');
  const shouldOpen = consecutiveFailures >= REMOTE_CIRCUIT_FAILURE_THRESHOLD;
  state.circuits.set(remoteName, {
    consecutiveFailures,
    openedAt: shouldOpen ? now : (previous?.openedAt ?? null),
    cooldownUntil: shouldOpen ? now + REMOTE_CIRCUIT_COOLDOWN_MS : null,
    lastError,
  });
}

function recordRemoteSuccess(state: PluginRemoteRuntimeSingleton, remoteName: string): void {
  state.circuits.delete(remoteName);
}

/**
 * Fetches `/common/plugins/extensions/remotes`, validates each `entryUrl`, appends cache-busting
 * `?_sp_plugin=<id>&_sp_v=<version>`, registers active remotes through the host MF bridge, and
 * evicts removed, uninstalled, or upgraded remote caches.
 */
export async function syncActivePluginRemotes(signal?: AbortSignal): Promise<PluginRemoteManifestView[]> {
  const state = getRuntimeState();
  if (!signal && state.syncInFlight) {
    return state.syncInFlight;
  }

  const startGeneration = state.generation;
  const run = (async () => {
    const rawList = await get<PluginRemoteManifestView[]>('/common/plugins/extensions/remotes', undefined, {
      signal,
      notifyOnError: false,
    });

    if (signal?.aborted) {
      return [];
    }

    const manifests = Array.isArray(rawList) ? rawList : [];
    const nextActive = new Map<string, PluginRemoteManifestView>();
    const remotesToRegister: Array<{name: string; entry: string; alias?: string}> = [];
    const pendingSignatures = new Map<string, string>();

    for (const manifest of manifests) {
      if (!manifest || typeof manifest !== 'object') continue;
      const remoteName = typeof manifest.remoteName === 'string' ? manifest.remoteName.trim() : '';
      const pluginId = typeof manifest.pluginId === 'string' ? manifest.pluginId.trim() : '';
      const pluginVersion = typeof manifest.pluginVersion === 'string' ? manifest.pluginVersion.trim() : '';
      const entryUrl = typeof manifest.entryUrl === 'string' ? manifest.entryUrl : '';

      if (!remoteName || !REMOTE_NAME_PATTERN.test(remoteName) || !pluginId || !pluginVersion) {
        console.warn('[PluginRemoteRuntime] Skipping malformed remote manifest:', manifest);
        continue;
      }

      const validation = validateRemoteEntryUrl(entryUrl);
      if (!validation.valid) {
        console.warn(
          `[PluginRemoteRuntime] Rejected unsafe remote entry URL for ${pluginId} (${remoteName}): ${validation.reason}`,
        );
        continue;
      }

      const normalizedManifest: PluginRemoteManifestView = {
        ...manifest,
        pluginId,
        pluginVersion,
        remoteName,
        entryUrl: validation.url,
        exposes: Array.isArray(manifest.exposes) ? manifest.exposes : [],
      };
      nextActive.set(remoteName, normalizedManifest);
      state.knownPluginRemotes.add(remoteName);

      const cacheBustedEntry = appendPluginCacheBust(validation.url, pluginId, pluginVersion);
      const signature = `${pluginId}@${pluginVersion}@${cacheBustedEntry}`;
      const previousSignature = state.registeredSignatures.get(remoteName);

      if (previousSignature !== signature) {
        remotesToRegister.push({name: remoteName, entry: cacheBustedEntry});
        pendingSignatures.set(remoteName, signature);
        // Upgraded or re-pointed remote: evict old module caches and reset prior circuit state.
        evictModuleCacheForRemote(state, remoteName);
        state.circuits.delete(remoteName);
      }
    }

    // If a newer plugins-changed generation started while this request was in flight, avoid clobbering newer state.
    if (startGeneration !== state.generation) {
      return Array.from(state.activeRemotes.values());
    }

    // Evict remotes that were removed, disabled, or uninstalled since the previous sync.
    let topologyChanged = remotesToRegister.length > 0;
    for (const previousRemoteName of state.activeRemotes.keys()) {
      if (!nextActive.has(previousRemoteName)) {
        evictModuleCacheForRemote(state, previousRemoteName);
        state.registeredSignatures.delete(previousRemoteName);
        state.circuits.delete(previousRemoteName);
        topologyChanged = true;
      }
    }

    state.activeRemotes = nextActive;

    if (remotesToRegister.length > 0 && state.bridge) {
      state.bridge.registerRemotes(remotesToRegister);
      for (const [name, signature] of pendingSignatures.entries()) {
        state.registeredSignatures.set(name, signature);
      }
    }

    if (topologyChanged) {
      state.generation += 1;
    }

    state.syncedOnce = true;
    return Array.from(nextActive.values());
  })();

  if (!signal) {
    state.syncInFlight = run;
    const clearInFlight = () => {
      if (state.syncInFlight === run) {
        state.syncInFlight = null;
      }
    };
    run.then(clearInFlight, clearInFlight);
  }

  return run;
}

function withTimeout<T>(promise: Promise<T>, timeoutMs: number, remoteName: string, spec: string): Promise<T> {
  if (!Number.isFinite(timeoutMs) || timeoutMs <= 0) {
    return promise;
  }
  return new Promise<T>((resolve, reject) => {
    const timer = setTimeout(() => {
      reject(
        new PluginRemoteError('TIMEOUT', remoteName, `Loading remote module "${spec}" timed out after ${timeoutMs}ms`),
      );
    }, timeoutMs);

    promise.then(
      (value) => {
        clearTimeout(timer);
        resolve(value);
      },
      (error) => {
        clearTimeout(timer);
        reject(error);
      },
    );
  });
}

/**
 * Loads a Module Federation remote module through the host-bound bridge with:
 * - Lazy one-shot plugin remote manifest synchronization
 * - Active plugin enforcement for plugin-registered remotes
 * - Circuit breaker fail-fast protection (3 consecutive failures -> 60s OPEN)
 * - Bounded timeout (default 10,000ms)
 * - Version-scoped module caching with automatic eviction on `sp:plugins-changed`
 */
export async function loadDynamicPluginRemote<T = Record<string, unknown>>(
  remoteSpec: string,
  options?: {timeoutMs?: number; pluginId?: string},
): Promise<T> {
  const state = getRuntimeState();
  const {normalizedSpec, remoteName} = normalizeRemoteSpec(remoteSpec);

  if (!normalizedSpec || !remoteName || !normalizedSpec.includes('/')) {
    throw new PluginRemoteError(
      'INVALID_SPEC',
      remoteName || 'unknown',
      `Invalid remote module specifier: ${remoteSpec}`,
    );
  }

  const bridge = state.bridge;
  if (!bridge) {
    throw new PluginRemoteError(
      'BRIDGE_UNBOUND',
      remoteName,
      'Host Module Federation bridge has not been initialized yet',
    );
  }

  if (!state.syncedOnce) {
    try {
      await syncActivePluginRemotes();
    } catch {
      // Allow built-in host remotes to proceed even if plugin manifest discovery is temporarily unavailable.
    }
  }

  const activeManifest = state.activeRemotes.get(remoteName);

  // Enforce active state for remotes owned by the plugin registry or explicitly bound to a pluginId.
  if (options?.pluginId) {
    const pluginActive = activeManifest?.pluginId === options.pluginId;
    if (!pluginActive) {
      throw new PluginRemoteError(
        'PLUGIN_INACTIVE',
        remoteName,
        `Plugin "${options.pluginId}" (remote "${remoteName}") is not active in the current workspace`,
      );
    }
  } else if (!activeManifest && state.knownPluginRemotes.has(remoteName)) {
    throw new PluginRemoteError(
      'PLUGIN_INACTIVE',
      remoteName,
      `Plugin remote "${remoteName}" is no longer active in the current workspace`,
    );
  }

  const circuit = getRemoteCircuitState(remoteName);
  if (circuit.status === 'OPEN') {
    throw new PluginRemoteError(
      'CIRCUIT_OPEN',
      remoteName,
      `Remote "${remoteName}" circuit breaker is OPEN after ${circuit.consecutiveFailures} consecutive failures`,
    );
  }

  const versionKey = activeManifest ? `${activeManifest.pluginId}@${activeManifest.pluginVersion}` : 'host';
  const cacheKey = `${normalizedSpec}::${versionKey}`;
  const cached = state.moduleCache.get(cacheKey);
  if (cached) {
    return cached as Promise<T>;
  }

  const timeoutMs = options?.timeoutMs ?? DEFAULT_REMOTE_LOAD_TIMEOUT_MS;
  let loadPromise!: Promise<T>;
  loadPromise = (async () => {
    try {
      const loaded = await withTimeout(bridge.loadRemote<T>(normalizedSpec), timeoutMs, remoteName, normalizedSpec);
      if (loaded == null) {
        throw new PluginRemoteError(
          'EMPTY_MODULE',
          remoteName,
          `Remote module "${normalizedSpec}" resolved to an empty module`,
        );
      }
      recordRemoteSuccess(state, remoteName);
      return loaded;
    } catch (error) {
      if (state.moduleCache.get(cacheKey) === loadPromise) {
        state.moduleCache.delete(cacheKey);
      }
      recordRemoteFailure(state, remoteName, error);
      if (error instanceof PluginRemoteError) {
        throw error;
      }
      throw new PluginRemoteError(
        'LOAD_FAILED',
        remoteName,
        error instanceof Error ? error.message : `Failed to load remote module "${normalizedSpec}"`,
        error,
      );
    }
  })();

  state.moduleCache.set(cacheKey, loadPromise);
  return loadPromise;
}

/** Resets all runtime singleton state and listeners. Intended strictly for isolated unit tests. */
export function resetPluginRemoteRuntimeForTests(): void {
  const state = globalThis.__SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__;
  if (state && typeof window !== 'undefined' && state.eventHandler) {
    window.removeEventListener(PLUGINS_CHANGED_EVENT, state.eventHandler);
  }
  globalThis.__SIMPLEPOINT_PLUGIN_REMOTE_RUNTIME__ = undefined;
  runtimeEpoch += 1;
}
