import type {QuerySchema} from '@simplepoint/components/DataTable';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {
  DirectoryConnectorInput,
  DirectoryConnectorType,
  DirectoryConnectorView,
  DirectorySyncDiffItem,
  DirectorySyncExecutionView,
  DirectorySyncLogView,
  DirectorySyncMode,
  DirectorySyncStatus,
} from '@/api/directorySync';

export type TranslateFn = (key: string, fallback?: string, params?: Record<string, unknown>) => string;

export const ALL_CONNECTOR_TYPES: readonly DirectoryConnectorType[] = ['WECOM', 'DINGTALK', 'FEISHU', 'LDAP'];

export const SYNC_MODES: readonly DirectorySyncMode[] = ['DRY_RUN', 'MERGE_EXTERNAL_CONTACTS'];

export interface DirectoryConnectorFormValues {
  code: string;
  name: string;
  connectorType: DirectoryConnectorType;
  endpointUrl: string;
  corpOrTenantId: string;
  appKeyOrBindDn: string;
  secret: string;
  baseDn: string;
  userFilter: string;
  deptFilter: string;
  fieldMappingJson: string;
  syncMode: DirectorySyncMode;
  enabled: boolean;
}

export function defaultConnectorForm(defaultType: DirectoryConnectorType = 'WECOM'): DirectoryConnectorFormValues {
  return {
    code: '',
    name: '',
    connectorType: defaultType,
    endpointUrl: '',
    corpOrTenantId: '',
    appKeyOrBindDn: '',
    secret: '',
    baseDn: '',
    userFilter: '',
    deptFilter: '',
    fieldMappingJson: '',
    syncMode: 'DRY_RUN',
    enabled: true,
  };
}

export function toConnectorForm(row: DirectoryConnectorView): DirectoryConnectorFormValues {
  return {
    code: row.code ?? '',
    name: row.name ?? '',
    connectorType: row.connectorType,
    endpointUrl: row.endpointUrl ?? '',
    corpOrTenantId: row.corpOrTenantId ?? '',
    appKeyOrBindDn: row.appKeyOrBindDn ?? '',
    secret: '',
    baseDn: row.baseDn ?? '',
    userFilter: row.userFilter ?? '',
    deptFilter: row.deptFilter ?? '',
    fieldMappingJson: row.fieldMappingJson ?? '',
    syncMode: row.syncMode ?? 'DRY_RUN',
    enabled: row.enabled !== false,
  };
}

export function toConnectorInput(values: DirectoryConnectorFormValues): DirectoryConnectorInput {
  const isLdap = values.connectorType === 'LDAP';
  return {
    code: values.code.trim(),
    name: values.name.trim(),
    connectorType: values.connectorType,
    endpointUrl: values.endpointUrl?.trim() || null,
    corpOrTenantId: isLdap ? null : values.corpOrTenantId?.trim() || null,
    appKeyOrBindDn: values.appKeyOrBindDn?.trim() || null,
    secret: values.secret?.trim() || null,
    baseDn: isLdap ? values.baseDn?.trim() || null : null,
    userFilter: isLdap ? values.userFilter?.trim() || null : null,
    deptFilter: isLdap ? values.deptFilter?.trim() || null : null,
    fieldMappingJson: values.fieldMappingJson?.trim() || null,
    syncMode: values.syncMode || 'DRY_RUN',
    enabled: values.enabled !== false,
  };
}

export function connectorTypeLabel(type: DirectoryConnectorType | string, t: TranslateFn): string {
  switch (type) {
    case 'WECOM':
      return t('contacts.connectors.type.WECOM', '企业微信');
    case 'DINGTALK':
      return t('contacts.connectors.type.DINGTALK', '钉钉');
    case 'FEISHU':
      return t('contacts.connectors.type.FEISHU', '飞书');
    case 'LDAP':
      return t('contacts.connectors.type.LDAP', 'LDAP / AD');
    default:
      return type;
  }
}

