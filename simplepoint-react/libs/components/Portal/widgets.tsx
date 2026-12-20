import {get, post} from '@simplepoint/shared/api/methods';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {useAvailablePaths} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, Card, Descriptions, Empty, Segmented, Space, Spin, Tag, Typography} from 'antd';
import {lazy, Suspense, useCallback, useEffect, useMemo, useState} from 'react';
import AnalyticsWidgetCard from '../DashboardDesigner/WidgetCard';
import {TONE_COLOR} from '../DashboardDesigner/charts';
import type {DashboardEvaluationView, DateRangePreset, Tone} from '../DashboardDesigner/types';
import DataTable, {type ColumnsType} from '../DataTable';
import {formatInvoiceFieldSummary} from '../FormComponents/Invoice/model';
import {ReferenceActionsScope} from '../FormComponents/Reference/NavigationContext';
import {ReferenceRuntimeContext} from '../FormComponents/Reference/RuntimeContext';
import FormReferenceValue from '../FormComponents/Reference/Value';
import type {ApplicationFormRuntimeView} from '../FormRuntime/contracts';
import {collectFormSpecialFieldIds, formatAttachmentSummary} from '../FormRuntime/referenceColumns';
import {useRecordReferences} from '../FormRuntime/useRecordReferences';
import ResourceDrawer from '../ResourceDrawer';
import StatusTag from '../StatusTag';
import TableActions from '../Table/Actions';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import {registerPortalWidget} from './registry';
import SafeMarkdown from './SafeMarkdown';
import type {PortalPresetFilterItem, PortalQuickLinkItem, PortalWidgetRendererProps} from './types';
import {
  FormQuickCreatePortalWidget,
  InvoiceMyWalletPortalWidget,
  InvoiceRiskAlertsPortalWidget,
  MetricCardPortalWidget,
  TabContainerPortalWidget,
  WorkflowApprovalCenterWidget,
  compilePortalPresetFilters,
} from './widgetsBusiness';
import {
  AiAssistantEntryWidget,
  BannerCarouselPortalWidget,
  FeaturedDocsPortalWidget,
  OpsAdminHealthWidget,
  ScheduleAgendaPortalWidget,
  TeamDirectoryPortalWidget,
  TrustedEmbedPortalWidget,
} from './widgetsCollab';
import {
  AiQuotaUsageWidget,
  AuditingErrorAlertsWidget,
  DnaHealthSummaryWidget,
  MailDeliveryOverviewWidget,
  PluginsStatusSummaryWidget,
  SchedulerJobSummaryWidget,
  StandaloneLocalContextPortalWidget,
  StandaloneNotificationsPortalWidget,
  StorageQuotaSummaryWidget,
} from './widgetsGovernance';
import {registerAiPortalWidgets} from './widgetsAi';
import {registerContentPortalWidgets} from './widgetsContent';
import {
  InfraConfigChangesWidget,
  InfraMqOverviewWidget,
  InfraServiceHealthWidget,
  InfraServiceRoutesWidget,
} from './widgetsInfra';

const RecordTable = lazy(() => import('../FormRuntime/RecordTable'));

const DATE_RANGE_OPTIONS: Array<{value: DateRangePreset; labelZh: string; labelEn: string}> = [
  {value: 'ALL', labelZh: '全部', labelEn: 'All'},
  {value: 'THIS_MONTH', labelZh: '本月', labelEn: 'Month'},
  {value: 'THIS_QUARTER', labelZh: '本季', labelEn: 'Quarter'},
  {value: 'THIS_YEAR', labelZh: '本年', labelEn: 'Year'},
  {value: 'LAST_30_DAYS', labelZh: '近30天', labelEn: '30d'},
];

function isSafeLink(url: string): boolean {
  const trimmed = url.trim();
  if (!trimmed) return false;
  if (trimmed.startsWith('/') && !trimmed.startsWith('//')) return true;
  const lower = trimmed.toLowerCase();
  return lower.startsWith('https://') || lower.startsWith('http://');
}

