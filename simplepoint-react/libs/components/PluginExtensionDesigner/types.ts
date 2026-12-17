import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';

export type DesignerScope = 'tenant' | 'platform';

export type UninstallPolicyMode = 'ARCHIVE_AND_DEGRADE' | 'STRICT_BLOCK';

export type DesignerExtensionKind = 'FORM_COMPONENT' | 'PORTAL_WIDGET' | 'ANALYTICS_DATASOURCE' | 'PROVIDER_CHANNEL';

export type FormSubFieldType = 'STRING' | 'DECIMAL' | 'INTEGER' | 'DATE' | 'CHOICE' | 'ATTACHMENT';

export interface FormSubFieldConfig {
  id: string;
  key: string;
  label: string;
  labelEn?: string;
  fieldType: FormSubFieldType;
  required?: boolean;
  defaultValue?: string;
  autoFillTarget?: string;
  choices?: string[];
}

export interface FormComponentConfig {
  subFields: FormSubFieldConfig[];
  fallbackDisplayTemplate: string;
  layoutColumns: 1 | 2;
}

export type PortalWidgetStyle = 'KPI' | 'QUICK_LINKS' | 'METRIC_LIST';
export type PortalWidgetSize = '1x1' | '2x1' | '2x2';

export interface PortalWidgetItemConfig {
  id: string;
  label: string;
  value: string;
  route?: string;
}

export interface PortalWidgetConfig {
  widgetStyle: PortalWidgetStyle;
  defaultSize: PortalWidgetSize;
  accentColor: string;
  dataEndpoint: string;
  actionRoute: string;
  summaryText: string;
  items: PortalWidgetItemConfig[];
}

export type AnalyticsChartType = 'KPI' | 'BAR' | 'LINE' | 'DONUT';
export type AnalyticsMetricFormat = 'NUMBER' | 'CURRENCY' | 'PERCENT';

export interface AnalyticsMetricConfig {
  id: string;
  key: string;
  label: string;
  unit?: string;
  format?: AnalyticsMetricFormat;
}

export interface AnalyticsDataSourceConfig {
  chartType: AnalyticsChartType;
  dataEndpoint: string;
  metrics: AnalyticsMetricConfig[];
  dimensions: string[];
  drillRoute: string;
}

export type ProviderChannelCategory = 'OCR' | 'VERIFICATION' | 'WEBHOOK' | 'NOTIFICATION';
export type ProviderHttpMethod = 'POST' | 'GET' | 'PUT';
export type ProviderAuthType = 'NONE' | 'BEARER' | 'API_KEY_HEADER' | 'HMAC_SHA256';

export interface ProviderFieldMapping {
  id: string;
  targetField: string;
  jsonPath: string;
}

export interface ProviderChannelConfig {
  category: ProviderChannelCategory;
  httpMethod: ProviderHttpMethod;
  pathTemplate: string;
  authType: ProviderAuthType;
  timeoutMs: number;
  fieldMappings: ProviderFieldMapping[];
}

export interface DesignerExtensionBase {
  id: string;
  extensionKey: string;
  version: string;
  title: string;
  titleEn?: string;
  description?: string;
  requiredAuthority?: string;
}

export type DesignerExtensionItem =
  | (DesignerExtensionBase & {
      extensionType: 'FORM_COMPONENT';
      config: FormComponentConfig;
    })
  | (DesignerExtensionBase & {
      extensionType: 'PORTAL_WIDGET';
      config: PortalWidgetConfig;
    })
  | (DesignerExtensionBase & {
      extensionType: 'ANALYTICS_DATASOURCE';
      config: AnalyticsDataSourceConfig;
    })
  | (DesignerExtensionBase & {
      extensionType: 'PROVIDER_CHANNEL';
      config: ProviderChannelConfig;
    });

