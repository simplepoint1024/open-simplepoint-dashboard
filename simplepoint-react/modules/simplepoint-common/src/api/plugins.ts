import {contextPath} from '@/services';
import type {
  DownloadedPackageResult,
  LowCodeManifestPreviewResponse,
  LowCodePackageBuildRequest,
  PluginValidationIssue,
} from '@simplepoint/components/PluginExtensionDesigner/types';
import {dispatchPluginsChangedEvent} from '@simplepoint/components/PluginExtensionDesigner/api';
import type {StatusPresentation} from '@simplepoint/components/StatusTag';
import {type QueryParams, request} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {scopedQueryOptions} from '@simplepoint/shared/api/queryScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {usePageActive} from '@simplepoint/shared/page/hooks';
import {normalizePage, type Page, type RawPage} from '@simplepoint/shared/types/request';
import {useQuery} from '@tanstack/react-query';

export {dispatchPluginsChangedEvent};
export type {
  DownloadedPackageResult,
  LowCodeManifestPreviewResponse,
  LowCodePackageBuildRequest,
  PluginValidationIssue,
};

/** Canonical SEPP manifest schema version. */
export const PLUGIN_SCHEMA_VERSION = 'sepp/v1';

/** Maximum allowed `.sppkg` upload size (32 MiB), aligned with server verifier. */
export const PLUGIN_MAX_PACKAGE_BYTES = 32 * 1024 * 1024;

export type PluginTier = 'NATIVE_COMPOSABLE' | 'REMOTE_SERVICE' | 'LOWCODE_PACK';

export type PlatformPluginStatus =
  'UPLOADED' | 'VERIFIED' | 'INSTALLED' | 'ENABLED' | 'DISABLED' | 'UNINSTALLED' | 'PURGED';

export type TenantActivationStatus = 'ACTIVE' | 'SUSPENDED' | 'UNINSTALLED';

export type ExtensionType =
  | 'FORM_COMPONENT'
  | 'FORM_LIFECYCLE_HOOK'
  | 'PORTAL_WIDGET'
  | 'ANALYTICS_DATASOURCE'
  | 'ANALYTICS_WIDGET'
  | 'PROVIDER_CHANNEL'
  | 'EVENT_SCHEDULE'
  | 'MCP_TOOL';

export type UninstallPolicyMode = 'ARCHIVE_AND_DEGRADE' | 'STRICT_BLOCK';

export type PluginPreflightSeverity = 'BLOCK' | 'WARN' | 'INFO';

export interface ExtensionDeclaration {
  extensionType: ExtensionType;
  extensionKey: string;
  version?: string | null;
  title?: string | null;
  description?: string | null;
  requiredAuthority?: string | null;
  remoteComponent?: string | null;
  descriptor?: Record<string, unknown>;
}

export interface PluginManifestSpec {
  schemaVersion: string;
  pluginId: string;
  version: string;
  tier: PluginTier;
  name: string;
  nameLocalization?: LocalizedText | null;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  vendor?: string | null;
  icon?: string | null;
  minPlatformVersion?: string | null;
  requiredModules: string[];
  scopes: string[];
  moduleId?: string | null;
  httpNamespace?: string | null;
  remoteEndpoint?: string | null;
  frontendRemoteName?: string | null;
  frontendRemoteEntry?: string | null;
  frontendRemoteVersion?: string | null;
  frontendMfVersion?: string | null;
  frontendRemoteIntegrity?: string | null;
  extensions: ExtensionDeclaration[];
  uninstallPolicyMode: UninstallPolicyMode;
  allowPurgeAfterDays: number;
  activeReferenceGuard: boolean;
}

export interface PluginExtensionView {
  id: string;
  pluginId: string;
  pluginName: string;
  pluginVersion: string;
  pluginTier: PluginTier;
  extensionType: ExtensionType;
  extensionKey: string;
  version: string;
  title: string;
  description?: string | null;
  requiredAuthority?: string | null;
  remoteComponent?: string | null;
  descriptor: Record<string, unknown>;
  enabled: boolean;
}

export interface PluginVersionView {
  id: string;
  pluginId: string;
  version: string;
  schemaVersion: string;
  packageFilename?: string | null;
  packageSha256?: string | null;
  packageSizeBytes?: number | null;
  checksumVerified: boolean;
  active: boolean;
  manifest?: PluginManifestSpec | null;
  bundleJson?: string | null;
  createdAt?: string | null;
  createdBy?: string | null;
}