export function WelcomePortalWidget({instance, context}: PortalWidgetRendererProps) {
  const showSearch = instance.config?.showSearch !== false;
  const customSubtitle =
    typeof instance.config?.greetingSubtitle === 'string' ? instance.config.greetingSubtitle.trim() : '';
  const subtitle =
    resolvePortalText(instance.subtitleLocalization, instance.subtitle, context.locale) ||
    customSubtitle ||
    context.t('home.subtitle', '从这里开始今天的工作，重要消息与常用应用触手可及。');

  return (
    <div className="sp-portal-welcome">
      <div className="sp-portal-welcome-copy">
        <div className="sp-portal-welcome-eyebrow sp-home-eyebrow">
          {context.t('home.workspace', '工作空间')} · {context.workspaceName || 'SimplePoint'}
        </div>
        <h2 className="sp-portal-welcome-title">
          {context.t('home.welcome', '欢迎回来')}
          {context.userDisplayName ? `，${context.userDisplayName}` : ''}
        </h2>
        <p className="sp-portal-welcome-sub">{subtitle}</p>
      </div>
      {showSearch && context.onOpenSearch && !context.designMode && (
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'search',
              sort: 0,
              icon: 'SearchOutlined',
              text: context.t('home.search', '搜索应用'),
              onClick: context.onOpenSearch,
            },
          ]}
        />
      )}
    </div>
  );
}

export function SectionPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const subtitle = resolvePortalText(instance.subtitleLocalization, instance.subtitle, context.locale);
  const tone = (typeof instance.config?.tone === 'string' ? instance.config.tone : 'PRIMARY') as Tone;
  const color = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  return (
    <div className="sp-portal-section-divider" style={{borderLeftColor: color}}>
      <div className="sp-portal-section-divider-title">{title}</div>
      {subtitle && <div className="sp-portal-section-divider-subtitle">{subtitle}</div>}
    </div>
  );
}

export function MarkdownPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const tone = (typeof instance.config?.tone === 'string' ? instance.config.tone : 'PRIMARY') as Tone;
  const color = TONE_COLOR[tone] ?? TONE_COLOR.PRIMARY;
  const localizedContent = instance.config?.contentLocalization as
    | {defaultValue: string; defaultLocale: string; translations: Record<string, string>}
    | undefined;
  const rawContent = typeof instance.config?.content === 'string' ? instance.config.content : '';
  const content = resolvePortalText(localizedContent, rawContent, context.locale);

  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon('FileTextOutlined')}
          <span>{title}</span>
        </span>
      }
      style={{height: '100%', borderTop: `3px solid ${color}`}}
    >
      {content.trim() ? (
        <SafeMarkdown content={content} onNavigate={context.designMode ? undefined : context.navigate} />
      ) : (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.markdownEmpty', '暂无公告内容')}
        />
      )}
    </Card>
  );
}

function isAuthorizedInternalLink(
  url: string,
  authorizedPaths: ReadonlySet<string> | null,
): boolean {
  if (!url.startsWith('/') || !authorizedPaths || authorizedPaths.size === 0) {
    return true;
  }
  const cleanPath = url.split(/[?#]/)[0];
  if (cleanPath === '/' || cleanPath === '/home' || cleanPath === '/dashboard') {
    return true;
  }
  if (authorizedPaths.has(cleanPath)) {
    return true;
  }
  for (const allowed of authorizedPaths) {
    if (allowed.length > 1 && cleanPath.startsWith(`${allowed}/`)) {
      return true;
    }
  }
  return false;
}

export function QuickLinksPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const shellPaths = useAvailablePaths();
  const authorizedPaths = useMemo(() => {
    const merged = new Set<string>();
    for (const r of context.routes ?? []) {
      if (r?.path) merged.add(r.path);
    }
    if (shellPaths) {
      for (const p of shellPaths) merged.add(p);
    }
    return merged.size > 0 ? merged : null;
  }, [context.routes, shellPaths]);

  const items = useMemo(() => {
    const raw = instance.config?.items;
    if (!Array.isArray(raw)) return [] as PortalQuickLinkItem[];
    return raw.filter(
      (item): item is PortalQuickLinkItem =>
        Boolean(item) &&
        typeof item === 'object' &&
        typeof (item as PortalQuickLinkItem).url === 'string' &&
        isSafeLink((item as PortalQuickLinkItem).url) &&
        (context.designMode || isAuthorizedInternalLink((item as PortalQuickLinkItem).url.trim(), authorizedPaths)),
    );
  }, [instance.config?.items, context.designMode, authorizedPaths]);

  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon('LinkOutlined')}
          <span>{title}</span>
        </span>
      }
      style={{height: '100%'}}
    >
      {items.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.unconfigured', '暂未配置快捷链接')}
        />
      ) : (
        <div className="sp-portal-quick-links">
          {items.map((item, idx) => {
            const internal = item.url.startsWith('/');
            return (
              <a
                key={item.id ?? `${item.url}_${idx}`}
                href={internal ? `#${item.url}` : item.url}
                target={internal && !item.openInNewTab ? undefined : '_blank'}
                rel={internal && !item.openInNewTab ? undefined : 'noopener noreferrer'}
                className="sp-portal-quick-link-tile"
                onClick={(event) => {
                  if (context.designMode) {
                    event.preventDefault();
                    return;
                  }
                  if (internal && !item.openInNewTab) {
                    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
                    event.preventDefault();
                    context.navigate(item.url);
                  }
                }}
              >
                <span className="sp-portal-quick-link-icon">{createIcon(item.icon || 'LinkOutlined')}</span>
                <span className="sp-portal-quick-link-text">
                  <span className="sp-portal-quick-link-name">{item.title || item.url}</span>
                  {item.subtitle && <span className="sp-portal-quick-link-sub">{item.subtitle}</span>}
                </span>
              </a>
            );
          })}
        </div>
      )}
    </Card>
  );
}

