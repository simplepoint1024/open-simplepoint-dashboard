import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {Alert, Empty, Skeleton, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import StatusTag, {type StatusTone} from '../StatusTag';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import type {PortalWidgetRendererProps} from './types';

interface InfraServiceSummary {
  serviceId: string;
  healthStatus: string;
  healthyInstances: number;
  totalInstances: number;
  rpcCapabilityCount: number;
  providerType: string;
}

interface InfraBrokerOverview {
  providerCode: string;
  providerType: string;
  status: string;
  clusterName: string;
  queueCount: number;
  consumerCount: number;
  messagesReady: number;
  messagesUnacknowledged: number;
}

interface InfraEventLedgerSummary {
  tablesAvailable: boolean;
  outboxPending: number;
  outboxDead: number;
  inboxPending: number;
  inboxDead: number;
  quarantineCount: number;
}

interface InfraConfigRevisionItem {
  id: string;
  providerCode: string;
  namespace: string;
  groupName: string;
  dataId: string;
  versionNo: number;
  action: string;
  operatorName?: string | null;
  createdAt?: string | null;
}

interface InfraSnapshotResponse {
  totalServices: number;
  healthyServices: number;
  totalInstances: number;
  healthyInstances: number;
  rpcRouteCount: number;
  httpRouteCount: number;
  gatewayRouteCount: number;
  rpcTotalCalls: number;
  rpcFailedCalls: number;
  brokerOverview?: InfraBrokerOverview | null;
  eventLedger?: InfraEventLedgerSummary | null;
  recentConfigChangeCount: number;
  recentConfigChanges?: InfraConfigRevisionItem[];
  services?: InfraServiceSummary[];
  collectedAt?: string | null;
}

function healthTone(status?: string | null): StatusTone {
  const upper = String(status ?? '').toUpperCase();
  if (upper === 'UP') return 'success';
  if (upper === 'DOWN') return 'error';
  if (upper === 'DEGRADED') return 'warning';
  return 'neutral';
}

function clampMax(raw: unknown, fallback: number): number {
  const num = Number(raw);
  if (!Number.isFinite(num) || num <= 0) return fallback;
  return Math.max(1, Math.min(20, Math.round(num)));
}

function useInfraSnapshot(designMode: boolean, tenantId?: string | null, fallbackError = '系统监控数据暂不可用') {
  const [data, setData] = useState<InfraSnapshotResponse | null>(null);
  const [loading, setLoading] = useState(!designMode);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    (signal?: AbortSignal) => {
      if (designMode) return;
      setLoading(true);
      setError(null);
      get<InfraSnapshotResponse>('/auditing/infra/snapshot', undefined, {signal, notifyOnError: false})
        .then((res) => {
          if (!signal?.aborted) {
            setData(res);
            setLastUpdatedAt(res?.collectedAt ?? new Date().toISOString());
          }
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setError(resolveApiErrorMessage(err, fallbackError));
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [designMode, fallbackError],
  );

  useEffect(() => {
    if (designMode) return;
    const controller = new AbortController();
    load(controller.signal);
    return () => controller.abort();
  }, [designMode, tenantId, load]);

  return {data, loading, error, lastUpdatedAt, reload: () => load()};
}

/** SYSTEM widget: live service & instance health summary (`infra.service-health`). */
export function InfraServiceHealthWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const maxItems = clampMax(instance.config?.maxItems, 6);
  const onlyUnhealthy = Boolean(instance.config?.onlyUnhealthy);
  const state = useInfraSnapshot(
    context.designMode,
    context.tenantId,
    context.t('portal.widget.noAccess', '当前账号无权查看服务监控数据'),
  );
  const services = (state.data?.services ?? [])
    .filter((svc) => !onlyUnhealthy || svc.healthStatus !== 'UP')
    .slice(0, maxItems);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="CloudServerOutlined"
      title={title}
      badge={
        state.data ? (
          <Tag color={state.data.healthyServices === state.data.totalServices ? 'success' : 'warning'}>
            {state.data.healthyServices}/{state.data.totalServices}
          </Tag>
        ) : undefined
      }
      loading={state.loading}
      lastUpdatedAt={state.lastUpdatedAt}
      onRefresh={context.designMode ? undefined : state.reload}
      extraButtons={[
        {
          key: 'openServices',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('infra.cockpit.goServices', '服务监控'),
          onClick: () => context.navigate('/monitoring/services'),
        },
      ]}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.designer.preview', '运行时实时展示注册中心微服务健康与异常告警')}
        </Typography.Text>
      ) : state.loading && !state.data ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : state.error ? (
        <Alert type="warning" showIcon title={state.error} />
      ) : services.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('infra.common.empty', '暂无服务实例')} />
      ) : (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {services.map((svc) => (
            <div key={svc.serviceId} style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8}}>
              <div>
                <Typography.Text strong>{svc.serviceId}</Typography.Text>
                <Typography.Text type="secondary" style={{marginLeft: 8, fontSize: 12}}>
                  {svc.healthyInstances}/{svc.totalInstances} · RPC {svc.rpcCapabilityCount}
                </Typography.Text>
              </div>
              <StatusTag tone={healthTone(svc.healthStatus)} label={svc.healthStatus} />
            </div>
          ))}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}

