import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {Alert, Empty, Skeleton, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import StatusTag, {type StatusTone} from '../StatusTag';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import type {PortalWidgetRendererProps} from './types';

interface PagedLike<T> {
  content?: T[];
  records?: T[];
  items?: T[];
  page?: {totalElements?: number};
  totalElements?: number;
  total?: number;
}

function extractList<T>(res: unknown): {items: T[]; total: number} {
  if (Array.isArray(res)) {
    return {items: res as T[], total: res.length};
  }
  if (res && typeof res === 'object') {
    const obj = res as PagedLike<T>;
    const items = Array.isArray(obj.content)
      ? obj.content
      : Array.isArray(obj.records)
        ? obj.records
        : Array.isArray(obj.items)
          ? obj.items
          : [];
    const total = obj.page?.totalElements ?? obj.totalElements ?? obj.total ?? items.length;
    return {items, total};
  }
  return {items: [], total: 0};
}

function clampLimit(raw: unknown, fallback = 6): number {
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) return fallback;
  return Math.max(1, Math.min(20, Math.round(n)));
}

function formatBytes(bytes?: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let val = bytes / 1024;
  let idx = 0;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx += 1;
  }
  return `${val.toFixed(1)} ${units[idx]}`;
}

function statusToTone(raw?: string | null): StatusTone {
  const upper = String(raw ?? '').toUpperCase();
  if (['ENABLED', 'ACTIVE', 'RUNNING', 'UP', 'HEALTHY', 'SENT', 'SUCCESS', 'COMPLETED'].includes(upper)) {
    return 'success';
  }
  if (['FAILED', 'ERROR', 'DOWN', 'UNHEALTHY', 'DISABLED', 'SUSPENDED', 'REJECTED'].includes(upper)) {
    return 'error';
  }
  if (['PAUSED', 'PENDING', 'QUEUED', 'DEGRADED', 'WARNING'].includes(upper)) {
    return 'warning';
  }
  return 'neutral';
}

interface SummaryRowItem {
  id: string;
  title: string;
  subtitle?: string | null;
  status?: string | null;
  tone?: StatusTone;
  timestamp?: string | null;
}