export function connectorTypeColor(type: DirectoryConnectorType | string): string {
  switch (type) {
    case 'WECOM':
      return 'blue';
    case 'DINGTALK':
      return 'cyan';
    case 'FEISHU':
      return 'geekblue';
    case 'LDAP':
      return 'purple';
    default:
      return 'default';
  }
}

export function syncModeLabel(mode: DirectorySyncMode | string, t: TranslateFn): string {
  switch (mode) {
    case 'MERGE_EXTERNAL_CONTACTS':
      return t('contacts.connectors.mode.MERGE_EXTERNAL_CONTACTS', '合并至企业外部联系人');
    case 'DRY_RUN':
      return t('contacts.connectors.mode.DRY_RUN', '仅演练预览 (Dry-Run)');
    default:
      return mode;
  }
}

export function syncStatusMeta(
  status: DirectorySyncStatus | string | null | undefined,
  t: TranslateFn,
): {label: string; tone: StatusTone} {
  switch (status) {
    case 'SUCCEEDED':
      return {label: t('contacts.connectors.status.SUCCEEDED', '成功'), tone: 'success'};
    case 'FAILED':
      return {label: t('contacts.connectors.status.FAILED', '失败'), tone: 'error'};
    default:
      return {label: t('contacts.connectors.status.NONE', '未执行'), tone: 'neutral'};
  }
}

export function diffActionMeta(action: string, t: TranslateFn): {label: string; tone: StatusTone} {
  switch (action.toUpperCase()) {
    case 'CREATE':
      return {label: t('contacts.connectors.diff.CREATE', '新增'), tone: 'success'};
    case 'UPDATE':
      return {label: t('contacts.connectors.diff.UPDATE', '更新'), tone: 'warning'};
    case 'SKIP':
      return {label: t('contacts.connectors.diff.SKIP', '跳过'), tone: 'neutral'};
    default:
      return {label: action, tone: 'neutral'};
  }
}

export function parseDiffPreviewJson(raw: string | null | undefined): DirectorySyncDiffItem[] {
  if (!raw?.trim()) return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter((item): item is Record<string, unknown> => Boolean(item) && typeof item === 'object')
      .map((item) => ({
        action: typeof item.action === 'string' ? item.action : 'SKIP',
        externalKey: typeof item.externalKey === 'string' ? item.externalKey : '',
        name: typeof item.name === 'string' ? item.name : '',
        department: typeof item.department === 'string' ? item.department : null,
        phone: typeof item.phone === 'string' ? item.phone : null,
        email: typeof item.email === 'string' ? item.email : null,
        changedFields: Array.isArray(item.changedFields)
          ? item.changedFields.filter((field): field is string => typeof field === 'string')
          : [],
      }));
  } catch {
    // Malformed historical JSON snapshots should not crash the log inspector.
    return [];
  }
}

export function logToExecutionView(log: DirectorySyncLogView): DirectorySyncExecutionView {
  return {
    logId: log.id,
    connectorId: log.connectorId,
    connectorType: log.connectorType,
    mode: log.mode,
    status: log.status,
    departmentsFetched: log.departmentsFetched,
    usersFetched: log.usersFetched,
    createdCount: log.createdCount,
    updatedCount: log.updatedCount,
    skippedCount: log.skippedCount,
    diffPreview: parseDiffPreviewJson(log.diffPreviewJson),
    errorMessage: log.errorMessage ?? null,
    startedAt: log.startedAt,
    finishedAt: log.finishedAt ?? null,
  };
}

export function enrichQueryEnums(
  schema: QuerySchema | undefined,
  optionMap: Record<string, ReadonlyArray<{const: string; title: string}>>,
): QuerySchema | undefined {
  if (!schema) return undefined;
  const nextProperties: QuerySchema['properties'] = {...schema.properties};
  let changed = false;
  for (const [field, options] of Object.entries(optionMap)) {
    const prop = nextProperties[field];
    if (!prop || !options.length) continue;
    nextProperties[field] = {
      ...prop,
      oneOf: options.map((opt) => ({const: opt.const, title: opt.title})),
    };
    changed = true;
  }
  return changed ? {...schema, properties: nextProperties} : schema;
}