export function QuickAppsPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const recommendedPaths = useMemo(() => {
    const raw = instance.config?.recommendedPaths;
    return Array.isArray(raw) ? raw.filter((v): v is string => typeof v === 'string' && v.trim().length > 0) : [];
  }, [instance.config?.recommendedPaths]);

  const routeMap = useMemo(() => new Map(context.routes.map((r) => [r.path, r])), [context.routes]);
  const visibleApps = useMemo(() => {
    if (recommendedPaths.length > 0) {
      return recommendedPaths
        .map((path) => routeMap.get(path))
        .filter((route): route is NonNullable<typeof route> => Boolean(route));
    }
    return context.routes.slice(0, 8);
  }, [recommendedPaths, routeMap, context.routes]);

  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon('AppstoreOutlined')}
          <span>{title}</span>
        </span>
      }
      extra={
        !context.designMode && context.onOpenHomePreferences ? (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'editApps',
                sort: 0,
                icon: 'EditOutlined',
                text: context.t('home.customize', '管理分组'),
                onClick: context.onOpenHomePreferences,
              },
            ]}
          />
        ) : undefined
      }
      style={{height: '100%'}}
    >
      {visibleApps.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('home.empty', '暂无当前角色可访问的推荐应用')}
        />
      ) : (
        <div className="sp-portal-apps-grid">
          {visibleApps.map((app) => (
            <a
              key={app.path}
              href={`#${app.path}`}
              className="sp-portal-app-tile"
              onClick={(event) => {
                if (context.designMode) {
                  event.preventDefault();
                  return;
                }
                if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
                event.preventDefault();
                context.navigate(app.path);
              }}
            >
              <span className="sp-portal-app-icon">{createIcon(app.icon || 'AppstoreOutlined')}</span>
              <span className="sp-portal-app-label">{context.t(app.title || '', app.label || app.path)}</span>
            </a>
          ))}
        </div>
      )}
    </Card>
  );
}

interface TodayAttendanceSnapshot {
  workDate?: string;
  dayType?: string;
  effectiveShift?: {name?: string; startTime?: string; endTime?: string} | null;
  checkIn?: {punchedAt?: string; status?: string} | null;
  checkOut?: {punchedAt?: string; status?: string} | null;
}