function OperationalSummaryWidget({
  instance,
  context,
  icon,
  designHint,
  emptyText,
  drillRoute,
  drillLabel,
  fetcher,
}: PortalWidgetRendererProps & {
  icon: string;
  designHint: string;
  emptyText: string;
  drillRoute: string;
  drillLabel: string;
  fetcher: (signal: AbortSignal, limit: number, alertsOnly: boolean) => Promise<{
    rows: SummaryRowItem[];
    total: number;
    badgeTone?: string;
  }>;
}) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const limit = clampLimit(instance.config?.limit, 6);
  const alertsOnly = Boolean(instance.config?.alertsOnly);

  const [rows, setRows] = useState<SummaryRowItem[]>([]);
  const [total, setTotal] = useState<number>(0);
  const [badgeTone, setBadgeTone] = useState<string>('default');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (context.designMode) return;
      const localController = signal ? null : new AbortController();
      const effectiveSignal = signal ?? localController!.signal;
      setLoading(true);
      setError(null);
      try {
        const result = await fetcher(effectiveSignal, limit, alertsOnly);
        if (effectiveSignal.aborted) return;
        setRows(result.rows.slice(0, limit));
        setTotal(result.total);
        setBadgeTone(result.badgeTone ?? 'default');
        setLastUpdatedAt(new Date().toISOString());
      } catch (err) {
        if (!effectiveSignal.aborted) {
          setError(resolveApiErrorMessage(err, context.t('portal.widget.loadFailed', '数据加载失败')));
          setRows([]);
        }
      } finally {
        if (!effectiveSignal.aborted) setLoading(false);
      }
    },
    [context, fetcher, limit, alertsOnly],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon={icon}
      title={title}
      badge={!context.designMode ? <Tag color={badgeTone}>{total}</Tag> : undefined}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
      extraButtons={[
        {
          key: 'drill',
          sort: 1,
          icon: 'ExportOutlined',
          text: drillLabel,
          onClick: () => context.navigate(drillRoute),
        },
      ]}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">{designHint}</Typography.Text>
      ) : error ? (
        <Alert type="warning" showIcon title={error} />
      ) : loading && rows.length === 0 ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : rows.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyText} />
      ) : (
        <div className="sp-portal-list">
          {rows.map((row) => (
            <div key={row.id} className="sp-portal-list-row">
              <div className="sp-portal-list-main">
                <div className="sp-portal-list-title">
                  <span>{row.title}</span>
                  {row.status && <StatusTag label={row.status} tone={row.tone ?? statusToTone(row.status)} />}
                </div>
                {(row.subtitle || row.timestamp) && (
                  <div className="sp-portal-list-meta">
                    {row.subtitle && <span>{row.subtitle}</span>}
                    {row.timestamp && (
                      <span>{formatTemporal(row.timestamp, {locale: context.locale, kind: 'datetime'})}</span>
                    )}
                  </div>
                )}
              </div>
            </div>
          ))}
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/** 1. Scheduler Jobs Summary (`scheduler.job-summary`) */
export function SchedulerJobSummaryWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number, alertsOnly: boolean) => {
    const res = await get<unknown>('/scheduler/jobs', {page: 0, size: limit}, {signal, notifyOnError: false});
    const {items, total} = extractList<{
      id?: string;
      name?: string;
      code?: string;
      status?: string;
      lastExecutionStatus?: string;
      cronExpression?: string;
      updatedAt?: string;
    }>(res);
    const filtered = alertsOnly
      ? items.filter((item) =>
          ['FAILED', 'ERROR', 'PAUSED'].includes(String(item.lastExecutionStatus || item.status || '').toUpperCase()),
        )
      : items;
    const hasFailed = filtered.some((item) =>
      ['FAILED', 'ERROR'].includes(String(item.lastExecutionStatus || item.status || '').toUpperCase()),
    );
    return {
      total,
      badgeTone: hasFailed ? 'error' : 'processing',
      rows: filtered.map((item, idx) => ({
        id: item.id || item.code || String(idx),
        title: item.name || item.code || `#${idx + 1}`,
        subtitle: item.cronExpression || item.code || null,
        status: item.lastExecutionStatus || item.status || 'ENABLED',
        timestamp: item.updatedAt,
      })),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="FieldTimeOutlined"
      designHint={props.context.t('portal.widget.schedulerDesignHint', '运行时按权限展示定时调度任务状态与最近执行结果')}
      emptyText={props.context.t('portal.widget.schedulerEmpty', '暂无定时调度任务')}
      drillRoute="/scheduler/jobs"
      drillLabel={props.context.t('portal.widget.openScheduler', '调度中心')}
      fetcher={fetcher}
    />
  );
}

/** 2. Error Audit Alerts (`auditing.error-alerts`) */
export function AuditingErrorAlertsWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number) => {
    const res = await get<unknown>(
      '/auditing/logging/error-logs',
      {page: 0, size: limit},
      {signal, notifyOnError: false},
    );
    const {items, total} = extractList<{
      id?: string;
      message?: string;
      errorMessage?: string;
      path?: string;
      requestUri?: string;
      level?: string;
      createdAt?: string;
    }>(res);
    return {
      total,
      badgeTone: total > 0 ? 'error' : 'success',
      rows: items.map((item, idx) => ({
        id: item.id || String(idx),
        title: item.message || item.errorMessage || item.path || item.requestUri || 'Error',
        subtitle: item.path || item.requestUri || null,
        status: item.level || 'ERROR',
        tone: 'error' as StatusTone,
        timestamp: item.createdAt,
      })),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="AlertOutlined"
      designHint={props.context.t('portal.widget.errorAlertsDesignHint', '运行时汇总近期系统异常与错误审计日志')}
      emptyText={props.context.t('portal.widget.errorAlertsEmpty', '近期无异常告警')}
      drillRoute="/monitoring/error-log"
      drillLabel={props.context.t('portal.widget.openErrorLogs', '异常日志')}
      fetcher={fetcher}
    />
  );
}