export interface PackDraft {
  pluginId: string;
  version: string;
  name: string;
  nameEn: string;
  description: string;
  descriptionEn: string;
  publisher: string;
  icon: string;
  minPlatformVersion: string;
  uninstallDefaultMode: UninstallPolicyMode;
  extensions: DesignerExtensionItem[];
}

export interface LowCodeExtensionDeclaration {
  extensionType: DesignerExtensionKind;
  extensionKey: string;
  version?: string | null;
  title?: string | null;
  description?: string | null;
  requiredAuthority?: string | null;
  remoteComponent?: string | null;
  descriptor: Record<string, unknown>;
}

/** Matches backend {@code PluginRegistryModels.LowCodePackageBuildRequest}. */
export interface LowCodePackageBuildRequest {
  pluginId: string;
  version: string;
  name: string;
  nameLocalization?: Record<string, string> | null;
  description?: string | null;
  descriptionLocalization?: Record<string, string> | null;
  publisher?: string | null;
  icon?: string | null;
  minPlatformVersion?: string | null;
  uninstallDefaultMode?: UninstallPolicyMode | null;
  extensions: LowCodeExtensionDeclaration[];
  templatesBundle?: Record<string, unknown> | null;
}

/** Matches backend {@code PluginRegistryModels.RegisterLowCodeExtensionRequest}. */
export interface RegisterLowCodePublishPayload {
  name: string;
  nameLocalization?: LocalizedText | null;
  pluginId: string;
  version: string;
  summary?: string | null;
  summaryLocalization?: LocalizedText | null;
  icon?: string | null;
  extensions: LowCodeExtensionDeclaration[];
  bundleJson?: string | null;
  autoEnable?: boolean;
}

/** Matches backend {@code PluginRegistryModels.PluginValidationIssue}. */
export interface PluginValidationIssue {
  severity: 'ERROR' | 'WARNING';
  code: string;
  field: string;
  message: string;
}

/** Matches backend {@code PluginRegistryModels.LowCodeManifestPreviewResponse}. */
export interface LowCodeManifestPreviewResponse {
  valid: boolean;
  canonicalManifestJson: string;
  templatesBundleJson?: string | null;
  fileChecksums: Record<string, string>;
  issues: PluginValidationIssue[];
}

export interface DownloadedPackageResult {
  filename: string;
  sha256: string | null;
  sizeBytes: number;
}

export type PaletteTemplateId =
  'form-composite' | 'portal-kpi' | 'portal-quick-links' | 'analytics-datasource' | 'provider-channel';

export interface PaletteTemplateDescriptor {
  id: PaletteTemplateId;
  extensionType: DesignerExtensionKind;
  title: string;
  subtitle: string;
  icon: string;
  color: string;
  badge: string;
}

export const PALETTE_TEMPLATES: ReadonlyArray<PaletteTemplateDescriptor> = [
  {
    id: 'form-composite',
    extensionType: 'FORM_COMPONENT',
    title: '复合表单组件',
    subtitle: '可视化编排多子字段组合与卸载只读降级模板',
    icon: 'FormOutlined',
    color: 'geekblue',
    badge: 'EP-01',
  },
  {
    id: 'portal-kpi',
    extensionType: 'PORTAL_WIDGET',
    title: '门户 KPI 卡片',
    subtitle: '关键业务指标数字卡片，支持 1x1 / 2x1 / 2x2',
    icon: 'DashboardOutlined',
    color: 'green',
    badge: 'EP-03',
  },
  {
    id: 'portal-quick-links',
    extensionType: 'PORTAL_WIDGET',
    title: '门户快捷入口卡片',
    subtitle: '工作台高频功能直达入口与路由导航卡片',
    icon: 'LayoutOutlined',
    color: 'cyan',
    badge: 'EP-03',
  },
  {
    id: 'analytics-datasource',
    extensionType: 'ANALYTICS_DATASOURCE',
    title: '驾驶舱指标数据源',
    subtitle: '经营分析图表数据源，配置度量、维度与下钻路由',
    icon: 'PieChartOutlined',
    color: 'gold',
    badge: 'EP-04',
  },
  {
    id: 'provider-channel',
    extensionType: 'PROVIDER_CHANNEL',
    title: 'Webhook / OCR 连接器通道',
    subtitle: '声明式外部能力通道，配置鉴权与 JSONPath 字段映射',
    icon: 'ApiOutlined',
    color: 'purple',
    badge: 'EP-05',
  },
];

