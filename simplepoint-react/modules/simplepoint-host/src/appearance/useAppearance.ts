import {createContext, useContext, useEffect, useLayoutEffect, useMemo, useSyncExternalStore} from 'react';
import {usePreference} from '@simplepoint/shared/preferences/usePreference';
import {cachedPreferenceUser} from '@simplepoint/shared/preferences/cache';
import {APPEARANCE_KEY, DEFAULT_APPEARANCE, adoptLegacyAppearance, initialAppearance, normalizeAppearance} from './model';
import type {Appearance, ResolvedMode} from './model';
import {applyAppearance, resolveMode, systemIsDark} from './document';

interface AppearanceState {
  appearance: Appearance;
  resolvedMode: ResolvedMode;
  updateAppearance(patch: Partial<Appearance>): void;
  resetAppearance(): void;
  failed: boolean;
  retry(): void;
}

export const AppearanceContext = createContext<AppearanceState | null>(null);

export function useAppearance() {
  const value = useContext(AppearanceContext);
  if (!value) throw new Error('AppearanceContext is required');
  return value;
}

function subscribeSystem(notify: () => void) {
  const query = window.matchMedia?.('(prefers-color-scheme: dark)');
  query?.addEventListener('change', notify);
  return () => query?.removeEventListener('change', notify);
}

export function useAccountAppearance(verifiedAccount?: string): AppearanceState {
  const initial = useMemo(() => initialAppearance(verifiedAccount ?? cachedPreferenceUser()), [verifiedAccount]);
  useEffect(() => {
    if (verifiedAccount) adoptLegacyAppearance(verifiedAccount);
  }, [verifiedAccount]);
  const {value: appearance, setValue, failed, retry} = usePreference(
    verifiedAccount ? APPEARANCE_KEY : undefined, initial, normalizeAppearance, undefined, verifiedAccount);
  const dark = useSyncExternalStore(subscribeSystem, systemIsDark, () => false);
  const resolvedMode = resolveMode(appearance.mode, dark);
  useLayoutEffect(() => {
    applyAppearance(document.documentElement, appearance, resolvedMode);
  }, [appearance.preset, resolvedMode]);
  return {
    appearance, resolvedMode, failed, retry,
    updateAppearance: patch => setValue(previous => ({...previous, ...patch})),
    resetAppearance: () => setValue(DEFAULT_APPEARANCE),
  };
}