/** 3. Mail Delivery Overview (`mail.delivery-overview`) */
export function MailDeliveryOverviewWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number, alertsOnly: boolean) => {
    const res = await get<unknown>('/common/mail/messages', {page: 0, size: limit}, {signal, notifyOnError: false});
    const {items, total} = extractList<{
      id?: string;
      subject?: string;
      recipients?: string;
      status?: string;
      sentAt?: string;
      createdAt?: string;
    }>(res);
    const filtered = alertsOnly
      ? items.filter((item) => ['FAILED', 'ERROR'].includes(String(item.status || '').toUpperCase()))
      : items;
    const hasFailed = filtered.some((item) => ['FAILED', 'ERROR'].includes(String(item.status || '').toUpperCase()));
    return {
      total,
      badgeTone: hasFailed ? 'warning' : 'success',
      rows: filtered.map((item, idx) => ({
        id: item.id || String(idx),
        title: item.subject || `#${idx + 1}`,
        subtitle: item.recipients || null,
        status: item.status || 'SENT',
        timestamp: item.sentAt || item.createdAt,
      })),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="MailOutlined"
      designHint={props.context.t('portal.widget.mailDesignHint', '运行时汇总邮件发送状态与投递异常记录')}
      emptyText={props.context.t('portal.widget.mailEmpty', '暂无邮件投递记录')}
      drillRoute="/system/mail/messages"
      drillLabel={props.context.t('portal.widget.openMail', '邮件记录')}
      fetcher={fetcher}
    />
  );
}

/** 4. AI Quota & Usage (`ai.quota-usage`) */
export function AiQuotaUsageWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number) => {
    const res = await get<unknown>(
      '/ai/workbench/billing/quotas/page',
      {page: 0, size: limit},
      {signal, notifyOnError: false},
    );
    const {items, total} = extractList<{
      id?: string;
      name?: string;
      modelCode?: string;
      scopeType?: string;
      status?: string;
      usedTokens?: number;
      tokenLimit?: number;
      updatedAt?: string;
    }>(res);
    return {
      total,
      badgeTone: 'blue',
      rows: items.map((item, idx) => {
        const usage =
          item.usedTokens != null && item.tokenLimit != null
            ? `${item.usedTokens.toLocaleString()} / ${item.tokenLimit.toLocaleString()} tokens`
            : item.scopeType || null;
        return {
          id: item.id || String(idx),
          title: item.name || item.modelCode || `#${idx + 1}`,
          subtitle: usage,
          status: item.status || 'ACTIVE',
          timestamp: item.updatedAt,
        };
      }),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="ThunderboltOutlined"
      designHint={props.context.t('portal.widget.aiQuotaDesignHint', '运行时汇总当前工作空间 AI Token 配额与调用消耗')}
      emptyText={props.context.t('portal.widget.aiQuotaEmpty', '暂无 AI 配额记录')}
      drillRoute="/ai/workbench/quotas"
      drillLabel={props.context.t('portal.widget.openAiQuotas', '配额管理')}
      fetcher={fetcher}
    />
  );
}