export function AttendanceQuickPunchPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const [data, setData] = useState<TodayAttendanceSnapshot | null>(null);
  const [loading, setLoading] = useState(!context.designMode);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    (signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      setError(null);
      get<TodayAttendanceSnapshot>('/common/attendance/today', undefined, {signal, notifyOnError: false})
        .then((res) => {
          if (!signal?.aborted) setData(res);
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setError(err instanceof Error ? err.message : context.t('portal.widget.noAccess', '考勤数据暂不可用'));
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [context],
  );

  useEffect(() => {
    if (context.designMode) return;
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [context.designMode, context.tenantId, load]);

  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon('ClockCircleOutlined')}
          <span>{title}</span>
        </span>
      }
      extra={
        !context.designMode ? (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'openAttendance',
                sort: 0,
                icon: 'ExportOutlined',
                text: context.t('menu.attendance', '进入考勤'),
                onClick: () => context.navigate('/attendance/my'),
              },
            ]}
          />
        ) : undefined
      }
      style={{height: '100%'}}
    >
      {context.designMode ? (
        <Descriptions size="small" column={1}>
          <Descriptions.Item label={context.t('attendance.shift', '今日班次')}>09:00 - 18:00</Descriptions.Item>
          <Descriptions.Item label={context.t('attendance.status', '打卡状态')}>
            <StatusTag tone="processing" label={context.t('portal.designer.preview', '运行时实时展示今日打卡状态')} />
          </Descriptions.Item>
        </Descriptions>
      ) : (
        <Spin spinning={loading}>
          {error ? (
            <Alert type="info" showIcon title={error} />
          ) : data ? (
            <Space direction="vertical" size={8} style={{width: '100%'}}>
              <div className="sp-portal-attendance-row">
                <Typography.Text type="secondary">{data.workDate || '—'}</Typography.Text>
                <Tag color="blue">
                  {data.effectiveShift?.name
                    ? `${data.effectiveShift.name} (${data.effectiveShift.startTime ?? ''}~${data.effectiveShift.endTime ?? ''})`
                    : data.dayType || 'WORKDAY'}
                </Tag>
              </div>
              <div className="sp-portal-attendance-slots">
                <div className="sp-portal-attendance-slot">
                  <Typography.Text type="secondary" style={{fontSize: 12}}>
                    {context.t('attendance.checkIn', '上班打卡')}
                  </Typography.Text>
                  <Typography.Text strong>
                    {data.checkIn?.punchedAt
                      ? formatTemporal(data.checkIn.punchedAt, {locale: context.locale, kind: 'datetime'})
                      : context.t('attendance.notPunched', '未打卡')}
                  </Typography.Text>
                </div>
                <div className="sp-portal-attendance-slot">
                  <Typography.Text type="secondary" style={{fontSize: 12}}>
                    {context.t('attendance.checkOut', '下班打卡')}
                  </Typography.Text>
                  <Typography.Text strong>
                    {data.checkOut?.punchedAt
                      ? formatTemporal(data.checkOut.punchedAt, {locale: context.locale, kind: 'datetime'})
                      : context.t('attendance.notPunched', '未打卡')}
                  </Typography.Text>
                </div>
              </div>
            </Space>
          ) : (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
          )}
        </Spin>
      )}
    </Card>
  );
}

/**
 * Built-in embedded Analytics Cockpit & KPI Slice renderer.
 * Also reused as fallback by the Module Federation remote widget `app/PortalWidgets/AnalyticsEmbed`.
 */