/** SYSTEM widget: 3-layer service-held routes & RPC metrics (`infra.service-routes`). */
export function InfraServiceRoutesWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const showRpcMetrics = instance.config?.showRpcMetrics !== false;
  const state = useInfraSnapshot(
    context.designMode,
    context.tenantId,
    context.t('portal.widget.noAccess', '当前账号无权查看服务路由数据'),
  );
  const totalRoutes = state.data
    ? state.data.rpcRouteCount + state.data.httpRouteCount + state.data.gatewayRouteCount
    : 0;

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="BranchesOutlined"
      title={title}
      badge={state.data ? <Tag color="blue">{totalRoutes}</Tag> : undefined}
      loading={state.loading}
      lastUpdatedAt={state.lastUpdatedAt}
      onRefresh={context.designMode ? undefined : state.reload}
      extraButtons={[
        {
          key: 'openRoutes',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('infra.cockpit.goRoutes', '服务路由'),
          onClick: () => context.navigate('/monitoring/service-routes'),
        },
      ]}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.designer.preview', '运行时实时展示 RPC / HTTP / Gateway 三层路由与调用统计')}
        </Typography.Text>
      ) : state.loading && !state.data ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : state.error ? (
        <Alert type="warning" showIcon title={state.error} />
      ) : state.data ? (
        <Space orientation="vertical" size={10} style={{width: '100%'}}>
          <Space wrap size={8}>
            <Tag color="geekblue">RPC: {state.data.rpcRouteCount}</Tag>
            <Tag color="cyan">HTTP: {state.data.httpRouteCount}</Tag>
            <Tag color="purple">Gateway: {state.data.gatewayRouteCount}</Tag>
          </Space>
          {showRpcMetrics && (
            <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
              <Typography.Text type="secondary">{context.t('infra.cockpit.rpcCalls', 'RPC 调用 / 失败')}</Typography.Text>
              <Space size={8}>
                <Typography.Text strong>{state.data.rpcTotalCalls}</Typography.Text>
                <StatusTag
                  tone={state.data.rpcFailedCalls > 0 ? 'error' : 'success'}
                  label={`${state.data.rpcFailedCalls}`}
                />
              </Space>
            </div>
          )}
        </Space>
      ) : (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
      )}
    </PortalWidgetFrame>
  );
}