export interface PluginCatalogView {
  id: string;
  pluginId: string;
  tier: PluginTier;
  name: string;
  nameLocalization?: LocalizedText | null;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  vendor?: string | null;
  icon?: string | null;
  currentVersion: string;
  platformStatus: PlatformPluginStatus;
  scopeOwnerTenantId?: string | null;
  builtIn: boolean;
  moduleId?: string | null;
  httpNamespace?: string | null;
  remoteEndpoint?: string | null;
  frontendRemoteName?: string | null;
  frontendRemoteEntry?: string | null;
  frontendRemoteVersion?: string | null;
  requiredModules: string[];
  scopes: string[];
  uninstallPolicyMode: UninstallPolicyMode;
  allowPurgeAfterDays: number;
  activeReferenceGuard: boolean;
  activeTenantCount: number;
  extensions: PluginExtensionView[];
  versions: PluginVersionView[];
  createdAt?: string | null;
  updatedAt?: string | null;
  createdBy?: string | null;
  updatedBy?: string | null;
}

export interface TenantPluginView {
  pluginId: string;
  tier: PluginTier;
  name: string;
  nameLocalization?: LocalizedText | null;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  vendor?: string | null;
  icon?: string | null;
  availableVersion: string;
  installedVersion?: string | null;
  platformStatus: PlatformPluginStatus;
  activationStatus?: TenantActivationStatus | null;
  availableForInstall: boolean;
  tenantOwned: boolean;
  moduleId?: string | null;
  httpNamespace?: string | null;
  frontendRemoteName?: string | null;
  frontendRemoteEntry?: string | null;
  frontendRemoteVersion?: string | null;
  uninstallPolicyMode: UninstallPolicyMode;
  activeReferenceGuard: boolean;
  configJson?: string | null;
  extensions: PluginExtensionView[];
  activatedAt?: string | null;
  suspendedAt?: string | null;
  uninstalledAt?: string | null;
  updatedBy?: string | null;
}

export interface PluginPreflightItem {
  severity: PluginPreflightSeverity;
  targetType: string;
  targetId?: string | null;
  targetName?: string | null;
  message: string;
}

export interface PluginPreflightResult {
  canUninstall: boolean;
  hasBlockers: boolean;
  items: PluginPreflightItem[];
}

export interface PluginLifecycleAuditView {
  id: string;
  pluginId: string;
  scopeType: 'PLATFORM' | 'TENANT' | string;
  tenantId?: string | null;
  action: string;
  version?: string | null;
  previousStatus?: string | null;
  targetStatus?: string | null;
  reason?: string | null;
  preflightSnapshotJson?: string | null;
  operatorId?: string | null;
  operatorName?: string | null;
  createdAt?: string | null;
}

export interface RegisterRemotePluginRequest {
  pluginId: string;
  version: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  vendor?: string | null;
  icon?: string | null;
  remoteEndpoint: string;
  httpNamespace?: string | null;
  frontendRemoteName?: string | null;
  frontendRemoteEntry?: string | null;
  frontendRemoteVersion?: string | null;
  frontendMfVersion?: string | null;
  frontendRemoteIntegrity?: string | null;
  minPlatformVersion?: string | null;
  requiredModules?: string[];
  scopes?: string[];
  extensions?: ExtensionDeclaration[];
  uninstallPolicyMode?: UninstallPolicyMode;
  allowPurgeAfterDays?: number;
  activeReferenceGuard?: boolean;
  autoEnable?: boolean;
}

export interface RegisterLowCodeExtensionRequest {
  name: string;
  nameLocalization?: LocalizedText | null;
  pluginId: string;
  version: string;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  icon?: string | null;
  extensions?: ExtensionDeclaration[];
  bundleJson?: string | null;
  autoEnable?: boolean;
}

export interface UpgradePluginRequest {
  version: string;
  summary?: string | null;
  remoteEndpoint?: string | null;
  frontendRemoteName?: string | null;
  frontendRemoteEntry?: string | null;
  frontendRemoteVersion?: string | null;
  frontendMfVersion?: string | null;
  frontendRemoteIntegrity?: string | null;
  extensions?: ExtensionDeclaration[];
  bundleJson?: string | null;
  reason?: string | null;
}

export interface PluginRemoteExposeView {
  extensionType: string;
  extensionKey: string;
  remoteComponent: string;
  routePath?: string | null;
  title?: string | null;
  config?: Record<string, unknown> | null;
}

