import {isHttpError} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {formatInvoiceCategoryLabel, formatInvoiceMoney} from '../FormComponents/Invoice/model';
import type {BreakdownBucket, DateRangePreset, WidgetResult} from './types';

export interface AnalyticsPluginExtension {
  id: string;
  pluginId: string;
  pluginName: string;
  pluginVersion: string;
  pluginTier?: string;
  extensionType: string;
  extensionKey: string;
  version: string;
  title: string;
  description?: string | null;
  requiredAuthority?: string | null;
  remoteComponent?: string | null;
  descriptor?: Record<string, unknown>;
  enabled: boolean;
}

interface InvoiceTaxAnalyticsPayload {
  tenantId: string;
  dateRange: string;
  invoiceCount: number;
  totalGrossAmount: number | string;
  totalNetAmount: number | string;
  totalTaxAmount: number | string;
  verifiedDeductibleTaxTotal: number | string;
  nonDeductibleTaxTotal: number | string;
  grossByCategory: Record<string, number | string>;
  taxByCategory: Record<string, number | string>;
}

interface InvoiceComplianceAnalyticsPayload {
  tenantId: string;
  dateRange: string;
  totalInvoices: number;
  verifiedCount: number;
  verificationRate: number | string;
  redFlushedOrVoidedCount: number;
  multiClaimInvoiceCount: number;
  activeReservationCount: number;
  openRiskAlerts: number;
  riskAlertsByType: Record<string, number>;
}

const RISK_TYPE_LABELS: Record<string, string> = {
  RED_FLUSHED: '已红冲',
  VOIDED: '已作废',
  PARTIAL_RED_FLUSHED: '部分红冲',
  SUSPECTED_DUPLICATE: '疑似重复',
  BUYER_MISMATCH: '抬头不符',
  SENSITIVE_GOODS: '敏感品名',
  VERIFY_FAILED: '验真失败',
};

function toInvoiceDateRange(preset: DateRangePreset): string {
  switch (preset) {
    case 'THIS_MONTH':
    case 'THIS_QUARTER':
    case 'THIS_YEAR':
    case 'LAST_7_DAYS':
    case 'LAST_30_DAYS':
    case 'ALL':
      return preset;
    default:
      return 'THIS_MONTH';
  }
}

function buildInaccessibleWidget(
  widgetId: string,
  title: string,
  pluginName: string,
  errorReason: string,
  span = 6,
): WidgetResult {
  return {
    widgetId,
    title,
    kind: 'KPI',
    applicationName: pluginName,
    tone: 'DEFAULT',
    span,
    accessible: false,
    errorReason,
    recordCount: 0,
    truncated: false,
    buckets: [],
    columns: [],
    rows: [],
  };
}

/** Discovers active EP-04 ANALYTICS_DATASOURCE plugin extensions in the current workspace. */
export async function fetchActiveAnalyticsPluginSources(signal?: AbortSignal): Promise<AnalyticsPluginExtension[]> {
  try {
    const list = await get<AnalyticsPluginExtension[]>(
      '/common/plugins/extensions/active',
      {type: 'ANALYTICS_DATASOURCE'},
      {signal, notifyOnError: false},
    );
    return Array.isArray(list) ? list.filter((item) => item && item.enabled !== false) : [];
  } catch (cause) {
    if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
      return [];
    }
    return [];
  }
}

/** Discovers active ANALYTICS_WIDGET plugin extensions (including Tier 2 dynamic remote widgets). */
export async function fetchActiveAnalyticsWidgetExtensions(signal?: AbortSignal): Promise<AnalyticsPluginExtension[]> {
  try {
    const list = await get<AnalyticsPluginExtension[]>(
      '/common/plugins/extensions/active',
      {type: 'ANALYTICS_WIDGET'},
      {signal, notifyOnError: false},
    );
    return Array.isArray(list) ? list.filter((item) => item && item.enabled !== false) : [];
  } catch (cause) {
    if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
      return [];
    }
    return [];
  }
}

/** Extracts the Module Federation remote component specifier from an ANALYTICS_WIDGET extension descriptor. */
export function resolveAnalyticsWidgetRemoteSpec(ext: AnalyticsPluginExtension): string | null {
  const direct = typeof ext.remoteComponent === 'string' ? ext.remoteComponent.trim() : '';
  if (direct) return direct;

  const fromDescriptor =
    typeof ext.descriptor?.remoteComponent === 'string' ? ext.descriptor.remoteComponent.trim() : '';
  if (fromDescriptor) return fromDescriptor;

  const nestedConfig = ext.descriptor?.config;
  if (nestedConfig && typeof nestedConfig === 'object' && !Array.isArray(nestedConfig)) {
    const fromConfig = (nestedConfig as Record<string, unknown>).remoteComponent;
    if (typeof fromConfig === 'string' && fromConfig.trim()) {
      return fromConfig.trim();
    }
  }
  return null;
}

