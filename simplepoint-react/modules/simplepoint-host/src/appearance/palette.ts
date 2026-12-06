import type {AppearancePreset, ResolvedMode} from './model';

interface PreviewPalette {
  primary: string;
  workspace: string;
  surface: string;
  onSurface: string;
  selected: string;
  outlineVariant: string;
}

interface MaterialPalette extends PreviewPalette {
  onPrimary: string;
  primaryHover: string;
  primaryPressed: string;
  onSelected: string;
  surfaceContainer: string;
  surfaceContainerHigh: string;
  onSurfaceVariant: string;
  outline: string;
  error: string;
  onError: string;
  elevation: ReturnType<typeof elevation>;
}

// Popovers use a filter so their arrow casts the same shadow as the panel.
function elevation(contact: string, ambient: string) {
  return {
    surface: `0 1px 2px 0 ${contact}, 0 1px 3px 1px ${ambient}`,
    raised: `0 1px 3px 0 ${contact}, 0 4px 8px 3px ${ambient}`,
    dialog: `0 4px 12px 0 ${contact}, 0 12px 28px 4px ${ambient}`,
    popover: `drop-shadow(0 1px 2px ${contact}) drop-shadow(0 4px 8px ${ambient})`,
  };
}

// Material 3 role pairs tuned for Google Workspace desktop shells. Keep surfaces opaque for sticky cells and overlays.
export const materialPalette: Record<ResolvedMode, MaterialPalette> = {
  light: {
    primary: '#0b57d0', onPrimary: '#ffffff', primaryHover: '#0842a0', primaryPressed: '#062e6f',
    selected: '#d3e3fd', onSelected: '#041e49', workspace: '#f0f4f9', surface: '#ffffff',
    surfaceContainer: '#e9eef6', surfaceContainerHigh: '#dde3ea', onSurface: '#1f1f1f', onSurfaceVariant: '#444746',
    outline: '#747775', outlineVariant: '#e0e2e0', error: '#b3261e', onError: '#ffffff',
    elevation: elevation('rgb(60 64 67 / 18%)', 'rgb(60 64 67 / 10%)'),
  },
  dark: {
    primary: '#a8c7fa', onPrimary: '#062e6f', primaryHover: '#bdd6fb', primaryPressed: '#8ab4f8',
    selected: '#004a77', onSelected: '#c2e7ff', workspace: '#131314', surface: '#1b1b1f',
    surfaceContainer: '#282a2c', surfaceContainerHigh: '#333537', onSurface: '#e3e3e3', onSurfaceVariant: '#c4c7c5',
    outline: '#8e918f', outlineVariant: '#3c4043', error: '#ffb4ab', onError: '#690005',
    elevation: elevation('rgb(0 0 0 / 45%)', 'rgb(0 0 0 / 28%)'),
  },
};

export const classicPalette: Record<ResolvedMode, PreviewPalette & {
  primaryHover: string;
  primaryActive: string;
  surfaceElevated: string;
  surfaceSubtle: string;
  onSurfaceVariant: string;
  border: string;
}> = {
  light: {
    primary: '#1677ff', primaryHover: '#4096ff', primaryActive: '#0958d9',
    workspace: '#f4f6f9', surface: '#ffffff', surfaceElevated: '#ffffff', surfaceSubtle: '#f8fafc',
    onSurface: '#0f172a', onSurfaceVariant: '#475569',
    selected: '#eff6ff', border: '#cbd5e1', outlineVariant: '#e2e8f0',
  },
  dark: {
    primary: '#3b82f6', primaryHover: '#60a5fa', primaryActive: '#2563eb',
    workspace: '#0b0f17', surface: '#111827', surfaceElevated: '#1e293b', surfaceSubtle: '#162032',
    onSurface: '#f1f5f9', onSurfaceVariant: '#94a3b8',
    selected: '#172554', border: '#334155', outlineVariant: '#1e293b',
  },
};

export function previewPalette(preset: AppearancePreset, mode: ResolvedMode): PreviewPalette {
  return (preset === 'google' ? materialPalette : classicPalette)[mode];
}

/** Also runs before React mounts, when Ant's scoped tokens are not available yet. */
export function applyAppearanceSurfaces(root: HTMLElement, preset: AppearancePreset, mode: ResolvedMode) {
  const palette = previewPalette(preset, mode);
  root.style.setProperty('--sp-workspace', palette.workspace);
  root.style.setProperty('--sp-surface', palette.surface);
  root.style.setProperty('--sp-on-surface', palette.onSurface);
  const material = preset === 'google' ? materialPalette[mode] : undefined;
  const classic = preset === 'classic' ? classicPalette[mode] : undefined;
  root.style.setProperty('--sp-surface-container', material?.surfaceContainer ?? classic?.surfaceSubtle ?? palette.workspace);
  root.style.setProperty('--sp-surface-container-high', material?.surfaceContainerHigh ?? classic?.surfaceElevated ?? palette.workspace);
  root.style.setProperty('--sp-selected', palette.selected);
  root.style.setProperty('--sp-on-selected', material?.onSelected ?? palette.onSurface);
  if (material) {
    root.style.setProperty('--sp-on-primary', material.onPrimary);
    root.style.setProperty('--sp-popover-shadow', material.elevation.popover);
  } else {
    root.style.removeProperty('--sp-on-primary');
    root.style.removeProperty('--sp-popover-shadow');
  }
}