export interface PluginRemoteManifestView {
  pluginId: string;
  pluginVersion: string;
  tier: string;
  remoteName: string;
  entryUrl: string;
  mfVersion: string;
  integrity?: string | null;
  exposes: PluginRemoteExposeView[];
}

export interface TenantPluginActionRequest {
  reason?: string | null;
  configJson?: string | null;
}

export interface PluginCapabilitiesView {
  canViewPlatform: boolean;
  canManagePlatform: boolean;
  canViewAudits: boolean;
  canViewTenant: boolean;
  canManageTenant: boolean;
  scopeType: string;
}

export interface PluginHealthResult {
  pluginId: string;
  tier: PluginTier;
  platformStatus: PlatformPluginStatus;
  healthy: boolean;
  endpoint?: string | null;
  httpStatus?: number | null;
  latencyMs: number;
  message: string;
  checkedAt?: string | null;
}

const pluginsBaseUrl = `${contextPath}/plugins`;
const platformBaseUrl = `${pluginsBaseUrl}/platform`;
const tenantBaseUrl = `${pluginsBaseUrl}/tenant`;
const extensionsBaseUrl = `${pluginsBaseUrl}/extensions`;

export const PLUGIN_CAPABILITIES_URL = `${pluginsBaseUrl}/capabilities`;
export const PLUGIN_PLATFORM_CATALOG_PAGE_URL = `${platformBaseUrl}/catalog/page`;
export const PLUGIN_PLATFORM_CATALOG_SCHEMA_URL = `${platformBaseUrl}/catalog/schema`;
export const PLUGIN_PLATFORM_AUDITS_PAGE_URL = `${platformBaseUrl}/audits/page`;
export const PLUGIN_PLATFORM_AUDITS_SCHEMA_URL = `${platformBaseUrl}/audits/schema`;
export const PLUGIN_TENANT_CATALOG_PAGE_URL = `${tenantBaseUrl}/catalog/page`;
export const PLUGIN_TENANT_CATALOG_SCHEMA_URL = `${tenantBaseUrl}/catalog/schema`;

export const pluginEndpoints = {
  capabilities: PLUGIN_CAPABILITIES_URL,
  platformCatalogPage: PLUGIN_PLATFORM_CATALOG_PAGE_URL,
  platformCatalogSchema: PLUGIN_PLATFORM_CATALOG_SCHEMA_URL,
  platformAuditsPage: PLUGIN_PLATFORM_AUDITS_PAGE_URL,
  platformAuditsSchema: PLUGIN_PLATFORM_AUDITS_SCHEMA_URL,
  tenantCatalogPage: PLUGIN_TENANT_CATALOG_PAGE_URL,
  tenantCatalogSchema: PLUGIN_TENANT_CATALOG_SCHEMA_URL,
} as const;

export function fetchPluginCapabilities(signal?: AbortSignal): Promise<PluginCapabilitiesView> {
  return get<PluginCapabilitiesView>(PLUGIN_CAPABILITIES_URL, undefined, {
    signal,
    notifyOnError: false,
  });
}

export function usePluginCapabilities(enabled = true) {
  const scope = useQueryScope();
  const active = usePageActive();
  return useQuery<PluginCapabilitiesView, Error, PluginCapabilitiesView, readonly unknown[]>({
    ...scopedQueryOptions<PluginCapabilitiesView>(scope, ['plugins', 'capabilities'], ({signal}) =>
      fetchPluginCapabilities(signal),
    ),
    enabled: active && enabled,
    staleTime: 30_000,
    retry: false,
  });
}

