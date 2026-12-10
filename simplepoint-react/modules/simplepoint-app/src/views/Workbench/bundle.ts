export const BUNDLE_FORMAT_VERSION = 'simplepoint.app.bundle/v1';
export const MAX_BUNDLE_FILE_BYTES = 16 * 1024 * 1024;

export type BundleExportSource = 'DRAFT' | 'PUBLISHED';

export type BundleRebindKind =
  | 'FORM_RELATION'
  | 'INVERSE_VIEW'
  | 'RELATED_CALCULATION'
  | 'EXECUTION_RULE'
  | 'NAVIGATION_DIRECTORY';

export type BundleTargetScope =
  | 'SAME_APPLICATION'
  | 'EXTERNAL_APPLICATION'
  | 'WORKFLOW_OR_EXTERNAL';

export type BundleLocalizedText = {
  defaultValue: string;
  defaultLocale?: string;
  translations?: Record<string, string>;
};

export type BundleApplication = {
  name: string;
  nameLocalization?: BundleLocalizedText;
  description?: string;
  icon?: string;
  navigationGroup: boolean;
};

export type BundlePage = {
  pageKey: string;
  name: string;
  nameLocalization?: BundleLocalizedText;
  description?: string;
  kind: 'MAIN' | 'ATTACHED';
  sortOrder: number;
  formCode?: string;
};

export type BundleDirectory = {
  key: string;
  parentKey?: string;
  name?: BundleLocalizedText;
  icon?: string;
  sort?: number;
};

export type BundlePagePlacement = {
  pageKey: string;
  directoryKey?: string;
  name?: BundleLocalizedText;
  sort?: number;
};

export type BundleNavigation = {
  directories: BundleDirectory[];
  pages: BundlePagePlacement[];
};

export type BundleForm = {
  code: string;
  name: string;
  description?: string;
  document: Record<string, unknown>;
};

export type BundleRebindItem = {
  kind: BundleRebindKind;
  scope: BundleTargetScope;
  formCode?: string;
  pageKey?: string;
  itemId?: string;
  fieldId?: string;
  detailId?: string;
  targetFormCode?: string;
  summary?: string;
};

export type ApplicationBundle = {
  formatVersion: string;
  source: BundleExportSource;
  exportedAt: string;
  checksum: string;
  application: BundleApplication;
  pages: BundlePage[];
  navigation?: BundleNavigation;
  forms: BundleForm[];
  rebindItems?: BundleRebindItem[];
};

export type BundleImportOverrides = {
  name?: string;
  nameLocalization?: BundleLocalizedText;
  description?: string;
  navigationGroup?: boolean;
};

export type BundleImportCommand = {
  bundle: ApplicationBundle;
  overrides?: BundleImportOverrides;
};

export type BundleImportPreview = {
  formatVersion: string;
  source: BundleExportSource;
  checksumValid: boolean;
  applicationName: string;
  applicationNameLocalization?: BundleLocalizedText;
  pageCount: number;
  formCount: number;
  navigationDirectoryCount: number;
  formCodes: string[];
  rebindItems: BundleRebindItem[];
};

export type BundleImportResult = {
  applicationId: string;
  name: string;
  nameLocalization?: BundleLocalizedText;
  status: string;
  pageCount: number;
  formCount: number;
  rebindItems: BundleRebindItem[];
};

export type BundleRebindStatus =
  | 'READY'
  | 'ALREADY_BOUND'
  | 'WAITING_TARGET_PUBLISH'
  | 'MANUAL_REQUIRED';

export type BundleRebindEntry = BundleRebindItem & {
  status: BundleRebindStatus;
};

export type BundleRebindPreview = {
  applicationId: string;
  readyCount: number;
  waitingCount: number;
  alreadyBoundCount: number;
  manualCount: number;
  items: BundleRebindEntry[];
};

export type BundleRebindResult = {
  applicationId: string;
  appliedCount: number;
  navigationRestored: number;
  relationsRestored: number;
  remainingItems: BundleRebindEntry[];
};

export type BundleParseError =
  | 'empty'
  | 'tooLarge'
  | 'invalidJson'
  | 'invalidFormat'
  | 'unsupportedVersion';

export type BundleParseResult =
  | {ok: true; bundle: ApplicationBundle}
  | {ok: false; reason: BundleParseError};

export function bundleExportUrl(applicationId: string, source: BundleExportSource): string {
  return `/app/applications/${encodeURIComponent(applicationId)}/bundle?source=${encodeURIComponent(source)}`;
}

export function bundlePreviewUrl(): string {
  return '/app/applications/bundles/preview';
}

export function bundleImportUrl(): string {
  return '/app/applications/bundles/import';
}

export function bundleRebindPreviewUrl(applicationId: string): string {
  return `/app/applications/${encodeURIComponent(applicationId)}/bundles/rebind-preview`;
}

export function bundleRebindUrl(applicationId: string): string {
  return `/app/applications/${encodeURIComponent(applicationId)}/bundles/rebind`;
}

export function bundleFileName(applicationName: string, source: BundleExportSource): string {
  const sanitized = (applicationName ?? '')
    .trim()
    .replace(/[\\/:*?"<>|\u0000-\u001f]+/g, '-')
    .replace(/\s+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '')
    .slice(0, 64);
  const base = sanitized || 'application';
  return `${base}-${source.toLowerCase()}.bundle.json`;
}

export function parseBundleText(raw: string): BundleParseResult {
  if (typeof raw !== 'string' || !raw.trim()) {
    return {ok: false, reason: 'empty'};
  }
  if (new TextEncoder().encode(raw).byteLength > MAX_BUNDLE_FILE_BYTES) {
    return {ok: false, reason: 'tooLarge'};
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return {ok: false, reason: 'invalidJson'};
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return {ok: false, reason: 'invalidFormat'};
  }
  const candidate = parsed as Partial<ApplicationBundle>;
  if (typeof candidate.formatVersion !== 'string' || !candidate.formatVersion.trim()) {
    return {ok: false, reason: 'invalidFormat'};
  }
  if (candidate.formatVersion !== BUNDLE_FORMAT_VERSION) {
    return {ok: false, reason: 'unsupportedVersion'};
  }
  if (
    typeof candidate.checksum !== 'string'
    || !candidate.checksum.trim()
    || !candidate.application
    || typeof candidate.application !== 'object'
    || typeof candidate.application.name !== 'string'
    || !Array.isArray(candidate.pages)
    || !Array.isArray(candidate.forms)
  ) {
    return {ok: false, reason: 'invalidFormat'};
  }
  return {
    ok: true,
    bundle: {
      ...candidate,
      rebindItems: Array.isArray(candidate.rebindItems) ? candidate.rebindItems : [],
    } as ApplicationBundle,
  };
}

export function buildImportCommand(
  bundle: ApplicationBundle,
  overrides?: BundleImportOverrides,
): BundleImportCommand {
  if (!overrides) return {bundle};
  const localizedName = overrides.nameLocalization?.defaultValue?.trim();
  const plainName = overrides.name?.trim();
  const normalizedName = localizedName || plainName || undefined;
  const cleaned: BundleImportOverrides = {
    ...(normalizedName ? {name: normalizedName} : {}),
    ...(localizedName ? {nameLocalization: overrides.nameLocalization} : {}),
    ...(overrides.description !== undefined ? {description: overrides.description} : {}),
    ...(typeof overrides.navigationGroup === 'boolean' ? {navigationGroup: overrides.navigationGroup} : {}),
  };
  return Object.keys(cleaned).length > 0 ? {bundle, overrides: cleaned} : {bundle};
}
