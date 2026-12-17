import type {RJSFSchema} from '@rjsf/utils';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';

export type MobileReleasePlatform = 'ANDROID' | 'IOS';
export type MobileReleaseStatus = 'DRAFT' | 'PUBLISHED' | 'DEPRECATED';

export type MobileReleaseView = {
  id: string;
  platform: MobileReleasePlatform;
  versionName: string;
  buildNumber: number;
  status: MobileReleaseStatus;
  forceUpdate: boolean;
  minSupportedBuildNumber?: number | null;
  releaseNotes?: string | null;
  downloadUrl?: string | null;
  storageObjectId?: string | null;
  fileName?: string | null;
  fileSize?: number | null;
  sha256?: string | null;
  latest: boolean;
  publishedAt?: string | null;
  publishedBy?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  version?: number | null;
};

export type MobileReleaseUploadResult = {
  storageObjectId: string;
  fileName: string;
  fileSize: number;
  sha256: string;
  contentType?: string | null;
};

export type MobileReleaseUpsertRequest = {
  platform: MobileReleasePlatform;
  versionName: string;
  buildNumber: number;
  forceUpdate: boolean;
  minSupportedBuildNumber?: number | null;
  releaseNotes?: string;
  downloadUrl?: string;
  storageObjectId?: string | null;
  fileName?: string | null;
  fileSize?: number | null;
  sha256?: string | null;
  publishNow: boolean;
};

export type MobileReleaseFormValues = {
  platform: MobileReleasePlatform;
  versionName: string;
  buildNumber: number;
  forceUpdate: boolean;
  minSupportedBuildNumber?: number;
  downloadUrl?: string;
  releaseNotes?: string;
  publishNow: boolean;
};

export type UploadedPackageMeta = {
  storageObjectId: string;
  fileName: string;
  fileSize: number;
  sha256?: string | null;
};

export type MobileReleaseFormLabels = {
  platform: string;
  android: string;
  ios: string;
  versionName: string;
  buildNumber: string;
  forceUpdate: string;
  minSupportedBuildNumber: string;
  downloadUrl: string;
  releaseNotes: string;
  publishNow: string;
};

export type MobileReleaseTableOptionLabels = {
  android: string;
  ios: string;
  draft: string;
  published: string;
  deprecated: string;
};

const trimToUndefined = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

/** Generates a monotonically increasing UTC time-based build number: ((year - 2020) * 100000000) + MMDDHHmm. */
export function generateUtcBuildNumber(now: Date = new Date()): number {
  const yearOffset = Math.max(0, now.getUTCFullYear() - 2020);
  const month = now.getUTCMonth() + 1;
  const day = now.getUTCDate();
  const hour = now.getUTCHours();
  const minute = now.getUTCMinutes();
  const mmddhhmm = month * 1_000_000 + day * 10_000 + hour * 100 + minute;
  return yearOffset * 100_000_000 + mmddhhmm;
}

