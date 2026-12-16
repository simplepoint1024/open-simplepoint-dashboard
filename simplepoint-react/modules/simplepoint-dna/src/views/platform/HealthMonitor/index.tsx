import api from '@/api';
import {StopOutlined, ThunderboltOutlined} from '@simplepoint/shared/types/icon';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {App as AntApp, Badge, Card, Col, Progress, Row, Space, Spin, Statistic, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useCallback, useEffect, useState} from 'react';
import {resolveErrorMessage} from '../shared';
import type {ActiveSqlExecution} from '../SqlConsole/types';

const dataSourceConfig = api['platform.dna-data-sources'];
const sqlConsoleConfig = api['platform.dna-federation-sql-console'];

type HealthItem = {
  dataSourceId: string;
  dataSourceCode: string;
  dataSourceName: string;
  driverName: string;
  status: 'UP' | 'DOWN';
  responseTimeMs: number;
  errorMessage?: string;
};

type PoolMetricsItem = {
  dataSourceId: string;
  dataSourceCode: string;
  dataSourceName: string;
  environment?: string;
  readOnly?: boolean;
  initialized: boolean;
  activeConnections: number;
  idleConnections: number;
  totalConnections: number;
  threadsAwaitingConnection: number;
  maxPoolSize: number;
  minIdle: number;
  connectionTimeoutMs: number;
};