/** 5. DNA Data Source Health (`dna.health-summary`) */
export function DnaHealthSummaryWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number, alertsOnly: boolean) => {
    const res = await get<unknown>('/dna/platform/dna/data-sources/health', undefined, {signal, notifyOnError: false});
    const {items, total} = extractList<{
      id?: string;
      dataSourceId?: string;
      name?: string;
      code?: string;
      status?: string;
      healthy?: boolean;
      latencyMs?: number;
      checkedAt?: string;
    }>(res);
    const normalized = items.map((item, idx) => {
      const statusText = item.status || (item.healthy === false ? 'DOWN' : 'UP');
      return {
        id: item.id || item.dataSourceId || item.code || String(idx),
        title: item.name || item.code || `#${idx + 1}`,
        subtitle: item.latencyMs != null ? `${item.latencyMs} ms` : item.code || null,
        status: statusText,
        timestamp: item.checkedAt,
      };
    });
    const filtered = alertsOnly
      ? normalized.filter((item) => statusToTone(item.status) !== 'success')
      : normalized;
    const hasUnhealthy = filtered.some((item) => statusToTone(item.status) === 'error');
    return {
      total,
      badgeTone: hasUnhealthy ? 'error' : 'success',
      rows: filtered.slice(0, limit),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="DatabaseOutlined"
      designHint={props.context.t('portal.widget.dnaHealthDesignHint', '运行时监测全部已注册数据源的连接健康与延迟')}
      emptyText={props.context.t('portal.widget.dnaHealthEmpty', '暂无数据源健康记录')}
      drillRoute="/dna/health"
      drillLabel={props.context.t('portal.widget.openDnaHealth', '数据源监控')}
      fetcher={fetcher}
    />
  );
}

/** 6. Plugin Ecosystem Status (`plugins.status-summary`) */
export function PluginsStatusSummaryWidget(props: PortalWidgetRendererProps) {
  const hasTenantCatalog = props.context.routes.some((route) => route.path === '/plugins/center');
  const hasPlatformCatalog = props.context.routes.some((route) => route.path === '/plugins/governance');
  const endpoint = hasTenantCatalog
    ? '/common/plugins/tenant/catalog'
    : '/common/plugins/platform/catalog';
  const drillRoute = hasTenantCatalog
    ? '/plugins/center'
    : hasPlatformCatalog
      ? '/plugins/governance'
      : '/plugins/center';

  const fetcher = useCallback(async (signal: AbortSignal, limit: number, alertsOnly: boolean) => {
    const res = await get<unknown>(endpoint, undefined, {signal, notifyOnError: false});
    const {items, total} = extractList<{
      pluginId?: string;
      name?: string;
      currentVersion?: string;
      version?: string;
      activationStatus?: string;
      platformStatus?: string;
      tier?: string;
    }>(res);
    const normalized = items.map((item, idx) => {
      const st = item.activationStatus || item.platformStatus || 'ENABLED';
      return {
        id: item.pluginId || String(idx),
        title: item.name || item.pluginId || `#${idx + 1}`,
        subtitle: [item.currentVersion || item.version, item.tier].filter(Boolean).join(' · ') || null,
        status: st,
      };
    });
    const filtered = alertsOnly
      ? normalized.filter((item) => statusToTone(item.status) !== 'success')
      : normalized;
    return {
      total,
      badgeTone: 'geekblue',
      rows: filtered.slice(0, limit),
    };
  }, [endpoint]);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="ApiOutlined"
      designHint={props.context.t('portal.widget.pluginsDesignHint', '运行时汇总当前工作空间已安装与启用的插件状态')}
      emptyText={props.context.t('portal.widget.pluginsEmpty', '暂无插件记录')}
      drillRoute={drillRoute}
      drillLabel={props.context.t('portal.widget.openPlugins', '插件中心')}
      fetcher={fetcher}
    />
  );
}

