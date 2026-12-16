import {clearStorageKeepingWorkspaceChoices} from '../preferences/workspace.ts';
import {getCsrfToken} from './csrf.ts';
import {beginSessionExit} from './sessionLifecycle.ts';
import {
  ensureContextId,
  getStoredContextId,
  getStoredRoleId,
  getStoredTenantId,
  setStoredContextId,
  setStoredRoleId,
  setStoredTenantId,
} from './contextId.ts';

export type SessionSnapshot = {
  tenantId?: string;
  roleId?: string;
  contextId?: string;
};

const TENANT_EVENT = 'sp-set-tenant';
const ROLE_EVENT = 'sp-set-role';
const CONTEXT_EVENT = 'sp-set-context-id';
type ContextEventDetail = { tenantId?: string; roleId?: string; contextId?: string };

export function captureSessionSnapshot(): SessionSnapshot {
  const tenantId = getStoredTenantId();
  const roleId = getStoredRoleId(tenantId);
  return {
    tenantId,
    roleId,
    contextId: getStoredContextId(tenantId, roleId),
  };
}

function emitSessionEvents(snapshot: SessionSnapshot) {
  try {
    window.dispatchEvent(new CustomEvent(TENANT_EVENT, { detail: snapshot.tenantId }));
  } catch {
    // Non-browser environments or restricted listeners may reject CustomEvent dispatch.
  }
  try {
    window.dispatchEvent(new CustomEvent(ROLE_EVENT, { detail: { tenantId: snapshot.tenantId, roleId: snapshot.roleId } }));
  } catch {
    // Best-effort event notification.
  }
  try {
    const detail: ContextEventDetail = {
      tenantId: snapshot.tenantId,
      roleId: snapshot.roleId,
      contextId: snapshot.contextId,
    };
    window.dispatchEvent(new CustomEvent(CONTEXT_EVENT, { detail }));
  } catch {
    // Best-effort event notification.
  }
}

function restoreSessionSnapshot(snapshot?: SessionSnapshot) {
  if (!snapshot) {
    return;
  }
  setStoredTenantId(snapshot.tenantId);
  setStoredRoleId(snapshot.roleId, snapshot.tenantId);
  setStoredContextId(snapshot.contextId, snapshot.tenantId, snapshot.roleId);
  emitSessionEvents(snapshot);
}

async function clearBrowserCaches() {
  clearStorageKeepingWorkspaceChoices();
  try {
    if (typeof sessionStorage !== 'undefined') sessionStorage.clear();
  } catch {
    // Private browsing or blocked storage access must not abort logout cleanup.
  }

  const tasks: Promise<unknown>[] = [];

  try {
    if (typeof caches !== 'undefined' && caches?.keys) {
      const keys = await caches.keys();
      tasks.push(Promise.allSettled(keys.map((key) => caches.delete(key))));
    }
  } catch {
    // Cache Storage API may be unavailable in insecure contexts.
  }

  try {
    if (typeof navigator !== 'undefined' && 'serviceWorker' in navigator && navigator.serviceWorker.getRegistrations) {
      const regs = await navigator.serviceWorker.getRegistrations();
      tasks.push(Promise.allSettled(regs.map((reg) => reg.unregister())));
    }
  } catch {
    // Service worker cleanup is best-effort.
  }

  try {
    const idb = typeof indexedDB !== 'undefined'
      ? (indexedDB as IDBFactory & { databases?: () => Promise<Array<{ name?: string }>> })
      : undefined;
    if (idb && typeof idb.databases === 'function') {
      const dbs = await idb.databases();
      const del = (name: string) => new Promise<void>((resolve) => {
        try {
          const req = indexedDB.deleteDatabase(name);
          req.onsuccess = () => resolve();
          req.onerror = () => resolve();
          req.onblocked = () => resolve();
        } catch {
          resolve();
        }
      });
      tasks.push(Promise.allSettled((dbs || []).map((db) => (db?.name ? del(db.name) : Promise.resolve()))));
    }
  } catch {
    // IndexedDB enumeration is optional and unsupported in some browsers.
  }

  await Promise.allSettled(tasks);
}

