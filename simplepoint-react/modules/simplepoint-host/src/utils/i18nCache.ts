// utils/i18nCache.ts
import type { Language, Messages } from '@/fetches/i18n';

const CACHE_TTL_MS = 6 * 60 * 60 * 1000; // 6 小时
const VERSION_KEY = 'sp.i18n.version';
const APP_I18N_VERSION = '2';
const LANGUAGES_KEY = 'sp.i18n.languages';
const LANGUAGES_TS_KEY = 'sp.i18n.languagesAt';

export const cacheKey = (lng: string) => `sp.i18n.messages.${lng}`;
export const cacheTsKey = (lng: string) => `sp.i18n.cachedAt.${lng}`;
export const cacheNsKey = (lng: string) => `sp.i18n.namespaces.${lng}`;

const isFresh = (tsKey: string): boolean => {
  try {
    const tsRaw = localStorage.getItem(tsKey);
    if (!tsRaw) return false;
    const ts = Number(tsRaw);
    return Number.isFinite(ts) && Date.now() - ts <= CACHE_TTL_MS;
  } catch {
    return false;
  }
};

export const readStoredMessages = (lng: string): Messages | undefined => {
  try {
    if (!isFresh(cacheTsKey(lng))) return undefined;
    const raw = localStorage.getItem(cacheKey(lng));
    if (raw) return JSON.parse(raw) as Messages;
  } catch (err) {
    console.warn('[i18n] Failed to read cache:', err);
  }
  return undefined;
};

export const writeStoredMessages = (lng: string, data: Messages) => {
  try {
    localStorage.setItem(cacheKey(lng), JSON.stringify(data));
    localStorage.setItem(cacheTsKey(lng), String(Date.now()));
  } catch (err) {
    console.warn('[i18n] Failed to write cache:', err);
  }
};

export const readStoredNamespaces = (lng: string): string[] => {
  try {
    if (!isFresh(cacheTsKey(lng))) return [];
    const raw = localStorage.getItem(cacheNsKey(lng));
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter((item): item is string => typeof item === 'string' && item.length > 0) : [];
  } catch (err) {
    console.warn('[i18n] Failed to read cached namespaces:', err);
    return [];
  }
};

export const writeStoredNamespaces = (lng: string, namespaces: Iterable<string>) => {
  try {
    const unique = Array.from(new Set(namespaces)).filter(Boolean).sort();
    localStorage.setItem(cacheNsKey(lng), JSON.stringify(unique));
    if (!isFresh(cacheTsKey(lng))) {
      localStorage.setItem(cacheTsKey(lng), String(Date.now()));
    }
  } catch (err) {
    console.warn('[i18n] Failed to write cached namespaces:', err);
  }
};

export const readStoredLanguages = (): Language[] | undefined => {
  try {
    if (!isFresh(LANGUAGES_TS_KEY)) return undefined;
    const raw = localStorage.getItem(LANGUAGES_KEY);
    if (!raw) return undefined;
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) && parsed.length > 0 ? (parsed as Language[]) : undefined;
  } catch (err) {
    console.warn('[i18n] Failed to read cached languages:', err);
    return undefined;
  }
};

export const writeStoredLanguages = (languages: Language[]) => {
  if (!Array.isArray(languages) || languages.length === 0) return;
  try {
    localStorage.setItem(LANGUAGES_KEY, JSON.stringify(languages));
    localStorage.setItem(LANGUAGES_TS_KEY, String(Date.now()));
  } catch (err) {
    console.warn('[i18n] Failed to write cached languages:', err);
  }
};

export const clearI18nCaches = () => {
  try {
    const keys: string[] = [];
    for (let i = 0; i < localStorage.length; i += 1) {
      const k = localStorage.key(i);
      if (
        k
        && (k.startsWith('sp.i18n.messages.')
          || k.startsWith('sp.i18n.cachedAt.')
          || k.startsWith('sp.i18n.namespaces.')
          || k === LANGUAGES_KEY
          || k === LANGUAGES_TS_KEY)
      ) {
        keys.push(k);
      }
    }
    keys.forEach(k => localStorage.removeItem(k));
  } catch (err) {
    console.warn('[i18n] Failed to clear i18n caches:', err);
  }
};

export const checkAndUpgradeCacheVersion = () => {
  try {
    const storedV = localStorage.getItem(VERSION_KEY);
    if (storedV !== APP_I18N_VERSION) {
      clearI18nCaches();
      localStorage.setItem(VERSION_KEY, APP_I18N_VERSION);
    }
  } catch (err) {
    console.warn('[i18n] Failed to check cache version:', err);
  }
};
