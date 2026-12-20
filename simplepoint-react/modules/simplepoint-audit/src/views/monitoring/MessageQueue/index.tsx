import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, toPagination} from '@simplepoint/shared/types/request';
import {Alert, App as AntApp, Empty, Space, Spin, Tabs, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  fetchBrokerBindings,
  fetchBrokerExchanges,
  fetchEventQuarantine,
  fetchEventReplays,
  INFRA_BASE,
  peekBrokerQueue,
  publishBrokerMessage,
  purgeBrokerQueue,
  replayDeadEvents,
  type BrokerBindingRow,
  type BrokerExchangeRow,
  type BrokerMessageItem,
  type BrokerQueueRow,
  type EventJobRow,
  type EventQuarantineRow,
  type EventReplayAuditRow,
} from '@/api/infra';
import {HealthBadge, useInfraPageContext} from '../infraShared';
import '../infra.css';

export default function MessageQueuePage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedMessageQueuePage key={scopeKey} />;
}

function ScopedMessageQueuePage() {
  const {t, capabilities, formatTime} = useInfraPageContext();
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const [tab, setTab] = useState<'queues' | 'events' | 'quarantine' | 'replays'>('queues');

  const queuesList = useRemoteList<BrokerQueueRow>(`${INFRA_BASE}/mq/queues`, active && tab === 'queues');
  const eventsList = useRemoteList<EventJobRow>(`${INFRA_BASE}/events/jobs`, active && tab === 'events');

  const [quarantineRows, setQuarantineRows] = useState<EventQuarantineRow[]>([]);
  const [quarantineTotal, setQuarantineTotal] = useState(0);
  const [quarantinePage, setQuarantinePage] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [quarantineLoading, setQuarantineLoading] = useState(false);

  const [replayRows, setReplayRows] = useState<EventReplayAuditRow[]>([]);
  const [replayTotal, setReplayTotal] = useState(0);
  const [replayPage, setReplayPage] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [replayLoading, setReplayLoading] = useState(false);

  const [exchangesOpen, setExchangesOpen] = useState(false);
  const [exchanges, setExchanges] = useState<BrokerExchangeRow[]>([]);
  const [bindings, setBindings] = useState<BrokerBindingRow[]>([]);
  const [topologyLoading, setTopologyLoading] = useState(false);

  const [peekTarget, setPeekTarget] = useState<BrokerQueueRow | null>(null);
  const [peekMessages, setPeekMessages] = useState<BrokerMessageItem[]>([]);
  const [peekLoading, setPeekLoading] = useState(false);

  const [publishOpen, setPublishOpen] = useState(false);
  const [publishData, setPublishData] = useState<Record<string, unknown>>({contentType: 'application/json'});
  const publishFormRef = useRef<SFormHandle>(null);

  const [purgeTarget, setPurgeTarget] = useState<BrokerQueueRow | null>(null);
  const [purgeData, setPurgeData] = useState<Record<string, unknown>>({});
  const purgeFormRef = useRef<SFormHandle>(null);

  const [replayTargetIds, setReplayTargetIds] = useState<string[]>([]);
  const [replayData, setReplayData] = useState<Record<string, unknown>>({});
  const replayFormRef = useRef<SFormHandle>(null);

  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState('');

  const loadQuarantine = useCallback(() => {
    setQuarantineLoading(true);
    fetchEventQuarantine(quarantinePage.page, quarantinePage.size)
      .then((raw) => {
        const p = normalizePage(raw);
        setQuarantineRows(p.content);
        setQuarantineTotal(p.page.totalElements);
      })
      .catch(() => setQuarantineRows([]))
      .finally(() => setQuarantineLoading(false));
  }, [quarantinePage]);

  const loadReplays = useCallback(() => {
    setReplayLoading(true);
    fetchEventReplays(replayPage.page, replayPage.size)
      .then((raw) => {
        const p = normalizePage(raw);
        setReplayRows(p.content);
        setReplayTotal(p.page.totalElements);
      })
      .catch(() => setReplayRows([]))
      .finally(() => setReplayLoading(false));
  }, [replayPage]);

  useEffect(() => {
    if (active && tab === 'quarantine') loadQuarantine();
  }, [active, tab, loadQuarantine]);

  useEffect(() => {
    if (active && tab === 'replays') loadReplays();
  }, [active, tab, loadReplays]);

  const openTopology = useCallback(() => {
    setExchangesOpen(true);
    setTopologyLoading(true);
    Promise.all([fetchBrokerExchanges(), fetchBrokerBindings()])
      .then(([ex, bi]) => {
        setExchanges(ex);
        setBindings(bi);
      })
      .catch(() => {
        setExchanges([]);
        setBindings([]);
      })
      .finally(() => setTopologyLoading(false));
  }, []);

  const openPeek = useCallback((row: BrokerQueueRow) => {
    setPeekTarget(row);
    setPeekLoading(true);
    peekBrokerQueue(row.vhost, row.name, 10)
      .then(setPeekMessages)
      .catch(() => setPeekMessages([]))
      .finally(() => setPeekLoading(false));
  }, []);

  const queueColumns = useMemo<ColumnsType<BrokerQueueRow>>(
    () =>
      queuesList.columns([
        {title: t('infra.mq.vhost', '虚拟主机'), dataIndex: 'vhost', key: 'vhost', width: 110},
        {title: t('infra.mq.queueName', '队列名称'), dataIndex: 'name', key: 'name', width: 240},
        {title: t('infra.mq.queueType', '队列类型'), dataIndex: 'queueType', key: 'queueType', width: 110},
        {
          title: t('infra.mq.state', '状态'),
          dataIndex: 'state',
          key: 'state',
          width: 110,
          render: (val: string) => <HealthBadge status={val} />,
        },
        {
          title: t('infra.mq.durable', '持久化'),
          dataIndex: 'durable',
          key: 'durable',
          width: 90,
          render: (val: boolean) => (val ? t('infra.common.yes', '是') : t('infra.common.no', '否')),
        },
        {title: t('infra.mq.messagesReady', '就绪消息'), dataIndex: 'messagesReady', key: 'messagesReady', width: 110},
        {
          title: t('infra.mq.messagesUnacked', '未确认消息'),
          dataIndex: 'messagesUnacknowledged',
          key: 'messagesUnacknowledged',
          width: 110,
        },
        {title: t('infra.mq.consumers', '消费者'), dataIndex: 'consumers', key: 'consumers', width: 90},
        {title: t('infra.mq.node', '节点'), dataIndex: 'node', key: 'node', width: 160},
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 210,
          render: (_, row) => {
            const buttons: TableButtonProps[] = [
              {
                key: 'peek',
                sort: 1,
                icon: 'EyeOutlined',
                text: t('infra.mq.action.peek', '预览消息'),
                disabled: !selected,
                onClick: () => openPeek(row),
              },
            ];
            if (capabilities.canOperateMq) {
              buttons.push({
                key: 'purge',
                sort: 2,
                icon: 'ClearOutlined',
                danger: true,
                text: t('infra.mq.action.purge', '清空队列'),
                disabled: !selected || busy,
                onClick: () => {
                  setActionError('');
                  setPurgeData({});
                  setPurgeTarget(row);
                },
              });
            }
            return (
              <TableActions<BrokerQueueRow>
                appearance="row"
                selectedKeys={[`${row.vhost}|${row.name}`]}
                selectedRows={[row]}
                buttons={buttons}
              />
            );
          },
        },
      ]),
    [busy, capabilities.canOperateMq, openPeek, queuesList, selected, t],
  );

  const eventColumns = useMemo<ColumnsType<EventJobRow>>(
    () =>
      eventsList.columns([
        {title: t('infra.event.owner', '所属模块'), dataIndex: 'owner', key: 'owner', width: 130},
        {
          title: t('infra.event.direction', '方向'),
          dataIndex: 'direction',
          key: 'direction',
          width: 100,
          render: (val: string) => <Tag color={val === 'OUTBOX' ? 'blue' : 'purple'}>{val}</Tag>,
        },
        {title: t('infra.event.subscription', '订阅通道'), dataIndex: 'subscription', key: 'subscription', width: 220},
        {title: t('infra.event.eventId', '事件 ID'), dataIndex: 'eventId', key: 'eventId', width: 190},
        {
          title: t('infra.event.state', '任务状态'),
          dataIndex: 'state',
          key: 'state',
          width: 110,
          render: (val: string) => <HealthBadge status={val} />,
        },
        {title: t('infra.event.attempts', '重试次数'), dataIndex: 'attempts', key: 'attempts', width: 90},
        {title: t('infra.event.lastError', '最近失败原因'), dataIndex: 'lastError', key: 'lastError', width: 240, ellipsis: true},
        {
          title: t('infra.common.createdAt', '创建时间'),
          dataIndex: 'createdAt',
          key: 'createdAt',
          width: 170,
          render: (val: string) => formatTime(val),
        },
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 130,
          render: (_, row) =>
            capabilities.canReplayEvents && row.state === 'DEAD' ? (
              <TableActions<EventJobRow>
                appearance="row"
                selectedKeys={[row.id]}
                selectedRows={[row]}
                buttons={[
                  {
                    key: 'replay',
                    sort: 1,
                    icon: 'RedoOutlined',
                    text: t('infra.event.action.replay', '重放死信'),
                    disabled: !selected || busy,
                    onClick: () => {
                      setActionError('');
                      setReplayData({});
                      setReplayTargetIds([row.id]);
                    },
                  },
                ]}
              />
            ) : (
              '—'
            ),
        },
      ]),
    [busy, capabilities.canReplayEvents, eventsList, formatTime, selected, t],
  );

  const queueToolbarButtons = useMemo<TableButtonProps[]>(() => {
    const list: TableButtonProps[] = [
      {
        key: 'exchanges',
        sort: 1,
        icon: 'ShareAltOutlined',
        text: t('infra.mq.action.exchanges', '交换机与绑定'),
        disabled: !selected,
        onClick: openTopology,
      },
    ];
    if (capabilities.canOperateMq) {
      list.push({
        key: 'publish',
        sort: 2,
        type: 'primary',
        icon: 'SendOutlined',
        text: t('infra.mq.action.publish', '发送消息'),
        disabled: !selected || busy,
        onClick: () => {
          setActionError('');
          setPublishData({contentType: 'application/json'});
          setPublishOpen(true);
        },
      });
    }
    return list;
  }, [busy, capabilities.canOperateMq, openTopology, selected, t]);

  const handlePublish = async (values: Record<string, unknown>) => {
    setBusy(true);
    setActionError('');
    try {
      await publishBrokerMessage({
        vhost: values.vhost ? String(values.vhost) : undefined,
        exchange: String(values.exchange ?? ''),
        routingKey: String(values.routingKey ?? ''),
        payload: String(values.payload ?? ''),
        contentType: values.contentType ? String(values.contentType) : 'application/json',
        reason: String(values.reason ?? ''),
      });
      message.success(t('infra.mq.published', '消息已发送'));
      setPublishOpen(false);
      await queuesList.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '发送失败')));
    } finally {
      setBusy(false);
    }
  };

  const handlePurge = async (values: Record<string, unknown>) => {
    if (!purgeTarget) return;
    setBusy(true);
    setActionError('');
    try {
      await purgeBrokerQueue({
        vhost: purgeTarget.vhost,
        queue: purgeTarget.name,
        reason: String(values.reason ?? ''),
      });
      message.success(t('infra.mq.purged', '队列已清空'));
      setPurgeTarget(null);
      await queuesList.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '清空失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleReplay = async (values: Record<string, unknown>) => {
    if (replayTargetIds.length === 0) return;
    setBusy(true);
    setActionError('');
    try {
      await replayDeadEvents(replayTargetIds, String(values.reason ?? ''));
      message.success(t('infra.event.replayed', '死信事件已重新入队'));
      setReplayTargetIds([]);
      await eventsList.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '重放失败')));
    } finally {
      setBusy(false);
    }
  };

  const quarantinePagination = useMemo(
    () => ({
      ...toPagination({
        content: quarantineRows,
        page: {
          number: quarantinePage.page,
          size: quarantinePage.size,
          totalElements: quarantineTotal,
          totalPages: Math.max(1, Math.ceil(quarantineTotal / quarantinePage.size)),
        },
      }),
      current: quarantinePage.page + 1,
      pageSize: quarantinePage.size,
      showSizeChanger: true,
      onChange: (page: number, size: number) => setQuarantinePage({page: page - 1, size}),
    }),
    [quarantinePage, quarantineRows, quarantineTotal],
  );

  const replayPagination = useMemo(
    () => ({
      ...toPagination({
        content: replayRows,
        page: {
          number: replayPage.page,
          size: replayPage.size,
          totalElements: replayTotal,
          totalPages: Math.max(1, Math.ceil(replayTotal / replayPage.size)),
        },
      }),
      current: replayPage.page + 1,
      pageSize: replayPage.size,
      showSizeChanger: true,
      onChange: (page: number, size: number) => setReplayPage({page: page - 1, size}),
    }),
    [replayPage, replayRows, replayTotal],
  );

  return (
    <div className="infra-bounded-page">
      <Tabs
        className="infra-tabs-fill"
        activeKey={tab}
        onChange={(key) => setTab(key as typeof tab)}
        items={[
          {
            key: 'queues',
            label: t('infra.mq.tab.queues', '消息队列'),
            children: (
              <div className="infra-table-fill">
                <DataTable<BrokerQueueRow>
                  {...queuesList.tableProps}
                  fitContainer
                  rowKey={(row) => `${row.vhost}|${row.name}`}
                  defaultOrder="provided"
                  selectable={false}
                  columns={queueColumns}
                  scroll={{x: 'max-content'}}
                  toolbarExtra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={queueToolbarButtons} />}
                />
              </div>
            ),
          },
          {
            key: 'events',
            label: t('infra.mq.tab.events', '事务事件台账'),
            children: (
              <div className="infra-table-fill">
                <DataTable<EventJobRow>
                  {...eventsList.tableProps}
                  fitContainer
                  rowKey="id"
                  defaultOrder="provided"
                  selectable={false}
                  columns={eventColumns}
                  scroll={{x: 'max-content'}}
                />
              </div>
            ),
          },
          {
            key: 'quarantine',
            label: t('infra.mq.tab.quarantine', '毒消息隔离区'),
            children: (
              <div className="infra-table-fill">
                <DataTable<EventQuarantineRow>
                  fitContainer
                  rowKey="id"
                  storageKey="infra.events.quarantine"
                  defaultOrder="provided"
                  selectable={false}
                  loading={quarantineLoading}
                  refresh={loadQuarantine}
                  dataSource={quarantineRows}
                  pagination={quarantinePagination}
                  scroll={{x: 'max-content'}}
                  columns={[
                    {title: t('infra.event.owner', '所属模块'), dataIndex: 'owner', key: 'owner', width: 140},
                    {title: t('infra.event.subscription', '订阅通道'), dataIndex: 'subscription', key: 'subscription', width: 220},
                    {title: t('infra.event.quarantine.bytes', '原始字节数'), dataIndex: 'originalBytes', key: 'originalBytes', width: 120},
                    {title: t('infra.event.quarantine.preview', '载荷预览'), dataIndex: 'bodyPreview', key: 'bodyPreview', ellipsis: true},
                    {
                      title: t('infra.common.createdAt', '创建时间'),
                      dataIndex: 'createdAt',
                      key: 'createdAt',
                      width: 170,
                      render: (val: string) => formatTime(val),
                    },
                  ]}
                />
              </div>
            ),
          },
          {
            key: 'replays',
            label: t('infra.mq.tab.replays', '重放审计记录'),
            children: (
              <div className="infra-table-fill">
                <DataTable<EventReplayAuditRow>
                  fitContainer
                  rowKey="id"
                  storageKey="infra.events.replays"
                  defaultOrder="provided"
                  selectable={false}
                  loading={replayLoading}
                  refresh={loadReplays}
                  dataSource={replayRows}
                  pagination={replayPagination}
                  scroll={{x: 'max-content'}}
                  columns={[
                    {title: t('infra.event.replay.jobId', '任务 ID'), dataIndex: 'jobId', key: 'jobId', width: 220},
                    {title: t('infra.event.replay.actor', '操作人'), dataIndex: 'actor', key: 'actor', width: 160},
                    {title: t('infra.common.reason', '操作原因'), dataIndex: 'reason', key: 'reason'},
                    {
                      title: t('infra.common.createdAt', '创建时间'),
                      dataIndex: 'createdAt',
                      key: 'createdAt',
                      width: 170,
                      render: (val: string) => formatTime(val),
                    },
                  ]}
                />
              </div>
            ),
          },
        ]}
      />

      <ResourceDrawer
        open={exchangesOpen}
        placement="right"
        defaultWidth={860}
        title={t('infra.mq.drawer.exchanges', '交换机与路由绑定')}
        onClose={() => setExchangesOpen(false)}
      >
        <Spin spinning={topologyLoading}>
          <Space orientation="vertical" size={16} style={{width: '100%'}}>
            <DataTable<BrokerExchangeRow>
              rowKey={(r) => `${r.vhost}|${r.name}`}
              size="small"
              settings={false}
              selectable={false}
              pagination={false}
              defaultOrder="provided"
              dataSource={exchanges}
              scroll={{x: 'max-content', y: 220}}
              columns={[
                {title: t('infra.mq.vhost', 'VHost'), dataIndex: 'vhost', key: 'vhost', width: 100},
                {title: t('infra.mq.exchange', '交换机'), dataIndex: 'name', key: 'name'},
                {title: t('infra.mq.queueType', '类型'), dataIndex: 'type', key: 'type', width: 100},
                {
                  title: t('infra.mq.durable', '持久化'),
                  dataIndex: 'durable',
                  key: 'durable',
                  width: 90,
                  render: (val: boolean) => <StatusTag tone={val ? 'success' : 'neutral'} label={val ? 'Y' : 'N'} />,
                },
              ]}
            />
            <DataTable<BrokerBindingRow>
              rowKey={(r) => `${r.vhost}|${r.source}|${r.destination}|${r.routingKey}`}
              size="small"
              settings={false}
              selectable={false}
              pagination={false}
              defaultOrder="provided"
              dataSource={bindings}
              scroll={{x: 'max-content', y: 240}}
              columns={[
                {title: t('infra.mq.bindingSource', '来源交换机'), dataIndex: 'source', key: 'source'},
                {title: t('infra.mq.bindingDestination', '目标'), dataIndex: 'destination', key: 'destination'},
                {title: t('infra.mq.bindingType', '目标类型'), dataIndex: 'destinationType', key: 'destinationType', width: 100},
                {title: t('infra.mq.routingKey', '路由键'), dataIndex: 'routingKey', key: 'routingKey'},
              ]}
            />
          </Space>
        </Spin>
      </ResourceDrawer>

      <ResourceDrawer
        open={Boolean(peekTarget)}
        placement="right"
        defaultWidth={760}
        title={`${t('infra.mq.drawer.peek', '非破坏性消息预览')} · ${peekTarget?.name ?? ''}`}
        onClose={() => setPeekTarget(null)}
      >
        <Spin spinning={peekLoading}>
          {peekMessages.length === 0 ? (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('infra.common.empty', '暂无可预览消息')} />
          ) : (
            <Space orientation="vertical" size={12} style={{width: '100%'}}>
              {peekMessages.map((item, idx) => (
                <div key={`${item.routingKey}-${idx}`} style={{border: '1px solid #f0f0f0', borderRadius: 6, padding: 10}}>
                  <Space wrap size={8} style={{marginBottom: 6}}>
                    <Tag color="blue">{item.exchange || '(default)'}</Tag>
                    <Tag>{item.routingKey}</Tag>
                    <Typography.Text type="secondary">{`${item.payloadBytes} bytes`}</Typography.Text>
                  </Space>
                  <pre style={{margin: 0, maxHeight: 180, overflow: 'auto', fontSize: 12}}>{item.payload}</pre>
                </div>
              ))}
            </Space>
          )}
        </Spin>
      </ResourceDrawer>

      <ResourceDrawer
        open={publishOpen}
        placement="right"
        defaultWidth={600}
        locked={busy}
        title={t('infra.mq.drawer.publish', '发送受审计测试/运维消息')}
        onClose={() => setPublishOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setPublishOpen(false)},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.common.submit', '确认提交'), loading: busy, onClick: () => publishFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={publishFormRef}
          hideSubmit
          disabled={busy}
          formData={publishData}
          onChange={({formData}) => setPublishData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handlePublish(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['exchange', 'routingKey', 'payload', 'reason'],
            properties: {
              vhost: {type: 'string', title: t('infra.mq.vhost', '虚拟主机')},
              exchange: {type: 'string', minLength: 1, title: t('infra.mq.exchange', '交换机')},
              routingKey: {type: 'string', minLength: 1, title: t('infra.mq.routingKey', '路由键')},
              contentType: {type: 'string', title: t('infra.mq.contentType', '内容类型')},
              payload: {type: 'string', minLength: 1, title: t('infra.mq.payload', '消息内容')},
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
          uiSchema={{payload: {'ui:widget': 'textarea', 'ui:options': {rows: 5}}}}
        />
      </ResourceDrawer>

      <ResourceDrawer
        open={Boolean(purgeTarget)}
        placement="right"
        defaultWidth={520}
        locked={busy}
        title={`${t('infra.mq.drawer.purge', '受审计清空队列')} · ${purgeTarget?.name ?? ''}`}
        onClose={() => setPurgeTarget(null)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setPurgeTarget(null)},
              {key: 'submit', sort: 2, type: 'primary', danger: true, text: t('infra.mq.action.purge', '清空队列'), loading: busy, onClick: () => purgeFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={purgeFormRef}
          hideSubmit
          disabled={busy}
          formData={purgeData}
          onChange={({formData}) => setPurgeData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handlePurge(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
        />
      </ResourceDrawer>

      <ResourceDrawer
        open={replayTargetIds.length > 0}
        placement="right"
        defaultWidth={520}
        locked={busy}
        title={t('infra.event.drawer.replay', '受审计重放死信事件')}
        onClose={() => setReplayTargetIds([])}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setReplayTargetIds([])},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.event.action.replay', '重放死信'), loading: busy, onClick: () => replayFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={replayFormRef}
          hideSubmit
          disabled={busy}
          formData={replayData}
          onChange={({formData}) => setReplayData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handleReplay(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
        />
      </ResourceDrawer>
    </div>
  );
}