export function formatFileSize(bytes?: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function shortSha256(sha256?: string | null): string {
  const trimmed = trimToUndefined(sha256);
  if (!trimmed) return '—';
  return trimmed.length > 14 ? `${trimmed.slice(0, 12)}…` : trimmed;
}

export function mobileReleaseStatusTone(status?: string | null): StatusTone {
  switch (status?.toUpperCase()) {
    case 'PUBLISHED':
      return 'success';
    case 'DRAFT':
      return 'warning';
    case 'DEPRECATED':
      return 'neutral';
    default:
      return 'neutral';
  }
}

export function hasMobileReleaseArtifact(row?: MobileReleaseView | null): boolean {
  if (!row) return false;
  return Boolean(trimToUndefined(row.storageObjectId) || trimToUndefined(row.downloadUrl));
}

export function canPublishMobileRelease(row?: MobileReleaseView | null): boolean {
  if (!row) return false;
  return row.status !== 'PUBLISHED' && hasMobileReleaseArtifact(row);
}

export function canDeprecateMobileRelease(row?: MobileReleaseView | null): boolean {
  if (!row) return false;
  return row.status !== 'DEPRECATED';
}

export function enrichMobileReleaseTableSchema<T extends TableSchema>(
  schema: T,
  labels: MobileReleaseTableOptionLabels,
): T {
  const next = structuredClone(schema);
  const properties = next.properties;
  if (properties?.platform) {
    const {enum: _enum, ...rest} = properties.platform;
    properties.platform = {
      ...rest,
      oneOf: [
        {const: 'ANDROID', title: labels.android},
        {const: 'IOS', title: labels.ios},
      ],
    };
  }
  if (properties?.status) {
    const {enum: _enum, ...rest} = properties.status;
    properties.status = {
      ...rest,
      oneOf: [
        {const: 'DRAFT', title: labels.draft},
        {const: 'PUBLISHED', title: labels.published},
        {const: 'DEPRECATED', title: labels.deprecated},
      ],
    };
  }
  return next;
}

export function defaultMobileReleaseFormValues(now: Date = new Date()): MobileReleaseFormValues {
  return {
    platform: 'ANDROID',
    versionName: '',
    buildNumber: generateUtcBuildNumber(now),
    forceUpdate: false,
    minSupportedBuildNumber: undefined,
    downloadUrl: '',
    releaseNotes: '',
    publishNow: false,
  };
}

export function toMobileReleaseFormValues(row: MobileReleaseView): MobileReleaseFormValues {
  return {
    platform: row.platform,
    versionName: row.versionName,
    buildNumber: row.buildNumber,
    forceUpdate: Boolean(row.forceUpdate),
    minSupportedBuildNumber: row.minSupportedBuildNumber ?? undefined,
    downloadUrl: row.storageObjectId ? '' : (row.downloadUrl ?? ''),
    releaseNotes: row.releaseNotes ?? '',
    publishNow: row.status === 'PUBLISHED',
  };
}

export function toUploadedPackageMeta(row: MobileReleaseView): UploadedPackageMeta | null {
  if (!row.storageObjectId) return null;
  return {
    storageObjectId: row.storageObjectId,
    fileName: row.fileName ?? row.storageObjectId,
    fileSize: row.fileSize ?? 0,
    sha256: row.sha256 ?? null,
  };
}

export function toMobileReleaseUpsertPayload(
  values: MobileReleaseFormValues,
  uploaded: UploadedPackageMeta | null,
): MobileReleaseUpsertRequest {
  const minBuild =
    values.minSupportedBuildNumber != null && Number.isFinite(Number(values.minSupportedBuildNumber))
      ? Math.trunc(Number(values.minSupportedBuildNumber))
      : null;

  return {
    platform: values.platform,
    versionName: values.versionName.trim(),
    buildNumber: Math.trunc(Number(values.buildNumber)),
    forceUpdate: Boolean(values.forceUpdate),
    minSupportedBuildNumber: minBuild,
    releaseNotes: trimToUndefined(values.releaseNotes),
    downloadUrl: trimToUndefined(values.downloadUrl),
    storageObjectId: uploaded?.storageObjectId ?? null,
    fileName: uploaded?.fileName ?? null,
    fileSize: uploaded?.fileSize ?? null,
    sha256: uploaded?.sha256 ?? null,
    publishNow: Boolean(values.publishNow),
  };
}

export function buildMobileReleaseSchema(
  labels: MobileReleaseFormLabels,
  isPublishedEdit: boolean,
): RJSFSchema {
  return {
    type: 'object',
    required: ['platform', 'versionName', 'buildNumber'],
    properties: {
      platform: {
        type: 'string',
        title: labels.platform,
        oneOf: [
          {const: 'ANDROID', title: labels.android},
          {const: 'IOS', title: labels.ios},
        ],
        default: 'ANDROID',
      },
      versionName: {
        type: 'string',
        title: labels.versionName,
        minLength: 1,
        maxLength: 64,
      },
      buildNumber: {
        type: 'integer',
        title: labels.buildNumber,
        minimum: 1,
      },
      forceUpdate: {
        type: 'boolean',
        title: labels.forceUpdate,
        default: false,
      },
      minSupportedBuildNumber: {
        type: 'integer',
        title: labels.minSupportedBuildNumber,
        minimum: 1,
      },
      downloadUrl: {
        type: 'string',
        title: labels.downloadUrl,
        maxLength: 1024,
      },
      releaseNotes: {
        type: 'string',
        title: labels.releaseNotes,
        maxLength: 4000,
      },
      ...(!isPublishedEdit
        ? {
            publishNow: {
              type: 'boolean',
              title: labels.publishNow,
              default: false,
            },
          }
        : {}),
    },
  };
}
