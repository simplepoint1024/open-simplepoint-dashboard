import {cachedPreference, preferenceCacheKey} from './cache.ts';

export type AppearancePreset = 'classic' | 'google';
export type ResolvedMode = 'light' | 'dark';
export type ThemeMode = ResolvedMode | 'system';
export type AppearanceSize = 'small' | 'middle' | 'large';
export interface Appearance {
  preset: AppearancePreset;
  mode: ThemeMode;
  size: AppearanceSize;
}

export const APPEARANCE_KEY = 'appearance.v1';
export const DEFAULT_APPEARANCE: Appearance = {preset: 'classic', mode: 'light', size: 'middle'};

export function normalizeAppearance(value: unknown): Appearance {
  const input = value as Partial<Appearance> | null;
  return {
    preset: input?.preset === 'google' ? 'google' : 'classic',
    mode: input?.mode === 'dark' || input?.mode === 'system' ? input.mode : 'light',
    size: input?.size === 'large' || input?.size === 'small' ? input.size : 'middle',
  };
}

function legacyAppearance(): Appearance | undefined {
  try {
    const mode = localStorage.getItem('sp.theme'), size = localStorage.getItem('sp.globalSize');
    return mode || size ? normalizeAppearance({mode, size}) : undefined;
  } catch {return undefined;}
}

export function initialAppearance(user?: string): Appearance {
  const cache = user ? cachedPreference(preferenceCacheKey(user, APPEARANCE_KEY), normalizeAppearance) : undefined;
  return cache?.value ?? legacyAppearance() ?? DEFAULT_APPEARANCE;
}

/** Only the authenticated account may claim the previous device-wide choices. */
export function adoptLegacyAppearance(user: string) {
  const previous = legacyAppearance();
  if (!previous) return;
  try {
    const key = preferenceCacheKey(user, APPEARANCE_KEY);
    if (!cachedPreference(key, normalizeAppearance)) {
      const seedIfMissing = previous.mode !== DEFAULT_APPEARANCE.mode || previous.size !== DEFAULT_APPEARANCE.size;
      localStorage.setItem(key, JSON.stringify({version: 1, value: previous, dirty: false, seedIfMissing}));
    }
    localStorage.removeItem('sp.theme');
    localStorage.removeItem('sp.globalSize');
  } catch { /* Read-only browsers still use the original choices. */ }
}

/** Preserve only the allowlisted visual choices across session cleanup, including unsynced edits. */
export function appearanceCaches(users: Iterable<string>) {
  const values = new Map<string, string>();
  for (const user of users) {
    const key = preferenceCacheKey(user, APPEARANCE_KEY);
    const cache = cachedPreference(key, normalizeAppearance);
    if (cache) values.set(key, JSON.stringify({version: 1, ...cache}));
  }
  return values;
}