export const pluginsApi = {
  // ---- Capabilities (/common/plugins/capabilities) ----

  getCapabilities: (signal?: AbortSignal) => fetchPluginCapabilities(signal),

  // ---- Platform Governance (/common/plugins/platform/*) ----

  queryPlatformCatalogPage: async (params?: QueryParams, signal?: AbortSignal): Promise<Page<PluginCatalogView>> =>
    normalizePage(
      await get<RawPage<PluginCatalogView>>(PLUGIN_PLATFORM_CATALOG_PAGE_URL, params, {
        signal,
        notifyOnError: false,
      }),
    ),

  queryPlatformAuditsPage: async (
    params?: QueryParams,
    signal?: AbortSignal,
  ): Promise<Page<PluginLifecycleAuditView>> =>
    normalizePage(
      await get<RawPage<PluginLifecycleAuditView>>(PLUGIN_PLATFORM_AUDITS_PAGE_URL, params, {
        signal,
        notifyOnError: false,
      }),
    ),

  listPlatformCatalog: (
    params?: {tier?: PluginTier; status?: PlatformPluginStatus; keyword?: string},
    signal?: AbortSignal,
  ) =>
    get<PluginCatalogView[]>(`${platformBaseUrl}/catalog`, params, {
      signal,
      notifyOnError: false,
    }),

  getPlatformCatalogDetail: (pluginId: string, signal?: AbortSignal) =>
    get<PluginCatalogView>(`${platformBaseUrl}/catalog/${encodeURIComponent(pluginId)}`, undefined, {
      signal,
      notifyOnError: false,
    }),

  uploadPluginPackage: (file: File, signal?: AbortSignal) => {
    const body = new FormData();
    body.append('file', file);
    return request<PluginCatalogView>(`${platformBaseUrl}/packages/upload`, {
      method: 'POST',
      body,
      signal,
      notifyOnError: false,
    });
  },

  registerRemotePlugin: (payload: RegisterRemotePluginRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/remote`, payload, {
      signal,
      notifyOnError: false,
    }),

  registerPlatformLowCodeExtension: (payload: RegisterLowCodeExtensionRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/lowcode`, payload, {
      signal,
      notifyOnError: false,
    }),

  upgradePlatformPlugin: (pluginId: string, payload: UpgradePluginRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/upgrade`, payload, {
      signal,
      notifyOnError: false,
    }),

  enablePlatformPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/enable`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  disablePlatformPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/disable`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  preflightUninstallPlatformPlugin: (pluginId: string, signal?: AbortSignal) =>
    get<PluginPreflightResult>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/uninstall-preflight`, undefined, {
      signal,
      notifyOnError: false,
    }),

  uninstallPlatformPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<PluginCatalogView>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/uninstall`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  checkPluginHealth: (pluginId: string, signal?: AbortSignal) =>
    get<PluginHealthResult>(`${platformBaseUrl}/${encodeURIComponent(pluginId)}/health`, undefined, {
      signal,
      notifyOnError: false,
    }),

  listPluginAudits: (params?: {pluginId?: string; tenantId?: string}, signal?: AbortSignal) =>
    get<PluginLifecycleAuditView[]>(`${platformBaseUrl}/audits`, params, {
      signal,
      notifyOnError: false,
    }),

  syncBuiltInPlugins: (signal?: AbortSignal) =>
    post<PluginCatalogView[]>(
      `${platformBaseUrl}/sync-builtin`,
      {},
      {
        signal,
        notifyOnError: false,
      },
    ),

  // ---- Tenant Plugin Center (/common/plugins/tenant/*) ----

  queryTenantCatalogPage: async (params?: QueryParams, signal?: AbortSignal): Promise<Page<TenantPluginView>> =>
    normalizePage(
      await get<RawPage<TenantPluginView>>(PLUGIN_TENANT_CATALOG_PAGE_URL, params, {
        signal,
        notifyOnError: false,
      }),
    ),

  listTenantPlugins: (signal?: AbortSignal) =>
    get<TenantPluginView[]>(`${tenantBaseUrl}/catalog`, undefined, {
      signal,
      notifyOnError: false,
    }),

  installTenantPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<TenantPluginView>(`${tenantBaseUrl}/${encodeURIComponent(pluginId)}/install`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  suspendTenantPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<TenantPluginView>(`${tenantBaseUrl}/${encodeURIComponent(pluginId)}/suspend`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  resumeTenantPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<TenantPluginView>(`${tenantBaseUrl}/${encodeURIComponent(pluginId)}/resume`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  preflightUninstallTenantPlugin: (pluginId: string, signal?: AbortSignal) =>
    get<PluginPreflightResult>(`${tenantBaseUrl}/${encodeURIComponent(pluginId)}/uninstall-preflight`, undefined, {
      signal,
      notifyOnError: false,
    }),

  uninstallTenantPlugin: (pluginId: string, payload?: TenantPluginActionRequest, signal?: AbortSignal) =>
    post<TenantPluginView>(`${tenantBaseUrl}/${encodeURIComponent(pluginId)}/uninstall`, payload ?? {}, {
      signal,
      notifyOnError: false,
    }),

  registerTenantLowCodeExtension: (payload: RegisterLowCodeExtensionRequest, signal?: AbortSignal) =>
    post<TenantPluginView>(`${tenantBaseUrl}/lowcode`, payload, {
      signal,
      notifyOnError: false,
    }),

  // ---- Extension Runtime Discovery (/common/plugins/extensions/*) ----

  listActiveExtensions: (type?: ExtensionType, signal?: AbortSignal) =>
    get<PluginExtensionView[]>(`${extensionsBaseUrl}/active`, type ? {type} : undefined, {
      signal,
      notifyOnError: false,
    }),

  listActivePluginIds: (signal?: AbortSignal) =>
    get<string[]>(`${extensionsBaseUrl}/active-ids`, undefined, {
      signal,
      notifyOnError: false,
    }),

  listActiveFrontendRemotes: (signal?: AbortSignal) =>
    get<PluginRemoteManifestView[]>(`${extensionsBaseUrl}/remotes`, undefined, {
      signal,
      notifyOnError: false,
    }),
};

// ---- Shared Domain Metadata & Presentation Helpers ----

export interface PluginTierMeta {
  label: string;
  badge: string;
  color: string;
  fallbackIcon: string;
  description: string;
}

export const PLUGIN_TIER_META: Record<PluginTier, PluginTierMeta> = {
  NATIVE_COMPOSABLE: {
    label: '原生编排',
    badge: 'Tier 1',
    color: 'blue',
    fallbackIcon: 'ClusterOutlined',
    description: '高一致性 @PlatformModule 原生业务域模块',
  },
  REMOTE_SERVICE: {
    label: '远程热插拔',
    badge: 'Tier 2',
    color: 'purple',
    fallbackIcon: 'ApiOutlined',
    description: '独立进程 SEP v1 远程扩展服务',
  },
  LOWCODE_PACK: {
    label: '低代码扩展',
    badge: 'Tier 3',
    color: 'cyan',
    fallbackIcon: 'CodeOutlined',
    description: '声明式零代码扩展配置包',
  },
};

export function getPluginTierMeta(tier?: string | null): PluginTierMeta {
  if (tier && tier in PLUGIN_TIER_META) {
    return PLUGIN_TIER_META[tier as PluginTier];
  }
  return {
    label: tier || '未知层级',
    badge: 'Tier ?',
    color: 'default',
    fallbackIcon: 'AppstoreOutlined',
    description: '',
  };
}

export function getPlatformStatusPresentation(status?: string | null): StatusPresentation {
  switch (status) {
    case 'ENABLED':
      return {label: '已启用', tone: 'success'};
    case 'INSTALLED':
      return {label: '已安装', tone: 'processing'};
    case 'VERIFIED':
      return {label: '已校验', tone: 'processing'};
    case 'UPLOADED':
      return {label: '已上传', tone: 'processing'};
    case 'DISABLED':
      return {label: '已停用', tone: 'warning'};
    case 'UNINSTALLED':
      return {label: '已卸载', tone: 'neutral'};
    case 'PURGED':
      return {label: '已清理', tone: 'neutral'};
    default:
      return {label: status || '未知状态', tone: 'neutral'};
  }
}

export function getTenantStatusPresentation(status?: TenantActivationStatus | null): StatusPresentation {
  switch (status) {
    case 'ACTIVE':
      return {label: '已启用', tone: 'success'};
    case 'SUSPENDED':
      return {label: '已停用', tone: 'warning'};
    case 'UNINSTALLED':
      return {label: '未安装', tone: 'neutral'};
    default:
      return {label: '未安装', tone: 'neutral'};
  }
}

export interface ExtensionTypeMeta {
  label: string;
  shortLabel: string;
  color: string;
}

export const EXTENSION_TYPE_META: Record<ExtensionType, ExtensionTypeMeta> = {
  FORM_COMPONENT: {label: '表单组件', shortLabel: '表单组件', color: 'geekblue'},
  FORM_LIFECYCLE_HOOK: {label: '表单生命周期钩子', shortLabel: '流程钩子', color: 'volcano'},
  PORTAL_WIDGET: {label: '门户卡片', shortLabel: '门户卡片', color: 'green'},
  ANALYTICS_DATASOURCE: {label: '驾驶舱指标', shortLabel: '驾驶舱指标', color: 'gold'},
  ANALYTICS_WIDGET: {label: '驾驶舱图表', shortLabel: '驾驶舱图表', color: 'orange'},
  PROVIDER_CHANNEL: {label: '能力通道', shortLabel: '连接通道', color: 'purple'},
  EVENT_SCHEDULE: {label: '事件与定时任务', shortLabel: '事件任务', color: 'magenta'},
  MCP_TOOL: {label: 'AI 工具', shortLabel: 'AI 工具', color: 'cyan'},
};

export function getExtensionTypeMeta(type?: string | null): ExtensionTypeMeta {
  if (type && type in EXTENSION_TYPE_META) {
    return EXTENSION_TYPE_META[type as ExtensionType];
  }
  return {label: type || '扩展点', shortLabel: type || '扩展点', color: 'default'};
}

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  SYNC_BUILTIN: '同步内置插件',
  UPLOAD_PACKAGE: '上传插件包',
  REGISTER_REMOTE: '注册远程插件',
  REGISTER_LOWCODE: '创建低代码扩展包',
  UPGRADE: '版本升级',
  ENABLE: '平台启用',
  DISABLE: '平台停用',
  UNINSTALL_PLATFORM: '平台软卸载',
  INSTALL_TENANT: '租户安装启用',
  SUSPEND_TENANT: '租户停用',
  RESUME_TENANT: '租户恢复启用',
  UNINSTALL_TENANT: '租户安全卸载',
};

export function formatAuditAction(action?: string | null): string {
  if (!action) return '—';
  return AUDIT_ACTION_LABELS[action] ?? action;
}

export function formatByteSize(bytes?: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KiB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MiB`;
}

