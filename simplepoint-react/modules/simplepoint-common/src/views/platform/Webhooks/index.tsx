import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  WEBHOOKS_PAGE_URL,
  type WebhookCapabilitiesView,
  type WebhookSubscriptionView,
  webhooksApi,
} from '@/api/webhooks';
import {
  DEFAULT_WEBHOOK_EVENTS,
  type WebhookFormValues,
  defaultWebhookForm,
  deliveryStatusMeta,
  enrichWebhookQueryEnums,
  toWebhookForm,
  toWebhookInput,
  webhookScopeLabel,
} from './model';
import WebhookDeliveriesDrawer from './WebhookDeliveriesDrawer';
import WebhookEditorDrawer from './WebhookEditorDrawer';

const I18N_NAMESPACES = ['notifications', 'table', 'common'];

function WebhooksSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(WEBHOOKS_PAGE_URL);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [caps, setCaps] = useState<WebhookCapabilitiesView | null>(null);
  const [capsError, setCapsError] = useState<unknown>(null);

  useEffect(() => {
    if (!pageSelected) return;
    const controller = new AbortController();
    setCapsError(null);
    void webhooksApi
      .capabilities(controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setCaps(res);
        }
      })
      .catch((cause: unknown) => {
        if (!controller.signal.aborted) {
          setCapsError(cause);
        }
      });
    return () => controller.abort();
  }, [pageSelected]);

  const list = useRemoteList<WebhookSubscriptionView>(WEBHOOKS_PAGE_URL, pageSelected && !capsError);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<WebhookSubscriptionView | null>(null);
  const [formData, setFormData] = useState<WebhookFormValues>(() => defaultWebhookForm());
  const [saving, setSaving] = useState(false);

  const [pingingId, setPingingId] = useState<string | null>(null);

  const [deliveriesOpen, setDeliveriesOpen] = useState(false);
  const [deliveriesSub, setDeliveriesSub] = useState<WebhookSubscriptionView | null>(null);

  const [deleting, setDeleting] = useState<WebhookSubscriptionView | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const canView = Boolean(caps?.canView);
  const canManage = Boolean(caps?.canManage);
  const supportedEvents = caps?.supportedEventTypes?.length ? caps.supportedEventTypes : DEFAULT_WEBHOOK_EVENTS;

  const hasOverlay = editorOpen || deliveriesOpen || Boolean(deleting);
  const busy = saving || deleteBusy || Boolean(pingingId) || operation.busy;
  usePageRetention(!hasOverlay && !busy, hasOverlay || busy);

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichWebhookQueryEnums(baseQuery.schema, {
      scopeType: [
        {const: 'PLATFORM', title: webhookScopeLabel('PLATFORM', t)},
        {const: 'TENANT', title: webhookScopeLabel('TENANT', t)},
      ],
      lastStatus: [
        {const: 'SUCCEEDED', title: deliveryStatusMeta('SUCCEEDED', t).label},
        {const: 'FAILED', title: deliveryStatusMeta('FAILED', t).label},
        {const: 'DEAD', title: deliveryStatusMeta('DEAD', t).label},
      ],
    });
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query, t]);

  const openCreate = useCallback(() => {
    if (!canManage || busy || !operation.isSelected()) return;
    setEditing(null);
    setFormData(defaultWebhookForm());
    setEditorOpen(true);
  }, [busy, canManage, operation]);

  const openEdit = useCallback(
    async (row: WebhookSubscriptionView) => {
      if (!canManage || busy || !operation.isSelected()) return;
      const req = operation.begin();
      if (!req) return;
      try {
        const fresh = await webhooksApi.getSubscription(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        setEditing(fresh);
        setFormData(toWebhookForm(fresh));
        setEditorOpen(true);
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('notifications.webhooks.loadFailed', '加载订阅详情失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [busy, canManage, message, operation, t],
  );

  const handleSave = useCallback(
    async (values: WebhookFormValues) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = toWebhookInput(values);
        if (editing) {
          await webhooksApi.updateSubscription(editing.id, payload, req.signal);
        } else {
          await webhooksApi.createSubscription(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            editing
              ? t('notifications.webhooks.updated', 'Webhook 订阅已更新')
              : t('notifications.webhooks.created', 'Webhook 订阅已创建'),
          );
        }
        setEditorOpen(false);
        setEditing(null);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('common.saveFailed', '保存失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManage, editing, list, message, operation, t],
  );

  const handleTestPing = useCallback(
    async (row: WebhookSubscriptionView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setPingingId(row.id);
      try {
        const delivery = await webhooksApi.testPing(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          if (delivery.status === 'SUCCEEDED') {
            message.success(
              t('notifications.webhooks.testPingSuccess', '测试 Ping 送达成功 (HTTP {status} · {duration}ms)', {
                status: delivery.httpStatus ?? 200,
                duration: delivery.durationMillis ?? 0,
              }),
            );
          } else {
            message.error(
              delivery.errorMessage ||
                t('notifications.webhooks.testPingFailed', '测试 Ping 失败 (HTTP {status})', {
                  status: delivery.httpStatus ?? 'N/A',
                }),
            );
          }
        }
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('notifications.webhooks.testPingError', '发送测试 Ping 失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setPingingId(null);
      }
    },
    [canManage, list, message, operation, t],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deleting || !canManage) return;
    const req = operation.begin();
    if (!req) return;
    setDeleteBusy(true);
    setDeleteError('');
    try {
      await webhooksApi.deleteSubscription(deleting.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('notifications.webhooks.deleted', 'Webhook 订阅已删除'));
      }
      setDeleting(null);
      await list.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        setDeleteError(resolveApiErrorMessage(cause, t('common.deleteFailed', '删除失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDeleteBusy(false);
    }
  }, [canManage, deleting, list, message, operation, t]);

  const columns = useMemo<ColumnsType<WebhookSubscriptionView>>(
    () => [
      {
        title: t('notifications.webhooks.field.scopeType', '作用域'),
        dataIndex: 'scopeType',
        key: 'scopeType',
        width: 110,
        render: (val: WebhookSubscriptionView['scopeType']) => (
          <Tag color={val === 'PLATFORM' ? 'geekblue' : 'cyan'}>{webhookScopeLabel(val, t)}</Tag>
        ),
      },
      {
        title: t('notifications.webhooks.field.code', '编码'),
        dataIndex: 'code',
        key: 'code',
        width: 150,
        render: (val: string) => <Typography.Text code>{val}</Typography.Text>,
      },
      {
        title: t('notifications.webhooks.field.name', '订阅名称'),
        dataIndex: 'name',
        key: 'name',
        width: 180,
      },
      {
        title: t('notifications.webhooks.field.targetUrl', '目标地址'),
        dataIndex: 'targetUrl',
        key: 'targetUrl',
        width: 240,
        ellipsis: true,
      },
      {
        title: t('notifications.webhooks.field.eventTypes', '订阅事件'),
        dataIndex: 'eventTypes',
        key: 'eventTypes',
        width: 240,
        render: (events: string[] | undefined) =>
          events && events.length > 0 ? (
            <Space size={4} wrap>
              {events.map((evt) => (
                <Tag key={evt} color="blue">
                  {evt}
                </Tag>
              ))}
            </Space>
          ) : (
            '—'
          ),
      },
      {
        title: t('notifications.webhooks.field.timeoutMillis', '超时'),
        dataIndex: 'timeoutMillis',
        key: 'timeoutMillis',
        width: 95,
        render: (val: number) => `${val} ms`,
      },
      {
        title: t('notifications.webhooks.field.maxRetries', '重试'),
        dataIndex: 'maxRetries',
        key: 'maxRetries',
        width: 75,
      },
      {
        title: t('notifications.webhooks.field.enabled', '启用状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 95,
        render: (enabled: boolean) => (
          <StatusTag
            label={enabled ? t('common.enabled', '启用') : t('common.disabled', '停用')}
            tone={enabled ? 'success' : 'neutral'}
          />
        ),
      },
      {
        title: t('notifications.webhooks.field.lastStatus', '最近投递'),
        dataIndex: 'lastStatus',
        key: 'lastStatus',
        width: 105,
        render: (val: string | null | undefined) => {
          const meta = deliveryStatusMeta(val, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('notifications.webhooks.field.lastDeliveredAt', '最近投递时间'),
        dataIndex: 'lastDeliveredAt',
        key: 'lastDeliveredAt',
        width: 165,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('notifications.mobile.outbox.createdAt', '创建时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 165,
        render: (val: string) => formatDateTime(val, locale),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 280,
        render: (_: unknown, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              ...(canManage
                ? [
                    {
                      key: 'testPing',
                      sort: 0,
                      icon: 'SendOutlined',
                      text: t('notifications.webhooks.action.testPing', '测试 Ping'),
                      loading: pingingId === row.id,
                      disabled: busy,
                      onClick: () => void handleTestPing(row),
                    },
                  ]
                : []),
              ...(canView
                ? [
                    {
                      key: 'viewDeliveries',
                      sort: 1,
                      icon: 'HistoryOutlined',
                      text: t('notifications.webhooks.action.deliveries', '投递日志'),
                      disabled: busy,
                      onClick: () => {
                        setDeliveriesSub(row);
                        setDeliveriesOpen(true);
                      },
                    },
                  ]
                : []),
              ...(canManage
                ? [
                    {
                      key: 'edit',
                      sort: 2,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      disabled: busy,
                      onClick: () => void openEdit(row),
                    },
                    {
                      key: 'delete',
                      sort: 3,
                      icon: 'DeleteOutlined',
                      text: t('table.button.delete', '删除'),
                      danger: true,
                      disabled: busy,
                      onClick: () => {
                        setDeleteError('');
                        setDeleting(row);
                      },
                    },
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [busy, canManage, canView, handleTestPing, locale, openEdit, pingingId, t],
  );

  if (capsError) {
    return (
      <Alert
        type="error"
        showIcon
        title={resolveApiErrorMessage(
          capsError,
          t('notifications.webhooks.error.scopeUnsupported', '当前空间不支持出站 Webhook 订阅管理'),
        )}
      />
    );
  }

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 8}}>
      {list.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(list.error, t('notifications.webhooks.loadFailed', '加载 Webhook 订阅失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<WebhookSubscriptionView>
          {...list.tableProps}
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="notifications.webhooks"
          query={enrichedQuery}
          columns={list.columns(columns)}
          scroll={{x: 1920}}
          refresh={() => {
            if (!busy) void list.refresh();
          }}
          toolbarExtra={
            canManage || canView ? (
              <TableActions
                appearance="toolbar"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  ...(canManage
                    ? [
                        {
                          key: 'add',
                          sort: 0,
                          type: 'primary' as const,
                          icon: 'PlusOutlined',
                          text: t('notifications.webhooks.action.create', '新建订阅'),
                          disabled: busy,
                          onClick: openCreate,
                        },
                      ]
                    : []),
                  ...(canView
                    ? [
                        {
                          key: 'allDeliveries',
                          sort: 1,
                          icon: 'HistoryOutlined',
                          text: t('notifications.webhooks.action.allDeliveries', '投递历史'),
                          disabled: busy,
                          onClick: () => {
                            setDeliveriesSub(null);
                            setDeliveriesOpen(true);
                          },
                        },
                      ]
                    : []),
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <WebhookEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        supportedEventTypes={supportedEvents}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={(values) => void handleSave(values)}
        onClose={() => {
          if (!saving) {
            setEditorOpen(false);
            setEditing(null);
          }
        }}
      />

      <WebhookDeliveriesDrawer
        open={pageSelected && deliveriesOpen}
        subscription={deliveriesSub}
        canManage={canManage}
        onReplayed={() => {
          void list.refresh();
        }}
        onClose={() => {
          setDeliveriesOpen(false);
          setDeliveriesSub(null);
        }}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleting)}
        pending={deleteBusy}
        error={deleteError || undefined}
        title={t('notifications.webhooks.deleteConfirmTitle', '确认删除出站 Webhook 订阅？')}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deleteBusy) {
            setDeleting(null);
            setDeleteError('');
          }
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {deleting ? `${deleting.name} (${deleting.code})` : ''}
        </Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function WebhooksPage() {
  const scope = useQueryScope();
  return <WebhooksSession key={JSON.stringify(scope)} />;
}
