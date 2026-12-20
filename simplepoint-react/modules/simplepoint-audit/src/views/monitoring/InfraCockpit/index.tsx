import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Card, Descriptions, Empty, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  evaluateInfraAlerts,
  fetchInfraSnapshot,
  type ConfigRevisionItem,
  type InfraMonitoringSnapshot,
  type ServiceSummaryRow,
} from '@/api/infra';
import {HealthBadge, useInfraPageContext} from '../infraShared';
import '../infra.css';
import AlertEventsDrawer from './AlertEventsDrawer';
import AlertRulesDrawer from './AlertRulesDrawer';
import InfraTrendsCard from './InfraTrendsCard';

function navigateTo(path: string) {
  window.location.hash = `#${path}`;
}

export default function InfraCockpitPage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedInfraCockpitPage key={scopeKey} />;
}

function ScopedInfraCockpitPage() {
  const {t, capabilities, formatTime} = useInfraPageContext();
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const snapshotAbortRef = useRef<AbortController | null>(null);
  const [snapshot, setSnapshot] = useState<InfraMonitoringSnapshot | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [evaluating, setEvaluating] = useState(false);
  const [refreshToken, setRefreshToken] = useState(0);
  const [rulesDrawerOpen, setRulesDrawerOpen] = useState(false);
  const [eventsDrawerOpen, setEventsDrawerOpen] = useState(false);

  const load = useCallback(
    (externalSignal?: AbortSignal) => {
      snapshotAbortRef.current?.abort();
      const controller = externalSignal ? null : new AbortController();
      if (controller) {
        snapshotAbortRef.current = controller;
      }
      const signal = externalSignal ?? controller?.signal;
      setLoading(true);
      setError(null);
      fetchInfraSnapshot(signal)
        .then((res) => {
          if (!signal?.aborted) setSnapshot(res);
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '数据加载失败，请重试')));
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [t],
  );

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    load(controller.signal);
    return () => {
      controller.abort();
      snapshotAbortRef.current?.abort();
    };
  }, [active, load]);

  const handleEvaluateNow = useCallback(async () => {
    setEvaluating(true);
    try {
      const summary = await evaluateInfraAlerts();
      message.success(
        `${t('infra.alert.evaluateSuccess', '已完成采集与告警评估')}：` +
          `${t('infra.alert.evaluatedRules', '规则')} ${summary.evaluatedRules}，` +
          `${t('infra.alert.firedCount', '触发')} ${summary.firedCount}，` +
          `${t('infra.alert.resolvedCount', '恢复')} ${summary.resolvedCount}`,
      );
      load();
      setRefreshToken((prev) => prev + 1);
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('infra.alert.evaluateFailed', '采集与告警评估失败')));
    } finally {
      setEvaluating(false);
    }
  }, [load, message, t]);

  const handleRefreshAll = useCallback(() => {
    load();
    setRefreshToken((prev) => prev + 1);
  }, [load]);

  const quickNavButtons = useMemo<TableButtonProps[]>(() => {
    const list: TableButtonProps[] = [
      {
        key: 'refresh',
        sort: 0,
        icon: 'ReloadOutlined',
        text: t('infra.common.refresh', '刷新'),
        loading,
        onClick: handleRefreshAll,
      },
      {
        key: 'alert-rules',
        sort: 1,
        icon: 'ControlOutlined',
        text: t('infra.cockpit.alertRules', '告警规则管理'),
        disabled: !selected,
        onClick: () => setRulesDrawerOpen(true),
      },
      {
        key: 'alert-events',
        sort: 2,
        icon: 'BellOutlined',
        text: t('infra.cockpit.alertEvents', '告警事件记录'),
        disabled: !selected,
        onClick: () => setEventsDrawerOpen(true),
      },
    ];
    if (capabilities.canViewServices) {
      list.push({
        key: 'services',
        sort: 3,
        icon: 'CloudServerOutlined',
        text: t('infra.cockpit.goServices', '进入服务监控'),
        onClick: () => navigateTo('/monitoring/services'),
      });
    }
    if (capabilities.canViewRoutes) {
      list.push({
        key: 'routes',
        sort: 4,
        icon: 'BranchesOutlined',
        text: t('infra.cockpit.goRoutes', '进入服务路由'),
        onClick: () => navigateTo('/monitoring/service-routes'),
      });
    }
    if (capabilities.canViewMq) {
      list.push({
        key: 'mq',
        sort: 5,
        icon: 'ClusterOutlined',
        text: t('infra.cockpit.goMq', '进入消息队列'),
        onClick: () => navigateTo('/monitoring/mq'),
      });
    }
    if (capabilities.canViewConfig) {
      list.push({
        key: 'config',
        sort: 6,
        icon: 'SlidersOutlined',
        text: t('infra.cockpit.goConfig', '进入配置中心'),
        onClick: () => navigateTo('/monitoring/config-center'),
      });
    }
    if (capabilities.canViewProviders) {
      list.push({
        key: 'providers',
        sort: 7,
        icon: 'ApiOutlined',
        text: t('infra.cockpit.goProviders', '管理中间件连接器'),
        onClick: () => navigateTo('/monitoring/infra-providers'),
      });
    }
    return list;
  }, [capabilities, handleRefreshAll, loading, selected, t]);

  const serviceColumns = useMemo<ColumnsType<ServiceSummaryRow>>(
    () => [
      {title: t('infra.service.serviceId', '服务标识'), dataIndex: 'serviceId', key: 'serviceId'},
      {
        title: t('infra.service.healthStatus', '健康状态'),
        dataIndex: 'healthStatus',
        key: 'healthStatus',
        width: 110,
        render: (val: string) => <HealthBadge status={val} />,
      },
      {
        title: t('infra.service.healthyInstances', '健康实例'),
        key: 'instances',
        width: 120,
        render: (_, row) => `${row.healthyInstances} / ${row.totalInstances}`,
      },
      {
        title: t('infra.service.rpcCapabilityCount', 'RPC 能力数'),
        dataIndex: 'rpcCapabilityCount',
        key: 'rpcCapabilityCount',
        width: 110,
      },
    ],
    [t],
  );

  const configColumns = useMemo<ColumnsType<ConfigRevisionItem>>(
    () => [
      {
        title: t('infra.config.dataId', '配置键'),
        key: 'coord',
        render: (_, row) => `${row.namespace}/${row.groupName}/${row.dataId}`,
      },
      {
        title: t('infra.config.versionNo', '版本'),
        dataIndex: 'versionNo',
        key: 'versionNo',
        width: 80,
        render: (val: number) => <Tag>{`v${val}`}</Tag>,
      },
      {
        title: t('infra.config.revisionAction', '动作'),
        dataIndex: 'action',
        key: 'action',
        width: 100,
        render: (val: string) => (
          <Tag color={val === 'DELETE' ? 'error' : val === 'ROLLBACK' ? 'warning' : 'blue'}>{val}</Tag>
        ),
      },
      {
        title: t('infra.common.createdAt', '时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (val: string) => formatTime(val),
      },
    ],
    [formatTime, t],
  );

  const deadEvents = (snapshot?.eventLedger.outboxDead ?? 0) + (snapshot?.eventLedger.inboxDead ?? 0);
  const totalRoutes = snapshot ? snapshot.rpcRouteCount + snapshot.httpRouteCount + snapshot.gatewayRouteCount : 0;

  return (
    <div className="infra-bounded-page" style={{overflowY: 'auto', padding: 4}}>
      <Card
        size="small"
        title={t('infra.cockpit.title', '系统运维与服务监控驾驶舱')}
        extra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={quickNavButtons} />}
      >
        {error && <Alert type="error" showIcon title={error} style={{marginBottom: 12}} />}
        <Spin spinning={loading}>
          {snapshot ? (
            <Descriptions size="small" column={{xs: 1, sm: 2, md: 4}} bordered>
              <Descriptions.Item label={t('infra.cockpit.healthyServices', '健康服务')}>
                <Typography.Text strong>{`${snapshot.healthyServices} / ${snapshot.totalServices}`}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.healthyInstances', '健康实例')}>
                <Typography.Text strong>{`${snapshot.healthyInstances} / ${snapshot.totalInstances}`}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.totalRoutes', '服务持有路由')}>
                <Space size={6} wrap>
                  <Typography.Text strong>{totalRoutes}</Typography.Text>
                  <Tag color="geekblue">{`RPC ${snapshot.rpcRouteCount}`}</Tag>
                  <Tag color="cyan">{`HTTP ${snapshot.httpRouteCount}`}</Tag>
                  <Tag color="purple">{`GW ${snapshot.gatewayRouteCount}`}</Tag>
                </Space>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.rpcCalls', 'RPC 调用 / 失败')}>
                <Space size={8}>
                  <Typography.Text strong>{snapshot.rpcTotalCalls}</Typography.Text>
                  <StatusTag
                    tone={snapshot.rpcFailedCalls > 0 ? 'error' : 'success'}
                    label={`${snapshot.rpcFailedCalls}`}
                  />
                </Space>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.mqBacklog', 'MQ 就绪 / 未确认')}>
                <Space size={8}>
                  <HealthBadge status={snapshot.brokerOverview.status} />
                  <span>{`${snapshot.brokerOverview.messagesReady} / ${snapshot.brokerOverview.messagesUnacknowledged}`}</span>
                </Space>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.deadEvents', '死信 / 隔离事件')}>
                <Space size={8}>
                  <StatusTag tone={deadEvents > 0 ? 'error' : 'success'} label={`${deadEvents}`} />
                  <Tag color={snapshot.eventLedger.quarantineCount > 0 ? 'warning' : 'default'}>
                    {`${snapshot.eventLedger.quarantineCount}`}
                  </Tag>
                </Space>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.recentConfigChanges', '近期配置变更')}>
                <Typography.Text strong>{snapshot.recentConfigChangeCount}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('infra.cockpit.collectedAt', '采集时间')}>
                {formatTime(snapshot.collectedAt)}
              </Descriptions.Item>
            </Descriptions>
          ) : (
            !loading && <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
          )}
        </Spin>
      </Card>

      <InfraTrendsCard
        t={t}
        active={active}
        selected={selected}
        canEvaluate={capabilities.canManageProviders}
        evaluating={evaluating}
        refreshToken={refreshToken}
        formatTime={formatTime}
        onEvaluateNow={handleEvaluateNow}
      />

      {snapshot && (
        <div className="infra-cockpit-grid">
          <Card size="small" title={t('infra.cockpit.section.services', '微服务实例健康')}>
            <DataTable<ServiceSummaryRow>
              rowKey="serviceId"
              size="small"
              settings={false}
              selectable={false}
              pagination={false}
              defaultOrder="provided"
              dataSource={snapshot.services}
              columns={serviceColumns}
              scroll={{x: 'max-content', y: 260}}
            />
          </Card>

          <Card size="small" title={t('infra.cockpit.section.config', '近期配置中心变更')}>
            <DataTable<ConfigRevisionItem>
              rowKey="id"
              size="small"
              settings={false}
              selectable={false}
              pagination={false}
              defaultOrder="provided"
              dataSource={snapshot.recentConfigChanges}
              columns={configColumns}
              scroll={{x: 'max-content', y: 260}}
            />
          </Card>
        </div>
      )}

      <AlertRulesDrawer
        open={rulesDrawerOpen && selected}
        onClose={() => setRulesDrawerOpen(false)}
        t={t}
        canManage={capabilities.canManageProviders}
        evaluating={evaluating}
        refreshToken={refreshToken}
        formatTime={formatTime}
        onEvaluateNow={handleEvaluateNow}
      />

      <AlertEventsDrawer
        open={eventsDrawerOpen && selected}
        onClose={() => setEventsDrawerOpen(false)}
        t={t}
        canManage={capabilities.canManageProviders}
        evaluating={evaluating}
        refreshToken={refreshToken}
        formatTime={formatTime}
        onEvaluateNow={handleEvaluateNow}
      />
    </div>
  );
}