export const EXTENSION_KIND_META: Record<
  DesignerExtensionKind,
  {label: string; shortLabel: string; color: string; icon: string}
> = {
  FORM_COMPONENT: {
    label: '复合表单组件',
    shortLabel: '表单组件',
    color: 'geekblue',
    icon: 'FormOutlined',
  },
  PORTAL_WIDGET: {
    label: '门户卡片',
    shortLabel: '门户卡片',
    color: 'green',
    icon: 'LayoutOutlined',
  },
  ANALYTICS_DATASOURCE: {
    label: '驾驶舱数据源',
    shortLabel: '驾驶舱指标',
    color: 'gold',
    icon: 'PieChartOutlined',
  },
  PROVIDER_CHANNEL: {
    label: '能力连接通道',
    shortLabel: '连接通道',
    color: 'purple',
    icon: 'ApiOutlined',
  },
};

const PORTAL_SIZE_TO_SPAN: Record<PortalWidgetSize, number> = {
  '1x1': 8,
  '2x1': 12,
  '2x2': 16,
};

let idCounter = 1;

export function nextDesignerId(prefix: string): string {
  idCounter += 1;
  return `${prefix}-${Date.now().toString(36)}-${idCounter}`;
}

export function createExtensionFromTemplate(templateId: PaletteTemplateId, sequence = 1): DesignerExtensionItem {
  const suffix = sequence > 1 ? `_${sequence}` : '';
  switch (templateId) {
    case 'form-composite':
      return {
        id: nextDesignerId('ext'),
        extensionType: 'FORM_COMPONENT',
        extensionKey: `field.travel_expense${suffix}@1`,
        version: '1.0.0',
        title: sequence > 1 ? `复合费用明细 ${sequence}` : '复合费用明细',
        titleEn: sequence > 1 ? `Composite Expense ${sequence}` : 'Composite Expense',
        description: '组合填写事由、金额与费用类别，支持卸载后只读摘要展示',
        config: {
          layoutColumns: 2,
          fallbackDisplayTemplate: '{{title}} · ¥{{amount}}',
          subFields: [
            {
              id: nextDesignerId('sf'),
              key: 'title',
              label: '费用事由',
              labelEn: 'Title',
              fieldType: 'STRING',
              required: true,
              defaultValue: '',
            },
            {
              id: nextDesignerId('sf'),
              key: 'amount',
              label: '含税金额',
              labelEn: 'Amount',
              fieldType: 'DECIMAL',
              required: true,
              defaultValue: '0.00',
              autoFillTarget: 'totalAmount',
            },
            {
              id: nextDesignerId('sf'),
              key: 'category',
              label: '费用类别',
              labelEn: 'Category',
              fieldType: 'CHOICE',
              required: false,
              choices: ['差旅交通', '酒店住宿', '餐饮招待'],
            },
          ],
        },
      };

    case 'portal-kpi':
      return {
        id: nextDesignerId('ext'),
        extensionType: 'PORTAL_WIDGET',
        extensionKey: `portal.kpi_overview${suffix}@1`,
        version: '1.0.0',
        title: sequence > 1 ? `关键指标卡片 ${sequence}` : '关键指标卡片',
        titleEn: sequence > 1 ? `KPI Overview ${sequence}` : 'KPI Overview',
        description: '展示工作空间核心 KPI 指标概览',
        config: {
          widgetStyle: 'KPI',
          defaultSize: '1x1',
          accentColor: '#1677ff',
          dataEndpoint: '/common/plugins/extensions/active',
          actionRoute: '/common/plugins/center',
          summaryText: '实时汇总当前工作空间业务处理进度',
          items: [
            {id: nextDesignerId('pi'), label: '待审批单据', value: '12', route: '/workflow/tasks'},
            {id: nextDesignerId('pi'), label: '本月已办结', value: '148', route: '/workflow/history'},
          ],
        },
      };

    case 'portal-quick-links':
      return {
        id: nextDesignerId('ext'),
        extensionType: 'PORTAL_WIDGET',
        extensionKey: `portal.quick_links${suffix}@1`,
        version: '1.0.0',
        title: sequence > 1 ? `快捷入口卡片 ${sequence}` : '快捷入口卡片',
        titleEn: sequence > 1 ? `Quick Shortcuts ${sequence}` : 'Quick Shortcuts',
        description: '聚合团队高频业务入口与审批通道',
        config: {
          widgetStyle: 'QUICK_LINKS',
          defaultSize: '2x1',
          accentColor: '#13c2c2',
          dataEndpoint: '',
          actionRoute: '/app/workbench',
          summaryText: '一键进入常用业务表单与报表',
          items: [
            {id: nextDesignerId('pi'), label: '发起费用报销', value: '高频', route: '/app/expense'},
            {id: nextDesignerId('pi'), label: '合同审批台', value: '直达', route: '/app/contracts'},
            {id: nextDesignerId('pi'), label: '插件扩展中心', value: '配置', route: '/common/plugins/center'},
          ],
        },
      };

    case 'analytics-datasource':
      return {
        id: nextDesignerId('ext'),
        extensionType: 'ANALYTICS_DATASOURCE',
        extensionKey: `analytics.biz_metrics${suffix}@1`,
        version: '1.0.0',
        title: sequence > 1 ? `业务经营指标源 ${sequence}` : '业务经营指标源',
        titleEn: sequence > 1 ? `Business Metrics ${sequence}` : 'Business Metrics',
        description: '面向经营驾驶舱输出可下钻的统计指标与维度切片',
        config: {
          chartType: 'BAR',
          dataEndpoint: '/app/analytics/query',
          drillRoute: '/app/workbench',
          dimensions: ['month', 'department'],
          metrics: [
            {
              id: nextDesignerId('am'),
              key: 'totalAmount',
              label: '累计发生额',
              unit: '元',
              format: 'CURRENCY',
            },
            {
              id: nextDesignerId('am'),
              key: 'completionRate',
              label: '按期完成率',
              unit: '%',
              format: 'PERCENT',
            },
          ],
        },
      };

    case 'provider-channel':
      return {
        id: nextDesignerId('ext'),
        extensionType: 'PROVIDER_CHANNEL',
        extensionKey: `channel.webhook_connector${suffix}@1`,
        version: '1.0.0',
        title: sequence > 1 ? `外部连接器通道 ${sequence}` : '外部连接器通道',
        titleEn: sequence > 1 ? `Connector Channel ${sequence}` : 'Connector Channel',
        description: '通过声明式 HTTP 模板对接外部 Webhook / OCR / 验真服务',
        config: {
          category: 'WEBHOOK',
          httpMethod: 'POST',
          pathTemplate: '/v1/hooks/business-event',
          authType: 'HMAC_SHA256',
          timeoutMs: 5000,
          fieldMappings: [
            {id: nextDesignerId('fm'), targetField: 'documentNo', jsonPath: '$.data.orderNo'},
            {id: nextDesignerId('fm'), targetField: 'totalAmount', jsonPath: '$.data.amount'},
          ],
        },
      };
  }
}