export function AnalyticsPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const isSlice = instance.widgetType === 'analytics.widget-slice';
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const dashboardId = typeof instance.config?.dashboardId === 'string' ? instance.config.dashboardId.trim() : '';
  const defaultDateRange = (
    typeof instance.config?.defaultDateRange === 'string' && instance.config.defaultDateRange
      ? instance.config.defaultDateRange
      : 'ALL'
  ) as DateRangePreset;
  const showHeader = instance.config?.showHeader !== false;
  const allowDateRangeSwitch = instance.config?.allowDateRangeSwitch !== false && !isSlice;
  const maxHeight =
    typeof instance.config?.maxHeight === 'number' && instance.config.maxHeight > 120
      ? instance.config.maxHeight
      : undefined;
  const sliceIds = useMemo(() => {
    const raw = instance.config?.widgetIds;
    return Array.isArray(raw) ? raw.filter((v): v is string => typeof v === 'string' && v.trim().length > 0) : [];
  }, [instance.config?.widgetIds]);

  const [dateRange, setDateRange] = useState<DateRangePreset>(defaultDateRange);
  const [evaluation, setEvaluation] = useState<DashboardEvaluationView | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const noAccessLabel = context.t('portal.widget.noAccess', '当前账号无权查看该驾驶舱');
  const canAccessDashboard = useMemo(() => {
    if (!dashboardId || context.designMode || context.routes.length === 0) return true;
    const expected = `/app/analytics/view/${dashboardId}`;
    return context.routes.some((r) => (r.path || '').replace(/\/+$/, '') === expected);
  }, [dashboardId, context.designMode, context.routes]);

  useEffect(() => {
    setDateRange(defaultDateRange);
  }, [defaultDateRange]);

  const loadEvaluation = useCallback(
    (signal?: AbortSignal) => {
      if (!dashboardId || !canAccessDashboard) return;
      setLoading(true);
      setError(null);
      post<DashboardEvaluationView>(
        `/app/analytics/dashboards/${encodeURIComponent(dashboardId)}/evaluate`,
        {dateRange},
        {signal, notifyOnError: false},
      )
        .then((res) => {
          if (!signal?.aborted) setEvaluation(res);
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setError(err instanceof Error ? err.message : noAccessLabel);
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [dashboardId, dateRange, canAccessDashboard, noAccessLabel],
  );

  useEffect(() => {
    if (!dashboardId || !canAccessDashboard) {
      setEvaluation(null);
      setError(null);
      return;
    }
    const controller = new AbortController();
    loadEvaluation(controller.signal);
    return () => controller.abort();
  }, [dashboardId, dateRange, context.tenantId, canAccessDashboard, loadEvaluation]);

  const displayedWidgets = useMemo(() => {
    const all = evaluation?.widgets ?? [];
    if (!isSlice) return all;
    if (sliceIds.length > 0) {
      const byId = new Map(all.map((w) => [w.widgetId, w]));
      return sliceIds.map((id) => byId.get(id)).filter((item): item is NonNullable<typeof item> => Boolean(item));
    }
    return all.filter((w) => w.kind !== 'SECTION').slice(0, 4);
  }, [evaluation, isSlice, sliceIds]);

  const isEn = context.locale.toLowerCase().startsWith('en');

  const headerExtra = (
    <Space size={8} wrap>
      {allowDateRangeSwitch && !context.designMode && (
        <Segmented
          size="small"
          value={dateRange}
          options={DATE_RANGE_OPTIONS.map((opt) => ({
            value: opt.value,
            label: isEn ? opt.labelEn : opt.labelZh,
          }))}
          onChange={(val) => setDateRange(val as DateRangePreset)}
        />
      )}
      {!context.designMode && (
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refresh',
              sort: 0,
              icon: 'ReloadOutlined',
              iconOnly: true,
              title: context.t('portal.action.retry', '刷新'),
              onClick: () => loadEvaluation(),
            },
            {
              key: 'openCockpit',
              sort: 1,
              icon: 'ExportOutlined',
              text: context.t('portal.action.openCockpit', '完整驾驶舱'),
              onClick: () => context.navigate('/app/analytics'),
            },
          ]}
        />
      )}
    </Space>
  );

  return (
    <Card
      size="small"
      title={
        showHeader ? (
          <span className="sp-portal-card-title">
            {createIcon(isSlice ? 'BarChartOutlined' : 'DashboardOutlined')}
            <span>{title || evaluation?.name}</span>
            {evaluation?.name && title !== evaluation.name && <Tag>{evaluation.name}</Tag>}
          </span>
        ) : undefined
      }
      extra={showHeader ? headerExtra : undefined}
      style={{height: '100%'}}
      styles={{body: maxHeight ? {maxHeight, overflowY: 'auto'} : undefined}}
    >
      {!dashboardId ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.analyticsEmpty', '请在属性面板选择要嵌入的经营分析驾驶舱')}
        />
      ) : !canAccessDashboard ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={noAccessLabel} />
      ) : (
        <Spin spinning={loading}>
          {error ? (
            <Alert type="warning" showIcon title={error} />
          ) : displayedWidgets.length === 0 && !loading ? (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
          ) : (
            <div className="sp-portal-embedded-analytics-grid">
              {displayedWidgets.map((widget) => (
                <div key={widget.widgetId} style={{gridColumn: `span ${Math.max(6, Math.min(24, widget.span || 12))}`}}>
                  <AnalyticsWidgetCard
                    widget={widget}
                    designMode={context.designMode}
                    onOpenPage={
                      context.designMode
                        ? undefined
                        : (appId, pageId) =>
                            context.navigate(`/app/runtime/${encodeURIComponent(appId)}/${encodeURIComponent(pageId)}`)
                    }
                  />
                </div>
              ))}
            </div>
          )}
        </Spin>
      )}
    </Card>
  );
}

interface RuntimePageMeta extends Partial<ApplicationFormRuntimeView> {
  pageName?: string;
  fields?: Array<{fieldId: string; label: string; type?: string}>;
}

interface RuntimeRecordPage {
  total: number;
  records: Array<{
    id?: string;
    recordId?: string;
    values: Record<string, unknown>;
    valueLabels?: Record<string, unknown>;
    createdAt?: string;
  }>;
}

/**
 * Built-in low-code published form micro-list renderer with preset filters, sorting,
 * auto-refresh via PortalWidgetFrame, and inline standard ResourceDrawer detail preview.
 * Also reused as fallback by the Module Federation remote widget `app/PortalWidgets/FormList`.
 */
