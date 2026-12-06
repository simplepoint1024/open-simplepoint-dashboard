import {useCallback, useEffect, useRef, useState, useSyncExternalStore} from 'react';
import type {Dispatch, SetStateAction} from 'react';
import {get, put} from '../api/methods';
import {getQueryScopeSnapshot} from '../api/queryScope';
import {useQueryScope} from '../hooks/useQueryScope';
import {createPreferenceSession} from './session';
import {cachedPreference, cachedPreferenceUser, preferenceCacheKey} from './cache';
import {isSessionExiting} from '../api/sessionLifecycle';

export function preferenceUser() {
  return cachedPreferenceUser() ?? 'anonymous';
}
export {tablePreferenceIdentity} from './identity';

const subscribeUser = (notify: () => void) => {
  window.addEventListener('sp-userinfo-changed', notify); window.addEventListener('storage', notify);
  return () => {window.removeEventListener('sp-userinfo-changed', notify); window.removeEventListener('storage', notify);};
};

/** Shared account-synced storage; legacy keys remain readable, defaults are never saved on mount. */
export function usePreference<T>(key: string | undefined, initial: T, normalize: (value: unknown) => T,
  legacyLocalKey?: string, verifiedAccount?: string) {
  const queryScope = useQueryScope();
  // Account-wide preferences keep the same in-flight write queue across workspace switches.
  const scope = verifiedAccount ? undefined : JSON.stringify(queryScope);
  const cachedUser = useSyncExternalStore(subscribeUser, cachedPreferenceUser, () => undefined);
  const user = verifiedAccount ?? cachedUser ?? 'anonymous';
  const owner = JSON.stringify([user, scope, key]);
  const localKey = key ? preferenceCacheKey(user, key) : undefined;
  const [state, setState] = useState<{owner: string; value: T}>({owner, value: initial});
  const [failed, setFailed] = useState(false);
  const session = useRef<ReturnType<typeof createPreferenceSession<T>> | undefined>(undefined);
  const latest = useRef({owner, initial, normalize}); latest.current = {owner, initial, normalize};
  const valueRef = useRef(initial);
  useEffect(() => {
    const abort = new AbortController();
    const current = () => {
      if (abort.signal.aborted || latest.current.owner !== owner || isSessionExiting()) return false;
      const account = cachedPreferenceUser();
      return verifiedAccount ? !account || account === verifiedAccount
        : getQueryScopeSnapshot() === scope && (account ?? 'anonymous') === user;
    };
    const stored = localKey ? cachedPreference(localKey, latest.current.normalize) : undefined;
    let value = stored?.value ?? latest.current.initial;
    try {
      if (!stored && legacyLocalKey) {
        const legacy = localStorage.getItem(legacyLocalKey);
        if (legacy) value = latest.current.normalize(JSON.parse(legacy));
      }
    } catch { /* Invalid browser preferences fall back to the current schema. */ }
    valueRef.current = value; setState({owner, value}); setFailed(false);
    const target = async () => {
      let serverKey = key!;
      if (serverKey.length > 190) {
        const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(serverKey));
        serverKey = 'sp.preference.v1.' + Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2, '0')).join('');
      }
      if (!current()) throw new Error('Preference owner changed');
      return `/common/users/preferences?key=${encodeURIComponent(serverKey)}`;
    };
    const next = createPreferenceSession<T>({initial: value, dirty: stored?.dirty, seedIfMissing: stored?.seedIfMissing, current,
      load: async () => {
        if (!key) return undefined;
        // The preference endpoint returns the stored JSON as a raw String response. Read its
        // text explicitly so the HTTP client and this adapter do not both decode the same JSON.
        const raw = await get<string | undefined>(await target(), undefined,
          {signal: abort.signal, notifyOnError: false, responseType: 'text'});
        return raw ? latest.current.normalize(JSON.parse(raw)) : undefined;
      },
      save: async next => {
        if (key) await put(await target(), {value: JSON.stringify(next)}, {signal: abort.signal, notifyOnError: false});
      },
      change: (next, pending) => {
        valueRef.current = next; setState({owner, value: next});
        if (localKey) try {localStorage.setItem(localKey, JSON.stringify({version: 1, value: next, dirty: pending}));} catch { /* Account sync still works without browser storage. */ }
      }, failure: setFailed});
    session.current = next; void next.load();
    return () => {next.dispose(); abort.abort(); if (session.current === next) session.current = undefined;};
  }, [owner, localKey, legacyLocalKey]);
  const setValue: Dispatch<SetStateAction<T>> = useCallback(next => {
    if (latest.current.owner !== owner) return;
    session.current?.update(typeof next === 'function' ? (next as (value: T) => T)(valueRef.current) : next);
  }, [owner]);
  return {value: state.owner === owner ? state.value : initial, setValue, failed,
    retry: () => void session.current?.retry(), reset: () => setValue(latest.current.initial)};
}