export function createDefaultPackDraft(scope: DesignerScope, initialDraft?: Partial<PackDraft>): PackDraft {
  const defaultPluginId = scope === 'platform' ? 'com.acme.lowcode-studio-pack' : 'tenant.ext.custom-pack';
  return {
    pluginId: initialDraft?.pluginId ?? defaultPluginId,
    version: initialDraft?.version ?? '1.0.0',
    name: initialDraft?.name ?? '业务低代码扩展包',
    nameEn: initialDraft?.nameEn ?? 'Business Low-Code Extension Pack',
    description: initialDraft?.description ?? '通过可视化低代码扩展包设计器编排的声明式业务能力包',
    descriptionEn: initialDraft?.descriptionEn ?? 'Declarative extension pack authored in Visual Studio',
    publisher:
      initialDraft?.publisher ?? (scope === 'platform' ? 'Platform Low-Code Studio' : 'Tenant Low-Code Studio'),
    icon: initialDraft?.icon ?? 'CodeOutlined',
    minPlatformVersion: initialDraft?.minPlatformVersion ?? '1.0.0',
    uninstallDefaultMode: initialDraft?.uninstallDefaultMode ?? 'ARCHIVE_AND_DEGRADE',
    extensions:
      initialDraft?.extensions !== undefined
        ? initialDraft.extensions
        : [createExtensionFromTemplate('form-composite', 1)],
  };
}

