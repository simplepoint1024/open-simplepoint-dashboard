import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {
  ContactFavoriteItem,
  ContactMemberDetail,
  ContactProfileUpdateCommand,
  ContactsCapabilities,
  ExternalContactInput,
  ExternalContactScope,
  FavoriteTargetType,
  FieldVisibility,
  OrgPathItem,
} from '@/api/contacts';

export const ALL_ORG_KEY = '__ALL__';

export type ContactsTabKey = 'organization' | 'external' | 'favorites';

export function extractErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof Error && err.message) {
    return err.message;
  }
  if (typeof err === 'object' && err !== null && 'message' in err) {
    const message = (err as {message?: unknown}).message;
    if (typeof message === 'string' && message.trim().length > 0) {
      return message;
    }
  }
  return fallback;
}

export function attachOrgTreeChildren<T extends {key: string; children?: T[]}>(
  list: ReadonlyArray<T>,
  targetKey: string,
  children: T[],
): T[] {
  return list.map(item => {
    if (item.key === targetKey) {
      return {...item, children};
    }
    if (item.children) {
      return {...item, children: attachOrgTreeChildren(item.children, targetKey, children)};
    }
    return item;
  });
}

export function resolveSelectedOrgId(keys: ReadonlyArray<string | number>): string | undefined {
  const first = keys[0];
  if (first == null || first === '') {
    return undefined;
  }
  const normalized = String(first);
  return normalized === ALL_ORG_KEY ? undefined : normalized;
}

export function resolveDefaultContactsTab(
  capabilities: Pick<ContactsCapabilities, 'organizationDirectoryEnabled'>,
): 'organization' | 'external' {
  return capabilities.organizationDirectoryEnabled ? 'organization' : 'external';
}

export function normalizeSearchKeyword(keyword?: string | null): string | undefined {
  const trimmed = keyword?.trim();
  return trimmed ? trimmed : undefined;
}

export function formatAvatarInitial(name?: string | null): string {
  const trimmed = name?.trim();
  return trimmed ? trimmed.slice(0, 1).toUpperCase() : '';
}

export function formatCompanyDepartment(
  company?: string | null,
  department?: string | null,
): string {
  const parts = [company?.trim(), department?.trim()].filter(Boolean);
  return parts.length > 0 ? parts.join(' · ') : '-';
}

export function formatOrgBreadcrumbPath(
  orgPath: ReadonlyArray<Pick<OrgPathItem, 'name'>>,
  fallbackOrgName?: string | null,
): string {
  if (orgPath.length > 0) {
    return orgPath.map(item => item.name).join(' / ');
  }
  return fallbackOrgName || '-';
}

export function visibilityTone(visibility: FieldVisibility): 'success' | 'warning' | 'neutral' {
  if (visibility === 'VISIBLE') return 'success';
  if (visibility === 'MASKED') return 'warning';
  return 'neutral';
}

export interface PrivacyFieldDisplay {
  text: string;
  masked: boolean;
  hidden: boolean;
}

export function resolvePrivacyFieldDisplay(options: {
  value?: string | null;
  visibility: FieldVisibility;
  hiddenText: string;
  formatValue?: (raw: string) => string;
  emptyText?: string;
}): PrivacyFieldDisplay {
  const {value, visibility, hiddenText, formatValue, emptyText = '-'} = options;
  const text = value
    ? formatValue
      ? formatValue(value)
      : value
    : visibility === 'HIDDEN'
      ? hiddenText
      : emptyText;
  return {
    text,
    masked: visibility === 'MASKED',
    hidden: visibility === 'HIDDEN',
  };
}

export function buildFavoriteRowKey(
  item: Pick<ContactFavoriteItem, 'targetType' | 'targetId'>,
): string {
  return `${item.targetType}:${item.targetId}`;
}

export function buildExportFilename(
  format: 'csv' | 'vcard',
  exportScope: 'organization' | 'external',
): string {
  const ext = format === 'vcard' ? 'vcf' : 'csv';
  return `contacts-${exportScope}.${ext}`;
}