/** 7. Object Storage Quota & Usage (`storage.quota-summary`) */
export function StorageQuotaSummaryWidget(props: PortalWidgetRendererProps) {
  const hasQuotaRoute = props.context.routes.some((route) => route.path === '/platform/storage-quotas');
  const hasSystemStorageRoute = props.context.routes.some((route) => route.path === '/system/object-storage');
  const endpoint = hasQuotaRoute
    ? '/common/platform/object-storage/quotas'
    : '/common/platform/object-storage/objects';
  const drillRoute = hasQuotaRoute
    ? '/platform/storage-quotas'
    : hasSystemStorageRoute
      ? '/system/object-storage'
      : '/workspace/object-storage';

  const fetcher = useCallback(async (signal: AbortSignal, limit: number) => {
    const res = await get<unknown>(endpoint, {page: 0, size: limit}, {signal, notifyOnError: false});
    const {items, total} = extractList<{
      id?: string;
      tenantName?: string;
      originalFilename?: string;
      objectKey?: string;
      usedBytes?: number;
      quotaBytes?: number;
      contentLength?: number;
      status?: string;
      updatedAt?: string;
      createdAt?: string;
    }>(res);
    return {
      total,
      badgeTone: 'cyan',
      rows: items.map((item, idx) => ({
        id: item.id || item.objectKey || String(idx),
        title: item.tenantName || item.originalFilename || item.objectKey || `#${idx + 1}`,
        subtitle:
          item.usedBytes != null
            ? `${formatBytes(item.usedBytes)} / ${formatBytes(item.quotaBytes)}`
            : formatBytes(item.contentLength),
        status: item.status || 'ACTIVE',
        timestamp: item.updatedAt || item.createdAt,
      })),
    };
  }, [endpoint]);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="CloudServerOutlined"
      designHint={props.context.t('portal.widget.storageDesignHint', '运行时展示对象存储容量配额水位与近期文件对象')}
      emptyText={props.context.t('portal.widget.storageEmpty', '暂无对象存储记录')}
      drillRoute={drillRoute}
      drillLabel={props.context.t('portal.widget.openStorage', '对象存储')}
      fetcher={fetcher}
    />
  );
}

/** Standalone runtime fallback for `personal.notifications` outside Host Home slots. */
export function StandaloneNotificationsPortalWidget(props: PortalWidgetRendererProps) {
  const fetcher = useCallback(async (signal: AbortSignal, limit: number) => {
    const res = await get<unknown>(
      '/common/personal/messages',
      {page: 0, size: limit},
      {signal, notifyOnError: false},
    );
    const {items, total} = extractList<{
      id?: string;
      title?: string;
      subject?: string;
      status?: string;
      read?: boolean;
      createdAt?: string;
    }>(res);
    return {
      total,
      badgeTone: total > 0 ? 'processing' : 'default',
      rows: items.map((item, idx) => ({
        id: item.id || String(idx),
        title: item.title || item.subject || `#${idx + 1}`,
        status: item.status || (item.read ? 'READ' : 'UNREAD'),
        tone: (item.read ? 'neutral' : 'processing') as StatusTone,
        timestamp: item.createdAt,
      })),
    };
  }, []);

  return (
    <OperationalSummaryWidget
      {...props}
      icon="BellOutlined"
      designHint={props.context.t('portal.preview.notifications', '运行时展示实时未读消息收件箱与公告列表')}
      emptyText={props.context.t('portal.widget.notificationsEmpty', '暂无通知消息')}
      drillRoute="/my/messages"
      drillLabel={props.context.t('home.viewAll', '查看全部')}
      fetcher={fetcher}
    />
  );
}

/** Standalone runtime fallback for `platform.local-context` outside Host Home slots. */
export function StandaloneLocalContextPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const [now, setNow] = useState(() => new Date());

  useEffect(() => {
    if (context.designMode) return;
    const timer = window.setInterval(() => setNow(new Date()), 60_000);
    return () => window.clearInterval(timer);
  }, [context.designMode]);

  const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  return (
    <PortalWidgetFrame instance={instance} context={context} icon="CalendarOutlined" title={title}>
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.preview.localContext', '运行时展示企业工作日历、节假日状态与当前时区时钟')}
        </Typography.Text>
      ) : (
        <Space orientation="vertical" size={6} style={{width: '100%'}}>
          <Typography.Title level={3} style={{margin: 0}}>
            {formatTemporal(now.toISOString(), {locale: context.locale, kind: 'datetime'})}
          </Typography.Title>
          <Typography.Text type="secondary">{timeZone}</Typography.Text>
        </Space>
      )}
    </PortalWidgetFrame>
  );
}
