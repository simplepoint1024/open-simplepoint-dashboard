import type {Appearance, ResolvedMode, ThemeMode} from './model';
import {applyAppearanceSurfaces} from './palette';

export const systemIsDark = () => window.matchMedia?.('(prefers-color-scheme: dark)').matches ?? false;
export const resolveMode = (mode: ThemeMode, dark: boolean): ResolvedMode =>
  mode === 'system' ? (dark ? 'dark' : 'light') : mode;

export function applyAppearance(root: HTMLElement, appearance: Appearance, mode: ResolvedMode) {
  root.dataset.theme = mode;
  root.dataset.preset = appearance.preset;
  root.style.colorScheme = mode;
  applyAppearanceSurfaces(root, appearance.preset, mode);
  root.style.backgroundColor = 'var(--sp-workspace)';
}