/** SYSTEM widget: MQ backlog & platform durable Outbox/Inbox events (`infra.mq-overview`). */
export function InfraMqOverviewWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const showEventLedger = instance.config?.showEventLedger !== false;
  const state = useInfraSnapshot(
    context.designMode,
    context.tenantId,
    context.t('portal.widget.noAccess', '当前账号无权查看消息队列监控数据'),
  );
  const broker = state.data?.brokerOverview;
  const ledger = state.data?.eventLedger;
  const deadCount = (ledger?.outboxDead ?? 0) + (ledger?.inboxDead ?? 0);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="ClusterOutlined"
      title={title}
      badge={broker ? <StatusTag tone={healthTone(broker.status)} label={broker.status} /> : undefined}
      loading={state.loading}
      lastUpdatedAt={state.lastUpdatedAt}
      onRefresh={context.designMode ? undefined : state.reload}
      extraButtons={[
        {
          key: 'openMq',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('infra.cockpit.goMq', '消息队列'),
          onClick: () => context.navigate('/monitoring/mq'),
        },
      ]}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.designer.preview', '运行时实时展示消息队列积压与 Outbox/Inbox 死信任务')}
        </Typography.Text>
      ) : state.loading && !state.data ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : state.error ? (
        <Alert type="warning" showIcon title={state.error} />
      ) : state.data ? (
        <Space orientation="vertical" size={10} style={{width: '100%'}}>
          {broker && (
            <Space wrap size={8}>
              <Tag color="blue">{broker.providerType}</Tag>
              <Tag>{`${context.t('infra.mq.messagesReady', '就绪')}: ${broker.messagesReady}`}</Tag>
              <Tag>{`${context.t('infra.mq.messagesUnacked', '未确认')}: ${broker.messagesUnacknowledged}`}</Tag>
              <Tag>{`${context.t('infra.mq.consumers', '消费者')}: ${broker.consumerCount}`}</Tag>
            </Space>
          )}
          {showEventLedger && ledger && (
            <Space wrap size={8}>
              <StatusTag
                tone={deadCount > 0 ? 'error' : 'success'}
                label={`${context.t('infra.cockpit.deadEvents', '死信')}: ${deadCount}`}
              />
              <Tag>{`Outbox: ${ledger.outboxPending}`}</Tag>
              <Tag>{`Inbox: ${ledger.inboxPending}`}</Tag>
              <Tag color={ledger.quarantineCount > 0 ? 'warning' : 'default'}>
                {`${context.t('infra.mq.tab.quarantine', '隔离')}: ${ledger.quarantineCount}`}
              </Tag>
            </Space>
          )}
        </Space>
      ) : (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
      )}
    </PortalWidgetFrame>
  );
}

/** SYSTEM widget: recent config center changes & rollback feed (`infra.config-changes`). */
export function InfraConfigChangesWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const maxItems = clampMax(instance.config?.maxItems, 5);
  const state = useInfraSnapshot(
    context.designMode,
    context.tenantId,
    context.t('portal.widget.noAccess', '当前账号无权查看配置中心变更'),
  );
  const changes = (state.data?.recentConfigChanges ?? []).slice(0, maxItems);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="SlidersOutlined"
      title={title}
      badge={state.data ? <Tag>{state.data.recentConfigChangeCount}</Tag> : undefined}
      loading={state.loading}
      lastUpdatedAt={state.lastUpdatedAt}
      onRefresh={context.designMode ? undefined : state.reload}
      extraButtons={[
        {
          key: 'openConfig',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('infra.cockpit.goConfig', '配置中心'),
          onClick: () => context.navigate('/monitoring/config-center'),
        },
      ]}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.designer.preview', '运行时实时展示配置中心近期发布、回滚与删除审计记录')}
        </Typography.Text>
      ) : state.loading && !state.data ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : state.error ? (
        <Alert type="warning" showIcon title={state.error} />
      ) : changes.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('infra.common.empty', '暂无近期变更')} />
      ) : (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {changes.map((rev) => (
            <div key={rev.id} style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8}}>
              <div style={{minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'}}>
                <Tag color={rev.action === 'DELETE' ? 'error' : rev.action === 'ROLLBACK' ? 'warning' : 'blue'}>
                  {rev.action}
                </Tag>
                <Typography.Text strong>{`${rev.namespace}/${rev.groupName}/${rev.dataId}`}</Typography.Text>
                <Typography.Text type="secondary" style={{marginLeft: 6, fontSize: 12}}>
                  {`v${rev.versionNo}`}
                </Typography.Text>
              </div>
              <Typography.Text type="secondary" style={{fontSize: 12, flexShrink: 0}}>
                {rev.createdAt ? formatTemporal(rev.createdAt, {locale: context.locale, kind: 'datetime'}) : '—'}
              </Typography.Text>
            </div>
          ))}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}