export function duplicateExtensionItem(item: DesignerExtensionItem, sequence: number): DesignerExtensionItem {
  const cloned = JSON.parse(JSON.stringify(item)) as DesignerExtensionItem;
  cloned.id = nextDesignerId('ext');
  const [baseKey, keyVer] = item.extensionKey.split('@');
  cloned.extensionKey = `${baseKey}_copy${sequence}${keyVer ? `@${keyVer}` : ''}`;
  cloned.title = `${item.title} (副本)`;
  if (cloned.extensionType === 'FORM_COMPONENT') {
    cloned.config.subFields = cloned.config.subFields.map((field) => ({
      ...field,
      id: nextDesignerId('sf'),
    }));
  } else if (cloned.extensionType === 'PORTAL_WIDGET') {
    cloned.config.items = cloned.config.items.map((entry) => ({
      ...entry,
      id: nextDesignerId('pi'),
    }));
  } else if (cloned.extensionType === 'ANALYTICS_DATASOURCE') {
    cloned.config.metrics = cloned.config.metrics.map((metric) => ({
      ...metric,
      id: nextDesignerId('am'),
    }));
  } else if (cloned.extensionType === 'PROVIDER_CHANNEL') {
    cloned.config.fieldMappings = cloned.config.fieldMappings.map((mapping) => ({
      ...mapping,
      id: nextDesignerId('fm'),
    }));
  }
  return cloned;
}

