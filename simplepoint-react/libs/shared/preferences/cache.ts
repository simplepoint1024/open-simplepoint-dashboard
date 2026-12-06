export const preferenceCacheKey = (user: string, key: string) => `sp.preference.v1.${user}.${key}`;

export function cachedPreference<T>(key: string, normalize: (value: unknown) => T) {
  try {
    const raw = localStorage.getItem(key);
    const cache = raw && JSON.parse(raw);
    return cache?.version === 1 ? {value: normalize(cache.value), dirty: cache.dirty === true,
      ...(cache.seedIfMissing === true ? {seedIfMissing: true} : {})} : undefined;
  } catch {return undefined;}
}

export function cachedPreferenceUser(): string | undefined {
  try {
    const user = JSON.parse(sessionStorage.getItem('sp.userinfo') ?? '{}');
    const id = user?.sub ?? user?.id ?? user?.username ?? user?.preferred_username;
    return id == null ? undefined : String(id);
  } catch {return undefined;}
}