/** Resolves the 24-column grid span declared by a remote analytics widget (defaults to 12). */
export function resolveAnalyticsWidgetSpan(ext: AnalyticsPluginExtension): number {
  const raw = ext.descriptor?.span;
  const parsed = typeof raw === 'number' ? raw : Number(raw);
  if (Number.isFinite(parsed) && parsed >= 6 && parsed <= 24) {
    return Math.round(parsed);
  }
  return 12;
}

/** Evaluates active plugin analytics data sources into standard cockpit WidgetResult items. */
export async function evaluatePluginAnalyticsWidgets(
  sources: readonly AnalyticsPluginExtension[],
  dateRange: DateRangePreset,
  signal?: AbortSignal,
): Promise<WidgetResult[]> {
  if (!sources.length) return [];
  const invoiceRange = toInvoiceDateRange(dateRange === 'ALL' ? 'THIS_MONTH' : dateRange);
  const results = await Promise.all(
    sources.map(async (source) => {
      const drillRoute = typeof source.descriptor?.drillRoute === 'string' ? source.descriptor.drillRoute : null;
      const key = source.extensionKey;

      if (key === 'invoice.tax_summary@1' || key === 'invoice.tax_summary') {
        try {
          const tax = await get<InvoiceTaxAnalyticsPayload>(
            '/common/invoice/analytics/tax-summary',
            {dateRange: invoiceRange},
            {signal, notifyOnError: false},
          );
          const entries = Object.entries(tax?.grossByCategory ?? {})
            .map(([cat, amt]) => ({cat, val: Number(amt) || 0}))
            .filter((item) => item.val > 0)
            .sort((a, b) => b.val - a.val);
          const sumVal = entries.reduce((acc, it) => acc + it.val, 0);
          const buckets: BreakdownBucket[] = entries.map((item) => ({
            key: item.cat,
            label: formatInvoiceCategoryLabel(item.cat),
            count: 1,
            value: item.val,
            share: sumVal > 0 ? Number(((item.val / sumVal) * 100).toFixed(1)) : 0,
          }));
          const kpiWidget: WidgetResult = {
            widgetId: `plugin_${key}_deductible`,
            title: '当期可抵扣进项税额',
            kind: 'KPI',
            chartType: 'NUMBER',
            applicationName: source.pluginName || '发票管理',
            pageName: '进项税额汇总',
            unit: '元',
            tone: 'SUCCESS',
            span: 6,
            accessible: true,
            recordCount: tax?.invoiceCount ?? 0,
            truncated: false,
            value: tax?.verifiedDeductibleTaxTotal ?? 0,
            buckets: [],
            columns: [],
            rows: [],
            subtitle: `价税合计 ${formatInvoiceMoney(tax?.totalGrossAmount)} · 共 ${tax?.invoiceCount ?? 0} 张发票`,
            drillRoute: drillRoute || '/invoice/pool',
          };
          const breakdownWidget: WidgetResult = {
            widgetId: `plugin_${key}_by_category`,
            title: '进项发票票种金额分布',
            kind: 'BREAKDOWN',
            chartType: 'DONUT',
            applicationName: source.pluginName || '发票管理',
            pageName: '企业收票池',
            unit: '元',
            tone: 'PRIMARY',
            span: 12,
            accessible: true,
            recordCount: tax?.invoiceCount ?? 0,
            truncated: false,
            value: tax?.totalGrossAmount ?? 0,
            buckets,
            columns: [],
            rows: [],
            subtitle: `不含税合计 ${formatInvoiceMoney(tax?.totalNetAmount)}`,
            drillRoute: drillRoute || '/invoice/pool',
          };
          return [kpiWidget, breakdownWidget];
        } catch (cause) {
          const reason = isHttpError(cause) && cause.status === 404 ? 'PLUGIN_UNINSTALLED' : 'ACCESS_DENIED';
          return [buildInaccessibleWidget(`plugin_${key}`, source.title, source.pluginName, reason, 6)];
        }
      }

      if (key === 'invoice.compliance_metrics@1' || key === 'invoice.compliance_metrics') {
        try {
          const comp = await get<InvoiceComplianceAnalyticsPayload>(
            '/common/invoice/analytics/compliance',
            {dateRange: invoiceRange},
            {signal, notifyOnError: false},
          );
          const ratePct = Number(((Number(comp?.verificationRate ?? 0) || 0) * 100).toFixed(1));
          const gaugeWidget: WidgetResult = {
            widgetId: `plugin_${key}_verify_rate`,
            title: '发票真伪查验通过率',
            kind: 'GAUGE',
            chartType: 'RING',
            applicationName: source.pluginName || '发票管理',
            pageName: '合规查验',
            unit: '%',
            tone: ratePct >= 90 ? 'SUCCESS' : ratePct >= 60 ? 'WARNING' : 'DANGER',
            span: 6,
            accessible: true,
            recordCount: comp?.totalInvoices ?? 0,
            truncated: false,
            value: ratePct,
            targetValue: 100,
            buckets: [],
            columns: [],
            rows: [],
            subtitle: `已验真 ${comp?.verifiedCount ?? 0}/${comp?.totalInvoices ?? 0} · 复用 ${comp?.multiClaimInvoiceCount ?? 0} 张`,
            drillRoute: '/invoice/pool',
          };

          const riskEntries = Object.entries(comp?.riskAlertsByType ?? {})
            .map(([type, count]) => ({type, count: Number(count) || 0}))
            .filter((item) => item.count > 0)
            .sort((a, b) => b.count - a.count);
          const totalRisk = riskEntries.reduce((acc, it) => acc + it.count, 0);
          const riskWidget: WidgetResult =
            riskEntries.length > 0
              ? {
                  widgetId: `plugin_${key}_risks`,
                  title: '待处理发票风险预警分布',
                  kind: 'BREAKDOWN',
                  chartType: 'HORIZONTAL_BAR',
                  applicationName: source.pluginName || '发票管理',
                  pageName: '风险预警中心',
                  unit: '条',
                  tone: 'DANGER',
                  span: 12,
                  accessible: true,
                  recordCount: comp?.openRiskAlerts ?? totalRisk,
                  truncated: false,
                  value: comp?.openRiskAlerts ?? totalRisk,
                  buckets: riskEntries.map((item) => ({
                    key: item.type,
                    label: RISK_TYPE_LABELS[item.type] ?? item.type,
                    count: item.count,
                    value: item.count,
                    share: totalRisk > 0 ? Number(((item.count / totalRisk) * 100).toFixed(1)) : 0,
                  })),
                  columns: [],
                  rows: [],
                  subtitle: `红冲/作废 ${comp?.redFlushedOrVoidedCount ?? 0} 张 · 在途预占 ${comp?.activeReservationCount ?? 0} 笔`,
                  drillRoute: drillRoute || '/invoice/risks',
                }
              : {
                  widgetId: `plugin_${key}_risks`,
                  title: '待处理高风险发票预警',
                  kind: 'KPI',
                  chartType: 'NUMBER',
                  applicationName: source.pluginName || '发票管理',
                  pageName: '风险预警中心',
                  unit: '条',
                  tone: (comp?.openRiskAlerts ?? 0) > 0 ? 'DANGER' : 'SUCCESS',
                  span: 6,
                  accessible: true,
                  recordCount: comp?.openRiskAlerts ?? 0,
                  truncated: false,
                  value: comp?.openRiskAlerts ?? 0,
                  buckets: [],
                  columns: [],
                  rows: [],
                  subtitle: `跨流程复用 ${comp?.multiClaimInvoiceCount ?? 0} 张 · 在途预占 ${comp?.activeReservationCount ?? 0} 笔`,
                  drillRoute: drillRoute || '/invoice/risks',
                };
          return [gaugeWidget, riskWidget];
        } catch (cause) {
          const reason = isHttpError(cause) && cause.status === 404 ? 'PLUGIN_UNINSTALLED' : 'ACCESS_DENIED';
          return [buildInaccessibleWidget(`plugin_${key}`, source.title, source.pluginName, reason, 6)];
        }
      }

      // Generic third-party EP-04 plugin analytics extension card
      const genericWidget: WidgetResult = {
        widgetId: `plugin_${key}`,
        title: source.title || key,
        kind: 'KPI',
        chartType: 'NUMBER',
        applicationName: source.pluginName,
        pageName: key,
        tone: 'PRIMARY',
        span: 6,
        accessible: true,
        recordCount: 0,
        truncated: false,
        value: '已接入',
        buckets: [],
        columns: [],
        rows: [],
        subtitle: source.description || `${source.pluginId} (${source.pluginVersion})`,
        drillRoute,
      };
      return [genericWidget];
    }),
  );

  return results.flat();
}