export function buildExtensionDescriptor(item: DesignerExtensionItem): Record<string, unknown> {
  switch (item.extensionType) {
    case 'FORM_COMPONENT':
      return {
        kind: 'COMPOSITE_FORM_COMPONENT',
        storageMode: 'JSON',
        layoutColumns: item.config.layoutColumns,
        fallbackDisplaySpec: item.config.fallbackDisplayTemplate.trim(),
        fallbackDisplayTemplate: item.config.fallbackDisplayTemplate.trim(),
        ...(item.titleEn?.trim()
          ? {titleLocalization: {'zh-CN': item.title.trim(), 'en-US': item.titleEn.trim()}}
          : {}),
        subFields: item.config.subFields.map(({id: _id, ...field}) => ({
          ...field,
          key: field.key.trim(),
          label: field.label.trim(),
          ...(field.labelEn?.trim() ? {labelEn: field.labelEn.trim()} : {}),
          ...(field.defaultValue?.trim() ? {defaultValue: field.defaultValue.trim()} : {}),
          ...(field.autoFillTarget?.trim() ? {autoFillTarget: field.autoFillTarget.trim()} : {}),
          ...(field.fieldType === 'CHOICE' && field.choices?.length
            ? {choices: field.choices.map((c) => c.trim()).filter(Boolean)}
            : {}),
        })),
      };

    case 'PORTAL_WIDGET':
      return {
        kind: 'PORTAL_CARD_TEMPLATE',
        widgetStyle: item.config.widgetStyle,
        defaultSize: item.config.defaultSize,
        size: item.config.defaultSize,
        defaultSpan: PORTAL_SIZE_TO_SPAN[item.config.defaultSize] ?? 12,
        accentColor: item.config.accentColor.trim() || '#1677ff',
        ...(item.config.dataEndpoint.trim() ? {dataEndpoint: item.config.dataEndpoint.trim()} : {}),
        ...(item.config.actionRoute.trim() ? {actionRoute: item.config.actionRoute.trim()} : {}),
        ...(item.config.summaryText.trim() ? {summaryText: item.config.summaryText.trim()} : {}),
        ...(item.titleEn?.trim()
          ? {titleLocalization: {'zh-CN': item.title.trim(), 'en-US': item.titleEn.trim()}}
          : {}),
        items: item.config.items.map(({id: _id, ...entry}) => ({
          label: entry.label.trim(),
          value: entry.value.trim(),
          ...(entry.route?.trim() ? {route: entry.route.trim()} : {}),
        })),
      };

    case 'ANALYTICS_DATASOURCE':
      return {
        kind: 'COCKPIT_METRIC_TEMPLATE',
        chartType: item.config.chartType,
        supportedCharts: [item.config.chartType],
        ...(item.config.dataEndpoint.trim() ? {dataEndpoint: item.config.dataEndpoint.trim()} : {}),
        ...(item.config.drillRoute.trim() ? {drillRoute: item.config.drillRoute.trim()} : {}),
        dimensions: item.config.dimensions.map((d) => d.trim()).filter(Boolean),
        metrics: item.config.metrics.map(({id: _id, ...metric}) => ({
          key: metric.key.trim(),
          label: metric.label.trim(),
          ...(metric.unit?.trim() ? {unit: metric.unit.trim()} : {}),
          ...(metric.format ? {format: metric.format} : {}),
        })),
      };

    case 'PROVIDER_CHANNEL':
      return {
        kind: 'CONNECTOR_CHANNEL',
        category: item.config.category,
        httpMethod: item.config.httpMethod,
        pathTemplate: item.config.pathTemplate.trim(),
        authType: item.config.authType,
        timeoutMs: item.config.timeoutMs,
        fieldMappings: item.config.fieldMappings.map(({id: _id, ...mapping}) => ({
          targetField: mapping.targetField.trim(),
          jsonPath: mapping.jsonPath.trim(),
        })),
        requestTemplate: {
          method: item.config.httpMethod,
          pathTemplate: item.config.pathTemplate.trim(),
          authType: item.config.authType,
          timeoutMs: item.config.timeoutMs,
          fieldMappings: item.config.fieldMappings.map(({id: _id, ...mapping}) => ({
            targetField: mapping.targetField.trim(),
            jsonPath: mapping.jsonPath.trim(),
          })),
        },
      };
  }
}

export function buildLowCodePackageRequest(draft: PackDraft): LowCodePackageBuildRequest {
  const name = draft.name.trim();
  const nameEn = draft.nameEn.trim();
  const description = draft.description.trim();
  const descriptionEn = draft.descriptionEn.trim();

  const nameLocalization: Record<string, string> = {};
  if (name) nameLocalization['zh-CN'] = name;
  if (nameEn) nameLocalization['en-US'] = nameEn;

  const descriptionLocalization: Record<string, string> = {};
  if (description) descriptionLocalization['zh-CN'] = description;
  if (descriptionEn) descriptionLocalization['en-US'] = descriptionEn;

  const extensions: LowCodeExtensionDeclaration[] = draft.extensions.map((item) => ({
    extensionType: item.extensionType,
    extensionKey: item.extensionKey.trim(),
    version: item.version.trim() || draft.version.trim() || '1.0.0',
    title: item.title.trim(),
    description: item.description?.trim() || undefined,
    requiredAuthority: item.requiredAuthority?.trim() || undefined,
    descriptor: buildExtensionDescriptor(item),
  }));

  const templatesBundle: Record<string, unknown> = {
    schemaVersion: 'sepp/v1',
    designerVersion: 1,
    pluginId: draft.pluginId.trim(),
    version: draft.version.trim(),
    extensions: extensions.map((ext) => ({
      extensionType: ext.extensionType,
      extensionKey: ext.extensionKey,
      title: ext.title,
      descriptor: ext.descriptor,
    })),
  };

  return {
    pluginId: draft.pluginId.trim(),
    version: draft.version.trim(),
    name,
    nameLocalization: Object.keys(nameLocalization).length > 0 ? nameLocalization : null,
    description: description || null,
    descriptionLocalization: Object.keys(descriptionLocalization).length > 0 ? descriptionLocalization : null,
    publisher: draft.publisher.trim() || null,
    icon: draft.icon.trim() || null,
    minPlatformVersion: draft.minPlatformVersion.trim() || null,
    uninstallDefaultMode: draft.uninstallDefaultMode,
    extensions,
    templatesBundle,
  };
}

