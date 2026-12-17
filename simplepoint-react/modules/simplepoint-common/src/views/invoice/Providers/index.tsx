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
import {ExperimentOutlined, RobotOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  invoiceApi,
  invoicePageUrls,
  type ProviderCategory,
  type ProviderConfigView,
  type ProviderScope,
} from '@/api/invoice';
import {enrichQuerySchemaEnums} from '../components/invoiceSchema';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';
import ProviderDrawer, {
  defaultProviderFormValues,
  type ProviderFormValues,
  toProviderFormValues,
} from './ProviderDrawer';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

function InvoiceProvidersSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(invoicePageUrls.providers);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities, loading: loadingCaps} = useInvoiceCapabilities(pageSelected);
  const list = useRemoteList<ProviderConfigView>(invoicePageUrls.providers, pageSelected);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editingProvider, setEditingProvider] = useState<ProviderConfigView | null>(null);
  const [formData, setFormData] = useState<ProviderFormValues>(() => defaultProviderFormValues(false));
  const [saving, setSaving] = useState(false);
  const [testingId, setTestingId] = useState<string | null>(null);

  const [deletingProvider, setDeletingProvider] = useState<ProviderConfigView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasActiveOverlay = drawerOpen || Boolean(deletingProvider);
  const busy = saving || deletingBusy || Boolean(testingId) || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const canManage = capabilities.canManageProviders;
  const canManagePlatform = capabilities.canManagePlatformProviders;

  const canMutateRow = useCallback(
    (row: ProviderConfigView) => canManage && (canManagePlatform || row.scopeType !== 'PLATFORM'),
    [canManage, canManagePlatform],
  );

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichQuerySchemaEnums(baseQuery.schema, {
      category: [
        {const: 'OCR', title: t('invoice.providers.categoryOcr', 'OCR 识别通道')},
        {const: 'VERIFICATION', title: t('invoice.providers.categoryVerification', '税局验真通道')},
      ],
      scopeType: [
        {const: 'PLATFORM', title: t('invoice.providers.scopePlatform', '平台共享')},
        {const: 'TENANT', title: t('invoice.providers.scopeTenant', '租户私有')},
      ],
    });
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query, t]);

  const openCreate = useCallback(() => {
    if (!canManage || busy || hasActiveOverlay || !operation.isSelected()) return;
    setEditingProvider(null);
    setFormData(defaultProviderFormValues(canManagePlatform));
    setDrawerOpen(true);
  }, [busy, canManage, canManagePlatform, hasActiveOverlay, operation]);

  const openEdit = useCallback(
    (row: ProviderConfigView) => {
      if (!canMutateRow(row) || busy || hasActiveOverlay || !operation.isSelected()) return;
      setEditingProvider(structuredClone(row));
      setFormData(toProviderFormValues(row));
      setDrawerOpen(true);
    },
    [busy, canMutateRow, hasActiveOverlay, operation],
  );

  const closeDrawer = useCallback(() => {
    if (saving) return;
    setDrawerOpen(false);
    setEditingProvider(null);
  }, [saving]);

  const handleSave = useCallback(
    async (values: ProviderFormValues) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const isAiVision = values.category === 'OCR' && values.providerType === 'AI_VISION';
        const isSandbox = values.providerType === 'BUILTIN_SANDBOX';
        const extraConfig: Record<string, string> = isAiVision
          ? {
              ...(values.aiVisionModelId?.trim() ? {modelDefinitionId: values.aiVisionModelId.trim()} : {}),
              ...(values.promptOverride?.trim() ? {promptOverride: values.promptOverride.trim()} : {}),
            }
          : {...(editingProvider?.extraConfig ?? {})};

        const resolvedScope: ProviderScope = editingProvider
          ? editingProvider.scopeType
          : canManagePlatform
            ? 'PLATFORM'
            : 'TENANT';

        const payload = {
          scopeType: resolvedScope,
          category: values.category,
          code: values.code.trim(),
          name: values.name.trim(),
          providerType: values.providerType,
          endpointUrl: isAiVision || isSandbox ? null : values.endpointUrl?.trim() || null,
          appId: isAiVision || isSandbox ? null : values.appId?.trim() || null,
          appKey: isAiVision || isSandbox ? null : values.appKey?.trim() || null,
          appSecret: isAiVision || isSandbox ? null : values.appSecret?.trim() ? values.appSecret.trim() : null,
          clearSecret: isAiVision || isSandbox ? false : values.clearSecret === true,
          extraConfig,
          timeoutMs: Math.max(1000, Number(values.timeoutMs) || 8000),
          enabled: values.enabled !== false,
          defaultProvider: values.defaultProvider === true,
        };

        if (editingProvider) {
          await invoiceApi.updateProvider(editingProvider.id, payload, req.signal);
        } else {
          await invoiceApi.createProvider(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            editingProvider
              ? t('invoice.providers.updated', '通道配置已更新')
              : t('invoice.providers.created', '通道配置已创建'),
          );
        }
        setDrawerOpen(false);
        setEditingProvider(null);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.providers.saveFailed', '保存通道配置失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManage, canManagePlatform, editingProvider, list, message, operation, t],
  );

  const handleTest = useCallback(
    async (row: ProviderConfigView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setTestingId(row.id);
      try {
        const result = await invoiceApi.testProvider(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          if (result.success) {
            message.success(
              t('invoice.providers.testSuccess', '通道连通成功 ({latency}ms)：{msg}', {
                latency: result.latencyMs,
                msg: result.message,
              }),
            );
          } else {
            message.error(
              t('invoice.providers.testFailed', '通道测试失败 ({latency}ms)：{msg}', {
                latency: result.latencyMs,
                msg: result.message,
              }),
            );
          }
        }
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.providers.testError', '通道连通性测试失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setTestingId(null);
      }
    },
    [canManage, list, message, operation, t],
  );

  const handleSetDefault = useCallback(
    async (row: ProviderConfigView) => {
      if (!canMutateRow(row)) return;
      const req = operation.begin();
      if (!req) return;
      try {
        await invoiceApi.setDefaultProvider(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('invoice.providers.setDefaultSuccess', '已将“{name}”设为默认通道', {name: row.name}));
        }
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.providers.setDefaultFailed', '设置默认通道失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [canMutateRow, list, message, operation, t],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deletingProvider || !canMutateRow(deletingProvider)) return;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    setDeleteError('');
    try {
      await invoiceApi.deleteProvider(deletingProvider.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('invoice.providers.deleted', '已删除通道配置'));
      }
      setDeletingProvider(null);
      await list.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        setDeleteError(resolveApiErrorMessage(cause, t('invoice.providers.deleteFailed', '删除通道配置失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDeletingBusy(false);
    }
  }, [canMutateRow, deletingProvider, list, message, operation, t]);

  const columns = useMemo<ColumnsType<ProviderConfigView>>(
    () => [
      {
        title: t('invoice.providers.name', '通道名称'),
        dataIndex: 'name',
        key: 'name',
        width: 240,
        render: (name: string, row) => (
          <Space orientation="vertical" size={2}>
            <Space wrap size={6}>
              <Typography.Text strong>{name}</Typography.Text>
              {row.defaultProvider ? <Tag color="blue">{t('invoice.providers.defaultBadge', '默认通道')}</Tag> : null}
              {row.providerType === 'BUILTIN_SANDBOX' ? (
                <Tag color="purple" icon={<ExperimentOutlined />}>
                  {t('invoice.providers.badge.sandbox', '内置沙箱')}
                </Tag>
              ) : null}
              {row.providerType === 'AI_VISION' ? (
                <Tag color="geekblue" icon={<RobotOutlined />}>
                  {t('invoice.provider.badge.aiVision', 'AI 视觉大模型')}
                </Tag>
              ) : null}
            </Space>
            <Typography.Text type="secondary" ellipsis style={{fontSize: 11, maxWidth: 220}}>
              {row.providerType === 'BUILTIN_SANDBOX'
                ? t('invoice.providers.endpoint.sandbox', '本地内置规则引擎（无需外部网络）')
                : row.providerType === 'AI_VISION'
                  ? row.extraConfig?.modelDefinitionId
                    ? t('invoice.provider.aiVisionConfiguredModel', '平台 AI 视觉模型：{model}', {
                        model: row.extraConfig.modelDefinitionId,
                      })
                    : t('invoice.provider.aiVisionAutoSummary', '平台 AI 视觉大模型（自动优选多模态模型）')
                  : row.endpointUrl || '—'}
            </Typography.Text>
          </Space>
        ),
      },
      {
        title: t('invoice.providers.code', '通道编码'),
        dataIndex: 'code',
        key: 'code',
        width: 160,
        render: (val: string) => <Typography.Text code>{val}</Typography.Text>,
      },
      {
        title: t('invoice.providers.category', '通道类别'),
        dataIndex: 'category',
        key: 'category',
        width: 130,
        render: (val: ProviderCategory) => (
          <Tag color={val === 'VERIFICATION' ? 'purple' : 'blue'}>
            {val === 'VERIFICATION'
              ? t('invoice.providers.categoryVerification', '税局验真通道')
              : t('invoice.providers.categoryOcr', 'OCR 识别通道')}
          </Tag>
        ),
      },
      {
        title: t('invoice.providers.providerType', '驱动类型'),
        dataIndex: 'providerType',
        key: 'providerType',
        width: 155,
        render: (val: string) => <Tag>{val}</Tag>,
      },
      {
        title: t('invoice.providers.scopeType', '作用域'),
        dataIndex: 'scopeType',
        key: 'scopeType',
        width: 105,
        render: (scope: ProviderScope) => (
          <Tag color={scope === 'PLATFORM' ? 'geekblue' : 'cyan'}>
            {scope === 'PLATFORM'
              ? t('invoice.providers.scopePlatform', '平台共享')
              : t('invoice.providers.scopeTenant', '租户私有')}
          </Tag>
        ),
      },
      {
        title: t('invoice.providers.enabled', '状态'),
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
        title: t('invoice.providers.lastTestStatus', '最近连通状态'),
        dataIndex: 'lastTestStatus',
        key: 'lastTestStatus',
        width: 125,
        render: (status: string | null | undefined) =>
          status ? (
            <StatusTag
              label={
                status === 'SUCCESS'
                  ? t('invoice.providers.testStatus.ok', '连通正常')
                  : t('invoice.providers.testStatus.fail', '测试失败')
              }
              tone={status === 'SUCCESS' ? 'success' : 'error'}
            />
          ) : (
            <StatusTag label={t('invoice.providers.testStatus.none', '未测试')} tone="neutral" />
          ),
      },
      {
        title: t('invoice.providers.lastTestedAt', '最近测试时间'),
        dataIndex: 'lastTestedAt',
        key: 'lastTestedAt',
        width: 170,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      ...(canManage
        ? [
            {
              title: t('table.actions', '操作'),
              key: 'actions',
              fixed: 'right' as const,
              width: 280,
              render: (_: unknown, row: ProviderConfigView) => {
                const rowWritable = canMutateRow(row);
                return (
                  <TableActions
                    appearance="row"
                    selectedKeys={[row.id]}
                    selectedRows={[row]}
                    buttons={[
                      {
                        key: 'test',
                        sort: 0,
                        icon: 'ThunderboltOutlined',
                        text: t('invoice.providers.test', '测试连接'),
                        loading: testingId === row.id,
                        disabled: busy || hasActiveOverlay,
                        onClick: () => void handleTest(row),
                      },
                      ...(rowWritable && !row.defaultProvider && row.enabled
                        ? [
                            {
                              key: 'setDefault',
                              sort: 1,
                              icon: 'StarOutlined',
                              text: t('invoice.providers.setDefault', '设为默认'),
                              disabled: busy || hasActiveOverlay,
                              onClick: () => void handleSetDefault(row),
                            },
                          ]
                        : []),
                      ...(rowWritable
                        ? [
                            {
                              key: 'edit',
                              sort: 2,
                              icon: 'EditOutlined',
                              text: t('invoice.providers.edit', '编辑'),
                              disabled: busy || hasActiveOverlay,
                              onClick: () => openEdit(row),
                            },
                            {
                              key: 'delete',
                              sort: 3,
                              danger: true,
                              icon: 'DeleteOutlined',
                              text: t('invoice.providers.delete', '删除'),
                              disabled: busy || hasActiveOverlay,
                              onClick: () => {
                                setDeleteError('');
                                setDeletingProvider(structuredClone(row));
                              },
                            },
                          ]
                        : []),
                    ]}
                  />
                );
              },
            },
          ]
        : []),
    ],
    [busy, canManage, canMutateRow, handleSetDefault, handleTest, hasActiveOverlay, locale, openEdit, t, testingId],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        minWidth: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 10,
        overflow: 'hidden',
      }}
    >
      {list.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(list.error, t('invoice.providers.loadFailed', '加载通道列表失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  disabled: busy,
                  onClick: list.retry,
                },
              ]}
            />
          }
        />
      ) : null}

      <DataTable<ProviderConfigView>
        {...list.tableProps}
        fitContainer
        defaultOrder="provided"
        selectable={false}
        rowKey="id"
        storageKey="invoice.providers"
        query={enrichedQuery}
        loading={Boolean(list.tableProps.loading) || loadingCaps}
        columns={list.columns(columns)}
        scroll={{x: 1460}}
        refresh={() => {
          if (!busy) void list.refresh();
        }}
        toolbarExtra={
          canManage ? (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'add',
                  sort: 0,
                  type: 'primary',
                  icon: 'PlusOutlined',
                  text: t('invoice.providers.add', '新增通道'),
                  disabled: busy || hasActiveOverlay,
                  onClick: openCreate,
                },
              ]}
            />
          ) : undefined
        }
      />

      <ProviderDrawer
        open={drawerOpen}
        editing={editingProvider}
        formData={formData}
        canManagePlatformProviders={canManagePlatform}
        saving={saving}
        onChange={setFormData}
        onSubmit={(values) => void handleSave(values)}
        onClose={closeDrawer}
      />

      <DeleteConfirmation
        open={Boolean(deletingProvider)}
        pending={deletingBusy}
        error={deleteError || undefined}
        title={t('invoice.providers.deleteConfirmTitle', '确认删除通道配置')}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deletingBusy) {
            setDeletingProvider(null);
            setDeleteError('');
          }
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {t('invoice.providers.deleteConfirmContent', '确定删除通道“{name}”（{code}）吗？', {
            name: deletingProvider?.name ?? '',
            code: deletingProvider?.code ?? '',
          })}
        </Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function InvoiceProvidersPage() {
  const scope = useQueryScope();
  return <InvoiceProvidersSession key={JSON.stringify(scope)} />;
}