export function patchMemberDetailFavorite(
  detail: ContactMemberDetail | null,
  targetType: FavoriteTargetType,
  targetId: string,
  currentlyFavorite: boolean,
): ContactMemberDetail | null {
  if (detail && targetType === 'MEMBER' && detail.userId === targetId) {
    return {...detail, favorite: !currentlyFavorite};
  }
  return detail;
}

function readNullableString(value: unknown): string | null {
  if (typeof value === 'string') {
    return value;
  }
  return null;
}

export function normalizeFieldVisibility(value: unknown): FieldVisibility | undefined {
  if (value === 'VISIBLE' || value === 'MASKED' || value === 'HIDDEN') {
    return value;
  }
  return undefined;
}

export function normalizeExternalScope(value: unknown): ExternalContactScope {
  return value === 'SHARED' ? 'SHARED' : 'PERSONAL';
}

export function buildMyProfileUpdateCommand(
  raw: Record<string, unknown>,
): ContactProfileUpdateCommand {
  return {
    jobTitle: readNullableString(raw.jobTitle),
    employeeNo: readNullableString(raw.employeeNo),
    workPhone: readNullableString(raw.workPhone),
    workEmail: readNullableString(raw.workEmail),
    workLocation: readNullableString(raw.workLocation),
    phoneVisibility: normalizeFieldVisibility(raw.phoneVisibility) ?? 'VISIBLE',
    emailVisibility: normalizeFieldVisibility(raw.emailVisibility) ?? 'VISIBLE',
  };
}

export function buildMemberProfileUpdateCommand(
  raw: Record<string, unknown>,
): ContactProfileUpdateCommand {
  return {
    jobTitle: readNullableString(raw.jobTitle),
    employeeNo: readNullableString(raw.employeeNo),
    workPhone: readNullableString(raw.workPhone),
    workEmail: readNullableString(raw.workEmail),
    workLocation: readNullableString(raw.workLocation),
    phoneVisibility: normalizeFieldVisibility(raw.phoneVisibility),
    emailVisibility: normalizeFieldVisibility(raw.emailVisibility),
  };
}

export function buildExternalContactInput(raw: Record<string, unknown>): ExternalContactInput {
  return {
    scopeType: normalizeExternalScope(raw.scopeType),
    name: typeof raw.name === 'string' ? raw.name.trim() : '',
    company: readNullableString(raw.company),
    department: readNullableString(raw.department),
    jobTitle: readNullableString(raw.jobTitle),
    phone: readNullableString(raw.phone),
    email: readNullableString(raw.email),
    groupName: readNullableString(raw.groupName),
    address: readNullableString(raw.address),
    remark: readNullableString(raw.remark),
  };
}

export function hasVisibilityUpdate(payload: ContactProfileUpdateCommand): boolean {
  return Boolean(payload.phoneVisibility || payload.emailVisibility);
}

export function enrichExternalContactsTableSchema(
  schema: TableSchema,
  labels: {personal: string; shared: string; hideScopeColumn?: boolean},
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.scopeType) {
    delete next.properties.scopeType.enum;
    next.properties.scopeType.oneOf = [
      {const: 'PERSONAL', title: labels.personal},
      {const: 'SHARED', title: labels.shared},
    ];
    if (labels.hideScopeColumn) {
      const existingUi =
        next.properties.scopeType['x-ui'] && typeof next.properties.scopeType['x-ui'] === 'object'
          ? (next.properties.scopeType['x-ui'] as Record<string, unknown>)
          : {};
      next.properties.scopeType['x-ui'] = {...existingUi, 'x-list-visible': 'false'};
    }
  }
  return next;
}

export function enrichFavoriteContactsTableSchema(
  schema: TableSchema,
  labels: {member: string; external: string},
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.targetType) {
    delete next.properties.targetType.enum;
    next.properties.targetType.oneOf = [
      {const: 'MEMBER', title: labels.member},
      {const: 'EXTERNAL', title: labels.external},
    ];
  }
  if (next.properties?.id) {
    const existingUi =
      next.properties.id['x-ui'] && typeof next.properties.id['x-ui'] === 'object'
        ? (next.properties.id['x-ui'] as Record<string, unknown>)
        : {};
    next.properties.id['x-ui'] = {...existingUi, 'x-list-visible': 'false'};
  }
  return next;
}
