import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Space, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  createInfraProvider,
  deleteInfraProvider,
  fetchInfraAdapters,
  INFRA_BASE,
  testInfraProvider,
  updateInfraProvider,
  type ProviderAdapterDescriptor,
  type ProviderCategory,
  type ProviderConfigRow,
} from '@/api/infra';
import {HealthBadge, useInfraPageContext} from '../infraShared';
import '../infra.css';
import {
  buildCreateProviderFormData,
  buildEditProviderFormData,
  buildProviderFormSchema,
  buildSaveProviderPayload,
  formatAdapterDisplayLabel,
  formatCategoryLabel,
  normalizeProviderFormChange,
  resolveCategoryAdapters,
} from './providerForm';

export default function InfraProvidersPage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedInfraProvidersPage key={scopeKey} />;
}

function ScopedInfraProvidersPage() {
  const {t, capabilities, formatTime} = useInfraPageContext();
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<ProviderConfigRow>(`${INFRA_BASE}/providers`, active);

  const formRef = useRef<SFormHandle>(null);
  const [adapters, setAdapters] = useState<ProviderAdapterDescriptor[]>([]);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingRow, setEditingRow] = useState<ProviderConfigRow | null>(null);
  const [formData, setFormData] = useState<Record<string, unknown>>({});
  const [deletingRow, setDeletingRow] = useState<ProviderConfigRow | null>(null);
  const [busy, setBusy] = useState(false);
  const [testingId, setTestingId] = useState<string | null>(null);
  const [actionError, setActionError] = useState('');

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    fetchInfraAdapters(undefined, controller.signal)
      .then((rows) => {
        if (!controller.signal.aborted) setAdapters(rows);
      })
      .catch(() => {
        if (!controller.signal.aborted) setAdapters([]);
      });
    return () => controller.abort();
  }, [active]);

  const selectedCategory = String(formData.category ?? 'MESSAGE_BROKER') as ProviderCategory;
  const selectedProviderType = String(formData.providerType ?? '');
  const categoryAdapters = useMemo(
    () => resolveCategoryAdapters(adapters, selectedCategory),
    [adapters, selectedCategory],
  );
  const selectedAdapter = useMemo(
    () => categoryAdapters.find((a) => a.providerType === selectedProviderType),
    [categoryAdapters, selectedProviderType],
  );

  const openCreate = useCallback(() => {
    setActionError('');
    setEditingRow(null);
    setFormData(buildCreateProviderFormData(adapters));
    setEditorOpen(true);
  }, [adapters]);

  const openEdit = useCallback((row: ProviderConfigRow) => {
    setActionError('');
    setEditingRow(row);
    setFormData(buildEditProviderFormData(row));
    setEditorOpen(true);
  }, []);

  const handleTest = useCallback(
    async (row: ProviderConfigRow) => {
      setTestingId(row.id);
      try {
        const result = await testInfraProvider(row.id);
        message.info(`${result.providerCode} [${result.status}] (${result.latencyMs}ms): ${result.message}`);
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('infra.common.loadFailed', '测试失败')));
      } finally {
        setTestingId(null);
      }
    },
    [list, message, t],
  );

  const handleSave = async (values: Record<string, unknown>) => {
    setBusy(true);
    setActionError('');
    const payload = buildSaveProviderPayload(values);
    try {
      if (editingRow) {
        await updateInfraProvider(editingRow.id, payload);
      } else {
        await createInfraProvider(payload);
      }
      message.success(t('infra.provider.saved', '连接器配置已保存'));
      setEditorOpen(false);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '保存失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleDelete = async () => {
    if (!deletingRow) return;
    setBusy(true);
    setActionError('');
    try {
      await deleteInfraProvider(deletingRow.id);
      message.success(t('infra.provider.deleted', '连接器配置已删除'));
      setDeletingRow(null);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '删除失败')));
    } finally {
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnsType<ProviderConfigRow>>(
    () =>
      list.columns([
        {title: t('infra.provider.code', '连接编码'), dataIndex: 'code', key: 'code', width: 160},
        {title: t('infra.provider.name', '连接名称'), dataIndex: 'name', key: 'name', width: 180},
        {
          title: t('infra.provider.category', '中间件分类'),
          dataIndex: 'category',
          key: 'category',
          width: 135,
          render: (val: string) => <Tag color="blue">{formatCategoryLabel(t, val)}</Tag>,
        },
        {
          title: t('infra.provider.providerType', '适配器类型'),
          dataIndex: 'providerType',
          key: 'providerType',
          width: 220,
          ellipsis: true,
          render: (val: string, row) => (
            <Tag color="geekblue">{formatAdapterDisplayLabel(adapters, row.category, val)}</Tag>
          ),
        },
        {
          title: t('infra.provider.endpoint', '接入地址'),
          dataIndex: 'endpoint',
          key: 'endpoint',
          width: 220,
          ellipsis: true,
        },
        {
          title: t('infra.provider.namespaceOrVhost', '命名空间 / VHost'),
          dataIndex: 'namespaceOrVhost',
          key: 'namespaceOrVhost',
          width: 140,
        },
        {
          title: t('infra.provider.enabled', '启用状态'),
          dataIndex: 'enabled',
          key: 'enabled',
          width: 95,
          render: (val: boolean) => (
            <StatusTag
              tone={val ? 'success' : 'neutral'}
              label={val ? t('infra.common.yes', '是') : t('infra.common.no', '否')}
            />
          ),
        },
        {
          title: t('infra.provider.defaultProvider', '默认'),
          dataIndex: 'defaultProvider',
          key: 'defaultProvider',
          width: 85,
          render: (val: boolean) => (val ? <Tag color="gold">{t('infra.provider.defaultProvider', '默认')}</Tag> : '—'),
        },
        {
          title: t('infra.provider.healthStatus', '健康状态'),
          dataIndex: 'healthStatus',
          key: 'healthStatus',
          width: 110,
          render: (val: string) => <HealthBadge status={val} />,
        },
        {
          title: t('infra.provider.lastCheckedAt', '最近探测时间'),
          dataIndex: 'lastCheckedAt',
          key: 'lastCheckedAt',
          width: 170,
          render: (val: string) => formatTime(val),
        },
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 260,
          render: (_, row) => {
            if (!capabilities.canManageProviders) return '—';
            const btns: TableButtonProps[] = [
              {
                key: 'test',
                sort: 1,
                icon: 'ApiOutlined',
                text: t('infra.provider.action.test', '连通测试'),
                loading: testingId === row.id,
                disabled: !selected || busy,
                onClick: () => {
                  void handleTest(row);
                },
              },
              {
                key: 'edit',
                sort: 2,
                icon: 'EditOutlined',
                text: t('table.button.edit', '编辑'),
                disabled: !selected || busy,
                onClick: () => openEdit(row),
              },
              {
                key: 'delete',
                sort: 3,
                icon: 'DeleteOutlined',
                danger: true,
                text: t('table.button.delete', '删除'),
                disabled: !selected || busy,
                onClick: () => {
                  setActionError('');
                  setDeletingRow(row);
                },
              },
            ];
            return (
              <TableActions<ProviderConfigRow>
                appearance="row"
                selectedKeys={[row.id]}
                selectedRows={[row]}
                buttons={btns}
              />
            );
          },
        },
      ]),
    [adapters, busy, capabilities.canManageProviders, formatTime, handleTest, list, openEdit, selected, t, testingId],
  );

  const {schema: formSchema, uiSchema: formUiSchema} = useMemo(
    () =>
      buildProviderFormSchema({
        t,
        editingRow,
        category: selectedCategory,
        providerType: selectedProviderType,
        categoryAdapters,
      }),
    [categoryAdapters, editingRow, selectedCategory, selectedProviderType, t],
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
        <DataTable<ProviderConfigRow>
          {...list.tableProps}
          fitContainer
          rowKey="id"
          defaultOrder="provided"
          selectable={false}
          columns={columns}
          scroll={{x: 'max-content'}}
          toolbarExtra={
            capabilities.canManageProviders ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'add',
                    sort: 1,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('infra.provider.action.create', '新增连接器'),
                    disabled: !selected || busy,
                    onClick: openCreate,
                  },
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <ResourceDrawer
        open={editorOpen && selected}
        placement="right"
        defaultWidth={680}
        locked={busy}
        title={
          editingRow
            ? `${t('infra.provider.drawer.edit', '编辑中间件连接器')} · ${editingRow.code}`
            : t('infra.provider.drawer.create', '新增中间件连接器')
        }
        onClose={() => setEditorOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('infra.common.cancel', '取消'),
                disabled: busy,
                onClick: () => setEditorOpen(false),
              },
              {
                key: 'submit',
                sort: 2,
                type: 'primary',
                text: t('infra.common.submit', '确认提交'),
                loading: busy,
                onClick: () => formRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        {selectedAdapter && (
          <Space size={8} wrap style={{marginBottom: 12}}>
            <StatusTag
              tone={selectedAdapter.implemented ? 'success' : 'warning'}
              label={
                selectedAdapter.implemented
                  ? t('infra.provider.adapter.implemented', '一级生产适配器已就绪')
                  : t('infra.provider.adapter.reserved', 'SPI 预留扩展点')
              }
            />
            {selectedAdapter.implemented && (
              <Tag color={selectedAdapter.supportsWrite ? 'blue' : 'default'}>
                {selectedAdapter.supportsWrite
                  ? t('infra.provider.adapter.readWrite', '支持读写与运维操作')
                  : t('infra.provider.adapter.readOnly', '支持只读探测与监控')}
              </Tag>
            )}
          </Space>
        )}
        {selectedAdapter && !selectedAdapter.implemented && (
          <Alert
            type="warning"
            showIcon
            title={t('infra.provider.notImplementedHint', '该适配器类型为预留扩展点，待接入对应中间件插件后可启用')}
            style={{marginBottom: 12}}
          />
        )}
        <SForm
          ref={formRef}
          hideSubmit
          disabled={busy}
          formData={formData}
          onChange={({formData: next}) =>
            setFormData((prev) => normalizeProviderFormChange(prev, next as Record<string, unknown>, adapters))
          }
          onSubmit={({formData: values}) => {
            void handleSave(values as Record<string, unknown>);
          }}
          schema={formSchema}
          uiSchema={formUiSchema}
        />
      </ResourceDrawer>

      <DeleteConfirmation
        open={Boolean(deletingRow) && selected}
        pending={busy}
        error={actionError}
        onConfirm={() => {
          void handleDelete();
        }}
        onCancel={() => setDeletingRow(null)}
      >
        {`${t('infra.provider.deleteConfirm', '确认删除中间件连接器？')} ${deletingRow?.name ?? ''} (${deletingRow?.code ?? ''})`}
      </DeleteConfirmation>
    </div>
  );
}