export function FormListPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const applicationId = typeof instance.config?.applicationId === 'string' ? instance.config.applicationId.trim() : '';
  const pageId = typeof instance.config?.pageId === 'string' ? instance.config.pageId.trim() : '';
  const limit = Math.max(1, Math.min(20, Number(instance.config?.limit) || 5));
  const sortField = typeof instance.config?.sortField === 'string' ? instance.config.sortField.trim() : '';
  const sortDirection = String(instance.config?.sortDirection ?? 'DESC').toUpperCase() === 'ASC' ? 'ASC' : 'DESC';
  const enableDetailDrawer = instance.config?.enableDetailDrawer !== false;
  const configuredFields = useMemo(() => {
    const raw = instance.config?.displayFieldIds;
    return Array.isArray(raw) ? raw.filter((v): v is string => typeof v === 'string' && v.trim().length > 0) : [];
  }, [instance.config?.displayFieldIds]);
  const presetFilters = useMemo(
    () =>
      Array.isArray(instance.config?.presetFilters) ? (instance.config.presetFilters as PortalPresetFilterItem[]) : [],
    [instance.config?.presetFilters],
  );

  const [meta, setMeta] = useState<RuntimePageMeta | null>(null);
  const [pageData, setPageData] = useState<RuntimeRecordPage | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);
  const [detailRecordId, setDetailRecordId] = useState<string | null>(null);
  const noAccessLabel = context.t('portal.widget.noAccess', '当前账号无权查看该业务数据');
  const actionsLabel = context.t('common.actions', '操作');
  const viewDetailLabel = context.t('portal.action.viewDetail', '详情');
  const canAccessPage = useMemo(() => {
    if (!applicationId || !pageId || context.designMode || context.routes.length === 0) return true;
    const expected = `/app/runtime/${applicationId}/${pageId}`;
    return context.routes.some((r) => (r.path || '').replace(/\/+$/, '') === expected);
  }, [applicationId, pageId, context.designMode, context.routes]);

  const load = useCallback(
    (signal?: AbortSignal) => {
      if (!applicationId || !pageId || !canAccessPage) return;
      setLoading(true);
      setError(null);
      const filter = compilePortalPresetFilters(presetFilters);
      const sorts = sortField ? [{fieldId: sortField, direction: sortDirection}] : [];
      Promise.all([
        get<RuntimePageMeta>(
          `/app/runtime/applications/${encodeURIComponent(applicationId)}/pages/${encodeURIComponent(pageId)}`,
          undefined,
          {signal, notifyOnError: false},
        ).catch(() => null),
        post<RuntimeRecordPage>(
          `/app/runtime/applications/${encodeURIComponent(applicationId)}/pages/${encodeURIComponent(pageId)}/records/query`,
          {page: 0, size: limit, fieldIds: configuredFields, filter, sorts},
          {signal, notifyOnError: false},
        ),
      ])
        .then(([metaRes, recRes]) => {
          if (signal?.aborted) return;
          setMeta(metaRes);
          setPageData(recRes);
          setLastUpdatedAt(new Date().toISOString());
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setError(err instanceof Error ? err.message : noAccessLabel);
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [applicationId, pageId, limit, configuredFields, presetFilters, sortField, sortDirection, canAccessPage, noAccessLabel],
  );

  useEffect(() => {
    if (!applicationId || !pageId || !canAccessPage) {
      setPageData(null);
      setError(null);
      return;
    }
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [applicationId, pageId, limit, context.tenantId, canAccessPage, load]);

  const fullDescriptor =
    meta?.document && meta?.applicationId && meta?.pageId ? (meta as ApplicationFormRuntimeView) : null;
  const referenceSources = useRecordReferences(
    {applicationId, pageId, formId: meta?.formId ?? '', formVersion: meta?.formVersion ?? 0},
    instance.instanceId,
  );

  const rows = useMemo(() => {
    return (pageData?.records ?? []).map((rec, idx) => ({
      _recordId: rec.id || rec.recordId || String(idx),
      _valueLabels: rec.valueLabels ?? {},
      ...(rec.values ?? {}),
    }));
  }, [pageData]);

  const columns: ColumnsType<Record<string, unknown>> = useMemo(() => {
    const docFields = meta?.document?.fields ?? [];
    const fieldSource = docFields.length > 0 ? docFields : (meta?.fields ?? []);
    const fieldLabelMap = new Map(fieldSource.map((f) => [f.fieldId, f.label]));
    const docFieldMap = new Map(docFields.map((f) => [f.fieldId, f]));
    const {invoiceIds, attachmentIds} = collectFormSpecialFieldIds(meta?.document);
    const keys = configuredFields.length > 0 ? configuredFields : fieldSource.map((f) => f.fieldId).slice(0, 4);
    const inferredKeys =
      keys.length > 0
        ? keys
        : rows.length > 0
          ? Object.keys(rows[0])
              .filter((k) => !k.startsWith('_'))
              .slice(0, 4)
          : [];
    const baseCols: ColumnsType<Record<string, unknown>> = inferredKeys.map((fieldId) => {
      const docField = docFieldMap.get(fieldId);
      return {
        key: fieldId,
        dataIndex: fieldId,
        title: fieldLabelMap.get(fieldId) || fieldId,
        ellipsis: true,
        render: (value: unknown, record: Record<string, unknown>) => {
          if (docField?.reference && fullDescriptor) {
            return (
              <ReferenceActionsScope disabled>
                <FormReferenceValue value={value} relationId={docField.reference.relationId} presentation="label" />
              </ReferenceActionsScope>
            );
          }
          const labels = record._valueLabels as Record<string, {label?: string}> | undefined;
          if (labels?.[fieldId]?.label) return labels[fieldId].label;
          if (value == null || value === '') return '—';
          if (docField?.choices?.length) {
            const matched = docField.choices.find((c) => c.value === String(value));
            if (matched) return resolvePortalText(matched.labelLocalization, matched.label, context.locale);
          }
          if (invoiceIds.has(fieldId)) return formatInvoiceFieldSummary(value);
          if (attachmentIds.has(fieldId)) return formatAttachmentSummary(value);
          if (typeof value === 'object') {
            const obj = value as Record<string, unknown>;
            return String(obj.label ?? obj.name ?? obj.title ?? obj.value ?? JSON.stringify(value));
          }
          return String(value);
        },
      };
    });
    if (enableDetailDrawer && !context.designMode && meta?.document) {
      baseCols.push({
        key: '_actions',
        title: actionsLabel,
        width: 84,
        render: (_: unknown, record: Record<string, unknown>) => (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'view',
                sort: 0,
                icon: 'EyeOutlined',
                text: viewDetailLabel,
                onClick: () => setDetailRecordId(String(record._recordId)),
              },
            ]}
          />
        ),
      });
    }
    return baseCols;
  }, [meta, configuredFields, rows, enableDetailDrawer, fullDescriptor, context.designMode, context.locale, actionsLabel, viewDetailLabel]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="TableOutlined"
      title={title || meta?.pageName || ''}
      badge={typeof pageData?.total === 'number' ? <Tag>{pageData.total}</Tag> : undefined}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={applicationId && pageId ? () => load() : undefined}
      extraButtons={
        applicationId && pageId
          ? [
              {
                key: 'openPage',
                sort: 1,
                icon: 'ExportOutlined',
                text: context.t('portal.action.openPage', '进入台账'),
                onClick: () =>
                  context.navigate(`/app/runtime/${encodeURIComponent(applicationId)}/${encodeURIComponent(pageId)}`),
              },
            ]
          : undefined
      }
    >
      {!applicationId || !pageId ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.formListEmpty', '请在属性面板选择已发布的业务表单页面')}
        />
      ) : !canAccessPage ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={noAccessLabel} />
      ) : error ? (
        <Alert type="warning" showIcon title={error} />
      ) : (
        <ReferenceRuntimeContext.Provider value={fullDescriptor ? referenceSources : undefined}>
          <DataTable<Record<string, unknown>>
            rowKey="_recordId"
            size="small"
            loading={loading}
            columns={columns}
            dataSource={rows}
            settings={false}
            pagination={false}
            selectable={false}
            defaultOrder="provided"
            scroll={{x: 'max-content', y: 240}}
            onRow={
              enableDetailDrawer && !context.designMode && fullDescriptor
                ? (record) => ({
                    onClick: () => setDetailRecordId(String(record._recordId)),
                    style: {cursor: 'pointer'},
                  })
                : undefined
            }
          />
        </ReferenceRuntimeContext.Provider>
      )}
      {fullDescriptor && (
        <ResourceDrawer
          open={Boolean(detailRecordId)}
          placement="right"
          defaultWidth={1020}
          title={`${meta?.pageName || title} · ${context.t('portal.action.viewDetail', '详情')}`}
          onClose={() => {
            setDetailRecordId(null);
            load();
          }}
        >
          {detailRecordId && (
            <Suspense fallback={<Alert type="info" title={context.t('common.loading', '加载中...')} />}>
              <RecordTable descriptor={fullDescriptor} recordId={detailRecordId} available />
            </Suspense>
          )}
        </ResourceDrawer>
      )}
    </PortalWidgetFrame>
  );
}