export function toLocalizedTextContract(
  defaultValue: string | null | undefined,
  translationsMap?: Record<string, string> | null,
): LocalizedText | null {
  const trimmedDefault = defaultValue?.trim() ?? '';
  const translations: Record<string, string> = {};
  if (translationsMap) {
    for (const [locale, value] of Object.entries(translationsMap)) {
      const k = locale.trim();
      const v = value?.trim();
      if (k && v) {
        translations[k] = v;
      }
    }
  }
  if (trimmedDefault && !translations['zh-CN']) {
    translations['zh-CN'] = trimmedDefault;
  }
  const resolvedDefault = trimmedDefault || translations['zh-CN'] || Object.values(translations)[0] || '';
  if (!resolvedDefault) {
    return null;
  }
  return {
    defaultLocale: 'zh-CN',
    defaultValue: resolvedDefault,
    translations,
  };
}

export function toRegisterLowCodePublishPayload(payload: LowCodePackageBuildRequest): RegisterLowCodePublishPayload {
  const nameLocalization = toLocalizedTextContract(payload.name, payload.nameLocalization);
  const summaryLocalization = toLocalizedTextContract(payload.description, payload.descriptionLocalization);
  const bundleObject = payload.templatesBundle ?? {
    schemaVersion: 'sepp/v1',
    extensions: payload.extensions,
  };

  return {
    name: payload.name.trim(),
    nameLocalization,
    pluginId: payload.pluginId.trim(),
    version: payload.version.trim(),
    summary: payload.description?.trim() || null,
    summaryLocalization,
    icon: payload.icon?.trim() || null,
    extensions: payload.extensions,
    bundleJson: JSON.stringify(bundleObject, null, 2),
    autoEnable: true,
  };
}

export function buildLocalManifestPreviewJson(draft: PackDraft): string {
  const req = buildLowCodePackageRequest(draft);
  const manifest = {
    schemaVersion: 'sepp/v1',
    pluginId: req.pluginId,
    version: req.version,
    tier: 'LOWCODE_PACK',
    name: req.name,
    ...(req.nameLocalization ? {nameLocalization: req.nameLocalization} : {}),
    ...(req.description ? {summary: req.description} : {}),
    ...(req.descriptionLocalization ? {summaryLocalization: req.descriptionLocalization} : {}),
    vendor: req.publisher || 'Low-Code Studio',
    ...(req.icon ? {icon: req.icon} : {}),
    platformCompatibility: {
      ...(req.minPlatformVersion ? {minPlatformVersion: req.minPlatformVersion} : {}),
      requiredModules: ['app-form'],
    },
    scopes: ['TENANT'],
    extensions: req.extensions,
    uninstallPolicy: {
      defaultMode: req.uninstallDefaultMode ?? 'ARCHIVE_AND_DEGRADE',
      allowPurgeAfterDays: 30,
      activeReferenceGuard: true,
    },
  };
  return JSON.stringify(manifest, null, 2);
}