export async function clearClientCaches(options?: {
  preserveSessionContext?: boolean;
  rebuildContextId?: boolean;
}) {
  const preserveSessionContext = options?.preserveSessionContext ?? false;
  const snapshot = preserveSessionContext ? captureSessionSnapshot() : undefined;

  await clearBrowserCaches();

  if (!preserveSessionContext) {
    emitSessionEvents({ tenantId: undefined, contextId: undefined });
    return;
  }

  restoreSessionSnapshot(snapshot);

  if (options?.rebuildContextId && snapshot) {
    const nextContextId = await ensureContextId(snapshot.tenantId, { force: true, roleId: snapshot.roleId });
    if (nextContextId !== snapshot.contextId) {
      const nextSnapshot = { tenantId: snapshot.tenantId, roleId: snapshot.roleId, contextId: nextContextId };
      restoreSessionSnapshot(nextSnapshot);
    }
  }
}

const RETURN_HASH_KEY = 'sp.returnHash';
const MAX_RETURN_HASH_LENGTH = 512;
const DISALLOWED_RETURN_PREFIXES = ['/login', '/logout', '/register', '/oauth2', '/two-factor'];

/** Validates an internal HashRouter fragment so post-login restoration cannot open-redirect. */
export function sanitizeReturnHash(raw?: string | null): string | undefined {
  if (!raw || typeof raw !== 'string') return undefined;
  const trimmed = raw.trim();
  if (!trimmed.startsWith('#/') || trimmed.length > MAX_RETURN_HASH_LENGTH) return undefined;
  if (trimmed === '#/' || trimmed.startsWith('#//') || /[\r\n\u0000]/.test(trimmed)) return undefined;
  const path = trimmed.slice(1).split(/[?#]/)[0].toLowerCase();
  if (DISALLOWED_RETURN_PREFIXES.some(prefix => path === prefix || path.startsWith(prefix + '/'))) {
    return undefined;
  }
  return trimmed;
}

/** Reads and clears the saved post-login hash route once after authentication succeeds. */
export function consumeReturnHash(): string | undefined {
  try {
    if (typeof sessionStorage === 'undefined') return undefined;
    const raw = sessionStorage.getItem(RETURN_HASH_KEY);
    if (raw !== null) sessionStorage.removeItem(RETURN_HASH_KEY);
    return sanitizeReturnHash(raw);
  } catch {
    return undefined;
  }
}

let loginRedirectPromise: Promise<void> | undefined;

export function redirectToLogin() {
  if (loginRedirectPromise) {
    return loginRedirectPromise;
  }
  const returnHash = typeof window !== 'undefined' ? sanitizeReturnHash(window.location.hash) : undefined;
  beginSessionExit();
  const cleanup = clearClientCaches({ preserveSessionContext: false });
  if (returnHash) {
    try {
      if (typeof sessionStorage !== 'undefined') sessionStorage.setItem(RETURN_HASH_KEY, returnHash);
    } catch {
      // Storing return hash is best-effort when sessionStorage is unavailable.
    }
  }
  try {
    window.location.assign('/login');
  } catch {
    try {
      window.location.href = '/login';
    } catch {
      // Non-browser test environments may not expose mutable window.location.
    }
  }
  loginRedirectPromise = Promise.race([
    cleanup,
    new Promise<void>((resolve) => setTimeout(resolve, 250)),
  ]);
  return loginRedirectPromise;
}

export async function redirectToLogout() {
  const csrf = await getCsrfToken();
  beginSessionExit();
  await clearBrowserCaches();

  const form = document.createElement('form');
  form.method = 'post';
  form.action = '/logout';
  form.style.display = 'none';
  const token = document.createElement('input');
  token.type = 'hidden';
  token.name = csrf.parameterName;
  token.value = csrf.token;
  form.appendChild(token);

  try {
    (document.body ?? document.documentElement).appendChild(form);
  } catch {
    document.documentElement.appendChild(form);
  }

  try {
    form.requestSubmit();
  } catch {
    form.submit();
  }
}
