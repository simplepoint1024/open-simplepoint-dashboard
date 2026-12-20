import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, Descriptions, Empty, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  fetchServiceInstances,
  INFRA_BASE,
  probeServiceInstanceMetrics,
  type ServiceInstanceMetrics,
  type ServiceInstanceRow,
  type ServiceSummaryRow,
} from '@/api/infra';
import {HealthBadge, useInfraPageContext} from '../infraShared';
import '../infra.css';

export default function ServicesPage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedServicesPage key={scopeKey} />;
}

function ScopedServicesPage() {
  const {t, formatTime} = useInfraPageContext();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<ServiceSummaryRow>(`${INFRA_BASE}/services`, active);

  const [inspectService, setInspectService] = useState<ServiceSummaryRow | null>(null);
  const [instances, setInstances] = useState<ServiceInstanceRow[]>([]);
  const [instancesLoading, setInstancesLoading] = useState(false);
  const [instancesError, setInstancesError] = useState<string | null>(null);
  const [metrics, setMetrics] = useState<ServiceInstanceMetrics | null>(null);
  const [metricsLoading, setMetricsLoading] = useState(false);
  const [metricsError, setMetricsError] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  useEffect(() => () => abortRef.current?.abort(), []);

  const openInspector = useCallback(
    (service: ServiceSummaryRow) => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      setInspectService(service);
      setInstances(service.instances ?? []);
      setMetrics(null);
      setMetricsError(null);
      setInstancesError(null);
      setInstancesLoading(true);
      fetchServiceInstances(service.serviceId, controller.signal)
        .then((rows) => {
          if (!controller.signal.aborted) setInstances(rows);
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            setInstancesError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '加载失败')));
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) setInstancesLoading(false);
        });
    },
    [t],
  );

  const probeMetrics = useCallback(
    (row: ServiceInstanceRow) => {
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;
      setMetricsLoading(true);
      setMetricsError(null);
      probeServiceInstanceMetrics(row.serviceId, row.instanceId, controller.signal)
        .then((res) => {
          if (!controller.signal.aborted) setMetrics(res);
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            setMetricsError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '指标探测失败')));
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) setMetricsLoading(false);
        });
    },
    [t],
  );

  const columns = useMemo<ColumnsType<ServiceSummaryRow>>(
    () =>
      list.columns([
        {title: t('infra.service.serviceId', '服务标识'), dataIndex: 'serviceId', key: 'serviceId', width: 220},
        {
          title: t('infra.service.healthStatus', '健康状态'),
          dataIndex: 'healthStatus',
          key: 'healthStatus',
          width: 120,
          render: (val: string) => <HealthBadge status={val} />,
        },
        {
          title: t('infra.service.healthyInstances', '健康实例数'),
          dataIndex: 'healthyInstances',
          key: 'healthyInstances',
          width: 120,
        },
        {
          title: t('infra.service.totalInstances', '总实例数'),
          dataIndex: 'totalInstances',
          key: 'totalInstances',
          width: 110,
        },
        {
          title: t('infra.service.rpcCapabilityCount', 'RPC 能力数'),
          dataIndex: 'rpcCapabilityCount',
          key: 'rpcCapabilityCount',
          width: 120,
        },
        {
          title: t('infra.service.providerType', '注册中心类型'),
          dataIndex: 'providerType',
          key: 'providerType',
          width: 160,
          render: (val: string) => <Tag color="blue">{val}</Tag>,
        },
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 160,
          render: (_, row) => (
            <TableActions<ServiceSummaryRow>
              appearance="row"
              selectedKeys={[row.serviceId]}
              selectedRows={[row]}
              buttons={[
                {
                  key: 'inspect',
                  sort: 1,
                  icon: 'EyeOutlined',
                  text: t('infra.service.action.inspect', '实例与指标'),
                  disabled: !selected,
                  onClick: () => openInspector(row),
                },
              ]}
            />
          ),
        },
      ]),
    [list, openInspector, selected, t],
  );

  const instanceColumns = useMemo<ColumnsType<ServiceInstanceRow>>(
    () => [
      {title: t('infra.service.instanceId', '实例 ID'), dataIndex: 'instanceId', key: 'instanceId', width: 200},
      {title: t('infra.service.endpoint', '实例地址'), dataIndex: 'uri', key: 'uri', width: 200},
      {
        title: t('infra.service.healthStatus', '健康状态'),
        dataIndex: 'healthStatus',
        key: 'healthStatus',
        width: 110,
        render: (val: string) => <HealthBadge status={val} />,
      },
      {
        title: t('infra.service.capabilities', '导出能力'),
        dataIndex: 'capabilities',
        key: 'capabilities',
        render: (caps: string[]) => (caps?.length ? <Tag>{caps.length}</Tag> : '0'),
      },
      {
        title: t('infra.common.actions', '操作'),
        key: 'actions',
        width: 140,
        render: (_, row) => (
          <TableActions<ServiceInstanceRow>
            appearance="row"
            selectedKeys={[row.instanceId]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'probe',
                sort: 1,
                icon: 'DashboardOutlined',
                text: t('infra.service.probeMetrics', '探测实时指标'),
                loading: metricsLoading && metrics?.instanceId === row.instanceId,
                onClick: () => probeMetrics(row),
              },
            ]}
          />
        ),
      },
    ],
    [metrics?.instanceId, metricsLoading, probeMetrics, t],
  );

  return (
    <div className="infra-bounded-page">
      {list.error && (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(list.error, t('infra.common.loadFailed', '加载失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试'), onClick: list.retry}]}
            />
          }
        />
      )}
      <div className="infra-table-fill">
        <DataTable<ServiceSummaryRow>
          {...list.tableProps}
          fitContainer
          rowKey="serviceId"
          defaultOrder="provided"
          selectable={false}
          columns={columns}
          scroll={{x: 'max-content'}}
        />
      </div>

      <ResourceDrawer
        open={Boolean(inspectService)}
        placement="right"
        defaultWidth={860}
        minWidth={520}
        title={`${t('infra.service.drawer.title', '服务实例与实时指标')} · ${inspectService?.serviceId ?? ''}`}
        onClose={() => {
          abortRef.current?.abort();
          setInspectService(null);
          setMetrics(null);
        }}
      >
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          {instancesError && <Alert type="error" showIcon title={instancesError} />}
          <DataTable<ServiceInstanceRow>
            rowKey="instanceId"
            size="small"
            settings={false}
            selectable={false}
            pagination={false}
            defaultOrder="provided"
            loading={instancesLoading}
            dataSource={instances}
            columns={instanceColumns}
            scroll={{x: 'max-content', y: 240}}
          />

          {metricsError && <Alert type="warning" showIcon title={metricsError} />}
          <Spin spinning={metricsLoading}>
            {metrics ? (
              <Space orientation="vertical" size={12} style={{width: '100%'}}>
                <Descriptions size="small" bordered column={2}>
                  <Descriptions.Item label={t('infra.service.instanceId', '实例 ID')}>
                    {metrics.instanceId}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.service.healthStatus', '健康状态')}>
                    <HealthBadge status={metrics.healthStatus} />
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.service.jvmMemory', 'JVM 堆内存')}>
                    {metrics.jvmMemoryUsedMb != null
                      ? `${metrics.jvmMemoryUsedMb} MB / ${metrics.jvmMemoryMaxMb ?? '—'} MB`
                      : '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.service.cpuUsage', '进程 CPU')}>
                    {metrics.processCpuUsage != null ? `${metrics.processCpuUsage}` : '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.service.uptime', '运行时长（秒）')}>
                    {metrics.uptimeSeconds ?? '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.service.liveThreads', '活跃线程')}>
                    {metrics.liveThreads ?? '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('infra.provider.lastCheckedAt', '探测时间')} span={2}>
                    {formatTime(metrics.checkedAt)}
                  </Descriptions.Item>
                </Descriptions>
                <Typography.Text strong>{t('infra.service.healthDetails', 'Actuator 健康详情')}</Typography.Text>
                <pre style={{margin: 0, maxHeight: 220, overflow: 'auto', fontSize: 12}}>
                  {JSON.stringify(metrics.healthDetails, null, 2)}
                </pre>
              </Space>
            ) : (
              !metricsLoading && (
                <Empty
                  image={Empty.PRESENTED_IMAGE_SIMPLE}
                  description={t('infra.service.probeMetrics', '点击实例行的“探测实时指标”获取实时 JVM 与 Actuator 健康数据')}
                />
              )
            )}
          </Spin>
        </Space>
      </ResourceDrawer>
    </div>
  );
}