const App = () => {
  const {ensure, locale, t} = useI18n();
  const {message} = AntApp.useApp();
  const [loading, setLoading] = useState(false);
  const [items, setItems] = useState<HealthItem[]>([]);
  const [poolMetrics, setPoolMetrics] = useState<PoolMetricsItem[]>([]);
  const [activeQueries, setActiveQueries] = useState<ActiveSqlExecution[]>([]);

  useEffect(() => {
    void ensure([...dataSourceConfig.i18nNamespaces, ...sqlConsoleConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [healthRes, poolRes, activeRes] = await Promise.allSettled([
        get<HealthItem[]>(`${dataSourceConfig.baseUrl}/health`),
        get<PoolMetricsItem[]>(`${dataSourceConfig.baseUrl}/pool-metrics`),
        get<ActiveSqlExecution[]>(`${sqlConsoleConfig.baseUrl}/active-queries`),
      ]);
      if (healthRes.status === 'fulfilled') {
        setItems(healthRes.value ?? []);
      } else {
        message.error(resolveErrorMessage(healthRes.reason, t('dna.dataSources.health.error.load', '健康检查失败')));
      }
      if (poolRes.status === 'fulfilled') {
        setPoolMetrics(Array.isArray(poolRes.value) ? poolRes.value : []);
      }
      if (activeRes.status === 'fulfilled') {
        setActiveQueries(Array.isArray(activeRes.value) ? activeRes.value : []);
      }
    } finally {
      setLoading(false);
    }
  }, [message, t]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const killQuery = useCallback(async (executionId: string) => {
    try {
      await post(`${sqlConsoleConfig.baseUrl}/active-queries/${encodeURIComponent(executionId)}/kill`, {});
      message.success(t('dna.federation.sqlConsole.page.success.killed', '已发送终止信号'));
      void loadAll();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.kill', '终止查询失败')));
    }
  }, [loadAll, message, t]);

  const online = items.filter((i) => i.status === 'UP').length;
  const offline = items.filter((i) => i.status === 'DOWN').length;
  const totalActiveConns = poolMetrics.reduce((sum, item) => sum + (item.activeConnections || 0), 0);

  const poolColumns: ColumnsType<PoolMetricsItem> = [
    {
      title: t('dna.dataSources.health.pool.source', '数据源'),
      dataIndex: 'dataSourceName',
      key: 'dataSourceName',
      width: 200,
      render: (_val, row) => (
        <Space size={6}>
          <span>{row.dataSourceName || row.dataSourceCode}</span>
          {row.environment ? (
            <Tag color={row.environment === 'PROD' ? 'red' : row.environment === 'STAGING' ? 'orange' : 'blue'}>
              {row.environment === 'DEV'
                ? t('dna.dataSources.page.env.short.DEV', 'DEV')
                : row.environment === 'TEST'
                  ? t('dna.dataSources.page.env.short.TEST', 'TEST')
                  : row.environment === 'STAGING'
                    ? t('dna.dataSources.page.env.short.STAGING', 'STAGING')
                    : row.environment === 'PROD'
                      ? t('dna.dataSources.page.env.short.PROD', 'PROD')
                      : row.environment}
            </Tag>
          ) : null}
          {row.readOnly ? <Tag color="gold">{t('dna.dataSources.page.tag.readOnly', '只读')}</Tag> : null}
        </Space>
      ),
    },
    {
      title: t('dna.dataSources.health.pool.state', '池状态'),
      dataIndex: 'initialized',
      key: 'initialized',
      width: 100,
      render: (init: boolean) => (
        <Tag color={init ? 'green' : 'default'}>
          {init
            ? t('dna.dataSources.health.pool.initialized', '已初始化')
            : t('dna.dataSources.health.pool.inactive', '未激活')}
        </Tag>
      ),
    },
    {
      title: t('dna.dataSources.health.pool.usage', '活跃 / 总数 / 上限'),
      key: 'usage',
      width: 240,
      render: (_v, row) => {
        const pct = row.maxPoolSize > 0 ? Math.min(100, Math.round((row.activeConnections / row.maxPoolSize) * 100)) : 0;
        return (
          <Space orientation="vertical" size={2} style={{width: '100%'}}>
            <Typography.Text style={{fontSize: 12}}>
              {t('dna.dataSources.health.pool.usageSummary', '活跃 {active} · 空闲 {idle} · 上限 {max}', {
                active: row.activeConnections,
                idle: row.idleConnections,
                max: row.maxPoolSize,
              })}
            </Typography.Text>
            <Progress percent={pct} size="small" status={pct >= 85 ? 'exception' : 'normal'} showInfo={false} />
          </Space>
        );
      },
    },
    {
      title: t('dna.dataSources.health.pool.waiting', '等待线程'),
      dataIndex: 'threadsAwaitingConnection',
      key: 'threadsAwaitingConnection',
      width: 100,
      render: (waiting: number) => waiting > 0 ? <Tag color="error">{waiting}</Tag> : <span>0</span>,
    },
    {
      title: t('dna.dataSources.health.pool.timeout', '超时配置(ms)'),
      dataIndex: 'connectionTimeoutMs',
      key: 'connectionTimeoutMs',
      width: 130,
    },
  ];

  const activeQueryColumns: ColumnsType<ActiveSqlExecution> = [
    {title: t('dna.federation.sqlConsole.page.field.catalog', '数据源'), dataIndex: 'catalogCode', key: 'catalogCode', width: 130},
    {
      title: t('dna.federation.sqlConsole.page.active.mode', '模式'),
      dataIndex: 'executionMode',
      key: 'executionMode',
      width: 100,
      render: (mode?: string) => (
        <Tag color={mode === 'NATIVE' ? 'purple' : 'blue'}>
          {mode === 'NATIVE'
            ? t('dna.dataSources.health.mode.native', '原生直通')
            : t('dna.dataSources.health.mode.federation', '联邦模式')}
        </Tag>
      ),
    },
    {
      title: 'SQL',
      dataIndex: 'sqlPreview',
      key: 'sqlPreview',
      ellipsis: true,
      render: (val?: string) => <Typography.Text code ellipsis={{tooltip: val}}>{val || ''}</Typography.Text>,
    },
    {title: t('dna.federation.sqlConsole.page.active.elapsedMs', '已运行(ms)'), dataIndex: 'elapsedMs', key: 'elapsedMs', width: 110},
    {title: t('dna.federation.sqlConsole.page.active.owner', '执行人'), dataIndex: 'ownerUserId', key: 'ownerUserId', width: 120},
    {
      title: t('dna.federation.sqlConsole.page.table.actions', '操作'),
      key: 'actions',
      width: 90,
      render: (_val, row) => (
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'kill',
            sort: 0,
            size: 'small',
            danger: true,
            icon: <StopOutlined />,
            disabled: row.cancelled === true,
            text: t('dna.federation.sqlConsole.page.button.kill', '终止'),
            onClick: () => void killQuery(row.executionId),
          },
        ]} />
      ),
    },
  ];

  return (
    <Spin spinning={loading}>
      <Space orientation="vertical" size={20} style={{display: 'flex'}}>
        <Row gutter={[16, 16]}>
          <Col xs={12} sm={6}>
            <Card>
              <Statistic title={t('dna.dataSources.health.stat.total', '数据源总数')} value={items.length} />
            </Card>
          </Col>
          <Col xs={12} sm={6}>
            <Card>
              <Statistic title={t('dna.dataSources.health.stat.online', '在线')} value={online} valueStyle={{color: '#3f8600'}} />
            </Card>
          </Col>
          <Col xs={12} sm={6}>
            <Card>
              <Statistic title={t('dna.dataSources.health.stat.offline', '离线')} value={offline} valueStyle={{color: offline > 0 ? '#cf1322' : undefined}} />
            </Card>
          </Col>
          <Col xs={12} sm={6}>
            <Card>
              <Statistic title={t('dna.dataSources.health.stat.activeConnections', '连接池活跃 / 运行中查询')} value={`${totalActiveConns} / ${activeQueries.length}`} />
            </Card>
          </Col>
        </Row>

        <div style={{display: 'flex', justifyContent: 'flex-end'}}>
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
            {key: 'refresh', sort: 1, text: t('action.refresh', '刷新'), type: 'primary', loading},
          ]} onButtonEvents={{refresh: () => {void loadAll();}}}/>
        </div>

        <Row gutter={[16, 16]}>
          {items.map((item) => (
            <Col key={item.dataSourceId} xs={24} sm={12} md={8} lg={6}>
              <Badge.Ribbon
                text={item.status === 'UP' ? t('dna.dataSources.health.state.online', '在线') : t('dna.dataSources.health.state.offline', '离线')}
                color={item.status === 'UP' ? 'green' : 'red'}
              >
                <Card
                  hoverable
                  style={{borderColor: item.status === 'DOWN' ? '#ff4d4f' : undefined}}
                >
                  <Typography.Title level={5} style={{marginTop: 0}}>
                    {item.dataSourceName || item.dataSourceCode}
                  </Typography.Title>
                  <Typography.Text type="secondary" style={{display: 'block', marginBottom: 8}}>
                    {item.driverName || '-'}
                  </Typography.Text>
                  <Typography.Text>
                    {t('dna.dataSources.health.responseTime', '响应时间')}: {item.responseTimeMs}ms
                  </Typography.Text>
                  {item.errorMessage ? (
                    <Typography.Text type="danger" style={{display: 'block', marginTop: 4}} ellipsis>
                      {item.errorMessage}
                    </Typography.Text>
                  ) : null}
                </Card>
              </Badge.Ribbon>
            </Col>
          ))}
          {items.length === 0 && !loading ? (
            <Col span={24}>
              <Card>
                <Typography.Text type="secondary">{t('dna.dataSources.health.empty', '暂无数据源')}</Typography.Text>
              </Card>
            </Col>
          ) : null}
        </Row>

        <Card title={t('dna.dataSources.health.pool.title', '数据源连接池实时指标')} size="small">
          <DataTable<PoolMetricsItem>
            storageKey="dna.health.pool-metrics"
            rowKey="dataSourceId"
            dataSource={poolMetrics}
            columns={poolColumns}
            query={{mode: 'local', scope: 'complete', fields: {
              dataSourceName: {type: 'string'},
              environment: {type: 'string'},
              initialized: {type: 'boolean'},
            }}}
            size="small"
            scroll={{x: 780}}
            pagination={false}
          />
        </Card>

        <Card title={<span><ThunderboltOutlined /> {t('dna.dataSources.health.activeQueries.title', '实时活跃 SQL 查询任务')}</span>} size="small">
          <DataTable<ActiveSqlExecution>
            storageKey="dna.health.active-queries"
            rowKey="executionId"
            dataSource={activeQueries}
            columns={activeQueryColumns}
            query={{mode: 'local', scope: 'complete', fields: {
              catalogCode: {type: 'string'},
              executionMode: {type: 'string'},
              sqlPreview: {type: 'string'},
            }}}
            size="small"
            scroll={{x: 780}}
            pagination={false}
          />
        </Card>
      </Space>
    </Spin>
  );
};

export default App;
