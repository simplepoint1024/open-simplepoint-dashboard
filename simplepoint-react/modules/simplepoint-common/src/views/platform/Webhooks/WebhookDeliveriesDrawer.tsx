import DataTable, {type ColumnsType, type QuerySchema, type TableQueryState} from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePage} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, toPagination} from '@simplepoint/shared/types/request';
import {Alert, App, Descriptions, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  WEBHOOK_DELIVERIES_PAGE_URL,
  type WebhookDeliveryView,
  type WebhookSubscriptionView,
  webhooksApi,
} from '@/api/webhooks';
import {deliveryStatusMeta, enrichWebhookQueryEnums, formatJsonExcerpt} from './model';

interface WebhookDeliveriesDrawerProps {
  open: boolean;
  subscription: WebhookSubscriptionView | null;
  canManage: boolean;
  onReplayed: () => void;
  onClose: () => void;
}

export default function WebhookDeliveriesDrawer({
  open,
  subscription,
  canManage,
  onReplayed,
  onClose,
}: WebhookDeliveriesDrawerProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(WEBHOOK_DELIVERIES_PAGE_URL);
  const visible = pageSelected && open;
  const subscriptionId = subscription?.id ?? null;

  const [state, setState] = useState<TableQueryState>({filters: {}});
  const [pagination, setPagination] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [replayingId, setReplayingId] = useState<string | null>(null);
  const [inspecting, setInspecting] = useState<WebhookDeliveryView | null>(null);

  useEffect(() => {
    setState({filters: {}});
    setPagination({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
    setInspecting(null);
  }, [subscriptionId, open]);

  const schemaResult = useSchema(WEBHOOK_DELIVERIES_PAGE_URL, {enabled: visible, retry: false});
  const baseSchema = schemaResult.data?.schema?.['x-query']
    ? (schemaResult.data.schema as unknown as QuerySchema)
    : undefined;

  const enrichedSchema = useMemo(
    () =>
      enrichWebhookQueryEnums(baseSchema, {
        status: [
          {const: 'SUCCEEDED', title: deliveryStatusMeta('SUCCEEDED', t).label},
          {const: 'FAILED', title: deliveryStatusMeta('FAILED', t).label},
          {const: 'DEAD', title: deliveryStatusMeta('DEAD', t).label},
        ],
      }),
    [baseSchema, t],
  );

  const deliveriesQuery = usePage<WebhookDeliveryView>(
    [WEBHOOK_DELIVERIES_PAGE_URL, subscriptionId ?? 'all', state, pagination],
    async ({signal}) => {
      const params = {
        ...transportFilters(state.filters),
        ...pagination,
        ...(state.sort ? {sort: state.sort} : {}),
      };
      const raw = subscriptionId
        ? await webhooksApi.subscriptionDeliveriesPage(subscriptionId, params, signal)
        : await webhooksApi.deliveriesPage(params, signal);
      return normalizePage(raw, pagination.size);
    },
    {enabled: visible && Boolean(baseSchema), retry: false},
  );

  const handleReplay = useCallback(
    async (row: WebhookDeliveryView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setReplayingId(row.id);
      try {
        const result = await webhooksApi.replayDelivery(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          if (result.status === 'SUCCEEDED') {
            message.success(
              t('notifications.webhooks.replaySuccess', '死信重放成功 (HTTP {status} · {duration}ms)', {
                status: result.httpStatus ?? 200,
                duration: result.durationMillis ?? 0,
              }),
            );
          } else {
            message.error(
              result.errorMessage ||
                t('notifications.webhooks.replayFailed', '重放后仍投递失败 (HTTP {status})', {
                  status: result.httpStatus ?? 'N/A',
                }),
            );
          }
        }
        if (inspecting?.id === row.id) {
          setInspecting(result);
        }
        await deliveriesQuery.refetch();
        onReplayed();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('notifications.webhooks.replayError', '重放投递失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setReplayingId(null);
      }
    },
    [canManage, deliveriesQuery, inspecting?.id, message, onReplayed, operation, t],
  );

  const page =
    deliveriesQuery.data ??
    normalizePage<WebhookDeliveryView>({content: [], totalElements: 0, number: 0, size: pagination.size});
  const loadError = schemaResult.error ?? deliveriesQuery.error;
  const replayBusy = Boolean(replayingId) || operation.busy;

  const columns = useMemo<ColumnsType<WebhookDeliveryView>>(
    () => [
      {
        title: t('notifications.webhooks.deliveries.eventType', '事件类型'),
        dataIndex: 'eventType',
        key: 'eventType',
        width: 175,
        render: (val: string) => <Tag color="blue">{val}</Tag>,
      },
      {
        title: t('notifications.webhooks.deliveries.eventId', '事件 ID'),
        dataIndex: 'eventId',
        key: 'eventId',
        width: 185,
        ellipsis: true,
        render: (val: string) => <Typography.Text code>{val}</Typography.Text>,
      },
      {
        title: t('notifications.webhooks.deliveries.status', '投递状态'),
        dataIndex: 'status',
        key: 'status',
        width: 105,
        render: (val: WebhookDeliveryView['status']) => {
          const meta = deliveryStatusMeta(val, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('notifications.webhooks.deliveries.httpStatus', 'HTTP 状态'),
        dataIndex: 'httpStatus',
        key: 'httpStatus',
        width: 95,
        render: (val: number | null | undefined) =>
          val != null ? <Tag color={val >= 200 && val < 300 ? 'green' : 'red'}>{val}</Tag> : '—',
      },
      {
        title: t('notifications.webhooks.deliveries.attemptCount', '尝试次数'),
        dataIndex: 'attemptCount',
        key: 'attemptCount',
        width: 90,
      },
      {
        title: t('notifications.webhooks.deliveries.durationMillis', '耗时'),
        dataIndex: 'durationMillis',
        key: 'durationMillis',
        width: 90,
        render: (val: number | null | undefined) => (val != null ? `${val} ms` : '—'),
      },
      {
        title: t('notifications.webhooks.field.targetUrl', '目标地址'),
        dataIndex: 'targetUrl',
        key: 'targetUrl',
        width: 220,
        ellipsis: true,
      },
      {
        title: t('notifications.webhooks.deliveries.errorMessage', '错误信息'),
        dataIndex: 'errorMessage',
        key: 'errorMessage',
        width: 200,
        ellipsis: true,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('notifications.webhooks.deliveries.deliveredAt', '投递时间'),
        dataIndex: 'deliveredAt',
        key: 'deliveredAt',
        width: 165,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 165,
        render: (_: unknown, row) => {
          const canReplay = canManage && (row.status === 'FAILED' || row.status === 'DEAD');
          return (
            <TableActions
              appearance="row"
              selectedKeys={[row.id]}
              selectedRows={[row]}
              buttons={[
                {
                  key: 'detail',
                  sort: 0,
                  icon: 'EyeOutlined',
                  text: t('notifications.webhooks.deliveries.detail', '报文'),
                  onClick: () => setInspecting(row),
                },
                ...(canReplay
                  ? [
                      {
                        key: 'replay',
                        sort: 1,
                        icon: 'ReloadOutlined',
                        text: t('notifications.webhooks.action.replay', '重放'),
                        loading: replayingId === row.id,
                        disabled: replayBusy,
                        onClick: () => void handleReplay(row),
                      },
                    ]
                  : []),
              ]}
            />
          );
        },
      },
    ],
    [canManage, handleReplay, locale, replayBusy, replayingId, t],
  );

  const inspectingStatus = inspecting ? deliveryStatusMeta(inspecting.status, t) : null;

  return (
    <>
      <ResourceDrawer
        open={visible}
        placement="right"
        defaultWidth={1060}
        locked={replayBusy}
        title={
          subscription
            ? `${t('notifications.webhooks.deliveries.title', 'Webhook 投递历史与死信')} · ${subscription.name}`
            : t('notifications.webhooks.deliveries.allTitle', '全部 Webhook 投递与死信日志')
        }
        onClose={onClose}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 0,
                text: t('common.close', '关闭'),
                disabled: replayBusy,
                onClick: onClose,
              },
            ]}
          />
        }
      >
        <div style={{display: 'flex', flexDirection: 'column', gap: 10, flex: 1, minHeight: 0}}>
          {loadError ? (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(
                loadError,
                t('notifications.webhooks.deliveries.loadFailed', '加载投递历史失败'),
              )}
            />
          ) : null}
          <div style={{flex: 1, minHeight: 360}}>
            <DataTable<WebhookDeliveryView>
              rowKey="id"
              fitContainer
              defaultOrder="provided"
              selectable={false}
              storageKey="notifications.webhooks.deliveries"
              columns={columns}
              dataSource={loadError ? [] : page.content}
              loading={deliveriesQuery.isFetching || schemaResult.isFetching}
              scroll={{x: 1520}}
              query={
                enrichedSchema
                  ? {
                      mode: 'remote',
                      schema: enrichedSchema,
                      state,
                      onChange: (next) => {
                        setState(next);
                        setPagination((prev) => ({...prev, page: 0}));
                      },
                    }
                  : undefined
              }
              pagination={{
                ...toPagination(page),
                current: pagination.page + 1,
                pageSize: pagination.size,
                showSizeChanger: true,
                onChange: (number, size) => setPagination({page: number - 1, size}),
              }}
              refresh={() => {
                if (!replayBusy) void deliveriesQuery.refetch();
              }}
            />
          </div>
        </div>
      </ResourceDrawer>

      <ResourceDrawer
        open={visible && Boolean(inspecting)}
        placement="right"
        defaultWidth={700}
        locked={replayBusy}
        title={
          inspecting
            ? `${t('notifications.webhooks.deliveries.inspectTitle', '投递报文详情')} · ${inspecting.eventType}`
            : t('notifications.webhooks.deliveries.inspectTitle', '投递报文详情')
        }
        onClose={() => {
          if (!replayBusy) setInspecting(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 0,
                text: t('common.close', '关闭'),
                disabled: replayBusy,
                onClick: () => setInspecting(null),
              },
              ...(inspecting && canManage && (inspecting.status === 'FAILED' || inspecting.status === 'DEAD')
                ? [
                    {
                      key: 'replayDetail',
                      sort: 1,
                      type: 'primary' as const,
                      icon: 'ReloadOutlined',
                      text: t('notifications.webhooks.action.replay', '立即重放'),
                      loading: replayingId === inspecting.id,
                      disabled: replayBusy,
                      onClick: () => void handleReplay(inspecting),
                    },
                  ]
                : []),
            ]}
          />
        }
      >
        {inspecting ? (
          <Space orientation="vertical" size={14} style={{width: '100%'}}>
            <Descriptions size="small" column={2} bordered>
              <Descriptions.Item label={t('notifications.webhooks.deliveries.eventType', '事件类型')}>
                <Tag color="blue">{inspecting.eventType}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('notifications.webhooks.deliveries.status', '状态')}>
                {inspectingStatus ? <StatusTag label={inspectingStatus.label} tone={inspectingStatus.tone} /> : '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('notifications.webhooks.deliveries.eventId', '事件 ID')}>
                <Typography.Text code>{inspecting.eventId}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('notifications.webhooks.deliveries.httpStatus', 'HTTP 状态 / 耗时')}>
                {`${inspecting.httpStatus ?? '—'} · ${inspecting.durationMillis != null ? `${inspecting.durationMillis} ms` : '—'}`}
              </Descriptions.Item>
              <Descriptions.Item label={t('notifications.webhooks.field.targetUrl', '目标地址')} span={2}>
                <Typography.Text copyable>{inspecting.targetUrl}</Typography.Text>
              </Descriptions.Item>
              <Descriptions.Item label={t('notifications.webhooks.deliveries.signature', 'HMAC 签名头')} span={2}>
                <Typography.Text code>{inspecting.signatureHeader || '—'}</Typography.Text>
              </Descriptions.Item>
            </Descriptions>

            {inspecting.errorMessage ? <Alert type="error" showIcon title={inspecting.errorMessage} /> : null}

            <div>
              <Typography.Text strong>
                {t('notifications.webhooks.deliveries.requestPayload', '请求报文 (JSON)')}
              </Typography.Text>
              <pre
                style={{
                  marginTop: 6,
                  padding: 12,
                  borderRadius: 6,
                  background: 'var(--ant-color-fill-tertiary)',
                  maxHeight: 260,
                  overflow: 'auto',
                  fontSize: 12,
                }}
              >
                {formatJsonExcerpt(inspecting.requestPayloadJson)}
              </pre>
            </div>

            <div>
              <Typography.Text strong>
                {t('notifications.webhooks.deliveries.responseExcerpt', '响应摘要')}
              </Typography.Text>
              <pre
                style={{
                  marginTop: 6,
                  padding: 12,
                  borderRadius: 6,
                  background: 'var(--ant-color-fill-tertiary)',
                  maxHeight: 200,
                  overflow: 'auto',
                  fontSize: 12,
                }}
              >
                {formatJsonExcerpt(inspecting.responseExcerpt)}
              </pre>
            </div>
          </Space>
        ) : null}
      </ResourceDrawer>
    </>
  );
}