export function resolvePluginText(
  localized: LocalizedText | null | undefined,
  fallback: string | null | undefined,
  locale: string,
): string {
  return resolveLocalizedText(localized, locale, undefined, 'TENANT', fallback ?? '').text;
}

export const LOWCODE_BUNDLE_TEMPLATES: Partial<Record<ExtensionType, string>> = {
  FORM_COMPONENT: JSON.stringify(
    {
      kind: 'COMPOSITE_FORM_COMPONENT',
      storageMode: 'JSON',
      fields: [
        {key: 'code', label: '业务编号', type: 'string', required: true},
        {key: 'amount', label: '金额', type: 'decimal', precision: 2},
      ],
      fallbackDisplaySpec: '{{code}} · ¥{{amount}}',
    },
    null,
    2,
  ),
  PROVIDER_CHANNEL: JSON.stringify(
    {
      kind: 'CONNECTOR_ACTION',
      protocol: 'HTTP_WEBHOOK',
      method: 'POST',
      timeoutMs: 5000,
      inputMappings: {orderId: '{{record.id}}'},
    },
    null,
    2,
  ),
  PORTAL_WIDGET: JSON.stringify(
    {
      kind: 'PORTAL_CARD_TEMPLATE',
      layout: 'KPI_LIST',
      title: '业务快捷概览',
      refreshSeconds: 60,
      metrics: [{key: 'pendingCount', label: '待处理单据'}],
    },
    null,
    2,
  ),
  ANALYTICS_DATASOURCE: JSON.stringify(
    {
      kind: 'COCKPIT_METRIC_TEMPLATE',
      supportedCharts: ['KPI', 'TREND', 'BREAKDOWN'],
      dimensions: ['month', 'department'],
      measures: [{key: 'totalAmount', label: '汇总金额', aggregation: 'SUM'}],
    },
    null,
    2,
  ),
  ANALYTICS_WIDGET: JSON.stringify(
    {
      kind: 'COCKPIT_WIDGET_TEMPLATE',
      chartType: 'TREND',
      showLegend: true,
    },
    null,
    2,
  ),
  FORM_LIFECYCLE_HOOK: JSON.stringify(
    {
      kind: 'FORM_HOOK_DECLARATION',
      hookMode: 'ASYNC_ACTION',
      trigger: 'APPROVED',
    },
    null,
    2,
  ),
  EVENT_SCHEDULE: JSON.stringify(
    {
      kind: 'SCHEDULE_DECLARATION',
      cron: '0 0 9 * * ?',
      idempotent: true,
    },
    null,
    2,
  ),
  MCP_TOOL: JSON.stringify(
    {
      kind: 'MCP_TOOL_DECLARATION',
      readOnly: true,
      parametersSchema: {type: 'object', properties: {}},
    },
    null,
    2,
  ),
};

export function getLowCodeBundleTemplate(type: ExtensionType): string {
  return LOWCODE_BUNDLE_TEMPLATES[type] ?? JSON.stringify({kind: type}, null, 2);
}

export const PLUGIN_ID_REGEX = /^[a-zA-Z0-9][a-zA-Z0-9._-]{1,126}$/;
export const PLUGIN_VERSION_REGEX = /^[0-9A-Za-z][0-9A-Za-z._+-]{0,62}$/;