function DesignerPlaceholderWidget({
  icon,
  instance,
  context,
  hint,
}: PortalWidgetRendererProps & {icon: string; hint: string}) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon(icon)}
          <span>{title}</span>
        </span>
      }
      style={{height: '100%'}}
    >
      <Typography.Text type="secondary">{hint}</Typography.Text>
    </Card>
  );
}

let builtinsRegistered = false;

/** Registers all built-in platform and declarative portal widget renderers once. */
export function ensureBuiltinPortalWidgetsRegistered() {
  if (builtinsRegistered) return;
  builtinsRegistered = true;
  registerPortalWidget('platform.welcome', WelcomePortalWidget);
  registerPortalWidget('platform.section', SectionPortalWidget);
  registerPortalWidget('content.markdown', MarkdownPortalWidget);
  registerContentPortalWidgets();
  registerPortalWidget('platform.quick-links', QuickLinksPortalWidget);
  registerPortalWidget('platform.quick-apps', QuickAppsPortalWidget);
  registerPortalWidget('attendance.quick-punch', AttendanceQuickPunchPortalWidget);
  registerPortalWidget('analytics.dashboard', AnalyticsPortalWidget);
  registerPortalWidget('analytics.widget-slice', AnalyticsPortalWidget);
  registerPortalWidget('app.form-list', FormListPortalWidget);
  registerPortalWidget('app.form-quick-create', FormQuickCreatePortalWidget);
  registerPortalWidget('app.metric-card', MetricCardPortalWidget);
  registerPortalWidget('workflow.approval-center', WorkflowApprovalCenterWidget);
  registerPortalWidget('layout.tabs', TabContainerPortalWidget);
  registerPortalWidget('ai.assistant-entry', AiAssistantEntryWidget);
  registerAiPortalWidgets();
  registerPortalWidget('content.banner-carousel', BannerCarouselPortalWidget);
  registerPortalWidget('personal.schedule-agenda', ScheduleAgendaPortalWidget);
  registerPortalWidget('contacts.team-directory', TeamDirectoryPortalWidget);
  registerPortalWidget('storage.featured-docs', FeaturedDocsPortalWidget);
  registerPortalWidget('ops.admin-health', OpsAdminHealthWidget);
  registerPortalWidget('scheduler.job-summary', SchedulerJobSummaryWidget);
  registerPortalWidget('auditing.error-alerts', AuditingErrorAlertsWidget);
  registerPortalWidget('mail.delivery-overview', MailDeliveryOverviewWidget);
  registerPortalWidget('ai.quota-usage', AiQuotaUsageWidget);
  registerPortalWidget('dna.health-summary', DnaHealthSummaryWidget);
  registerPortalWidget('plugins.status-summary', PluginsStatusSummaryWidget);
  registerPortalWidget('storage.quota-summary', StorageQuotaSummaryWidget);
  registerPortalWidget('infra.service-health', InfraServiceHealthWidget);
  registerPortalWidget('infra.service-routes', InfraServiceRoutesWidget);
  registerPortalWidget('infra.mq-overview', InfraMqOverviewWidget);
  registerPortalWidget('infra.config-changes', InfraConfigChangesWidget);
  registerPortalWidget('extension.trusted-embed', TrustedEmbedPortalWidget);
  registerPortalWidget('invoice.my_wallet', InvoiceMyWalletPortalWidget);
  registerPortalWidget('invoice.my_wallet@1', InvoiceMyWalletPortalWidget);
  registerPortalWidget('invoice.risk_alerts', InvoiceRiskAlertsPortalWidget);
  registerPortalWidget('invoice.risk_alerts@1', InvoiceRiskAlertsPortalWidget);
  registerPortalWidget('personal.overview', (props) => (
    <DesignerPlaceholderWidget
      {...props}
      icon="CheckSquareOutlined"
      hint={props.context.t('portal.preview.overview', '运行时展示当前登录人的待处理审批、发起事项与个人待办')}
    />
  ));
  registerPortalWidget('personal.notifications', StandaloneNotificationsPortalWidget);
  registerPortalWidget('platform.local-context', StandaloneLocalContextPortalWidget);
}
