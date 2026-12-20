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
import {Alert, App as AntApp, Tag} from 'antd';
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
  const categoryAdapters = useMemo(
    () => adapters.filter((a) => a.category === selectedCategory),
    [adapters, selectedCategory],
  );
  const selectedAdapter = useMemo(
    () => categoryAdapters.find((a) => a.providerType === String(formData.providerType ?? '')),
    [categoryAdapters, formData.providerType],
  );

  const openCreate = useCallback(() => {
    setActionError('');
    setEditingRow(null);
    setFormData({
      category: 'MESSAGE_BROKER',
      providerType: 'RABBITMQ',
      enabled: true,
      defaultProvider: false,
    });
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: ProviderConfigRow) => {
    setActionError('');
    setEditingRow(row);
    setFormData({
      code: row.code,
      name: row.name,
      category: row.category,
      providerType: row.providerType,
      endpoint: row.endpoint ?? '',
      username: row.username ?? '',
      secret: '',
      namespaceOrVhost: row.namespaceOrVhost ?? '',
      optionsJson: row.optionsJson ?? '',
      enabled: row.enabled,
      defaultProvider: row.defaultProvider,
    });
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
    const payload = {
      code: String(values.code ?? '').trim(),
      name: String(values.name ?? '').trim(),
      category: String(values.category ?? 'MESSAGE_BROKER') as ProviderCategory,
      providerType: String(values.providerType ?? '').trim(),
      endpoint: values.endpoint ? String(values.endpoint).trim() : undefined,
      username: values.username ? String(values.username).trim() : undefined,
      secret: values.secret ? String(values.secret) : undefined,
      namespaceOrVhost: values.namespaceOrVhost ? String(values.namespaceOrVhost).trim() : undefined,
      optionsJson: values.optionsJson ? String(values.optionsJson).trim() : undefined,
      enabled: values.enabled !== false,
      defaultProvider: Boolean(values.defaultProvider),
    };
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
          width: 145,
          render: (val: string) => <Tag color="blue">{val}</Tag>,
        },
        {
          title: t('infra.provider.providerType', '适配器类型'),
          dataIndex: 'providerType',
          key: 'providerType',
          width: 145,
          render: (val: string) => <Tag color="geekblue">{val}</Tag>,
        },
        {title: t('infra.provider.endpoint', '接入地址'), dataIndex: 'endpoint', key: 'endpoint', width: 220, ellipsis: true},
        {title: t('infra.provider.namespaceOrVhost', '命名空间 / VHost'), dataIndex: 'namespaceOrVhost', key: 'namespaceOrVhost', width: 130},
        {
          title: t('infra.provider.enabled', '启用状态'),
          dataIndex: 'enabled',
          key: 'enabled',
          width: 95,
          render: (val: boolean) => (
            <StatusTag tone={val ? 'success' : 'neutral'} label={val ? t('infra.common.yes', '是') : t('infra.common.no', '否')} />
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
    [busy, capabilities.canManageProviders, formatTime, handleTest, list, openEdit, selected, t, testingId],
  );

  const adapterTypeEnum =
    categoryAdapters.length > 0
      ? categoryAdapters.map((a) => a.providerType)
      : selectedCategory === 'MESSAGE_BROKER'
        ? ['RABBITMQ', 'KAFKA', 'ROCKETMQ', 'PULSAR']
        : selectedCategory === 'SERVICE_REGISTRY'
          ? ['CONSUL', 'LOCAL_STANDALONE', 'NACOS', 'EUREKA', 'KUBERNETES']
          : ['CONSUL_KV', 'LOCAL_PROFILE', 'NACOS', 'APOLLO', 'SPRING_CLOUD_CONFIG'];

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
        open={editorOpen}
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
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setEditorOpen(false)},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.common.submit', '确认提交'), loading: busy, onClick: () => formRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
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
          onChange={({formData: next}) => setFormData(next as Record<string, unknown>)}
          onSubmit={({formData: values}) => {
            void handleSave(values as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['code', 'name', 'category', 'providerType'],
            properties: {
              code: {type: 'string', minLength: 2, title: t('infra.provider.code', '连接编码'), readOnly: Boolean(editingRow)},
              name: {type: 'string', minLength: 1, title: t('infra.provider.name', '连接名称')},
              category: {
                type: 'string',
                title: t('infra.provider.category', '中间件分类'),
                enum: ['MESSAGE_BROKER', 'SERVICE_REGISTRY', 'CONFIG_CENTER'],
              },
              providerType: {
                type: 'string',
                title: t('infra.provider.providerType', '适配器类型'),
                enum: adapterTypeEnum,
              },
              endpoint: {type: 'string', title: t('infra.provider.endpoint', '接入地址')},
              username: {type: 'string', title: t('infra.provider.username', '认证账号')},
              secret: {
                type: 'string',
                title: t('infra.provider.secret', '认证密钥 / 令牌'),
                description: editingRow ? t('infra.provider.secretPlaceholder', '留空则保留已有密钥不变') : undefined,
              },
              namespaceOrVhost: {type: 'string', title: t('infra.provider.namespaceOrVhost', '命名空间 / VHost')},
              optionsJson: {type: 'string', title: t('infra.provider.optionsJson', '扩展参数（JSON）')},
              enabled: {type: 'boolean', title: t('infra.provider.enabled', '启用状态')},
              defaultProvider: {type: 'boolean', title: t('infra.provider.defaultProvider', '默认连接器')},
            },
          }}
          uiSchema={{
            secret: {'ui:widget': 'password'},
            optionsJson: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
          }}
        />
      </ResourceDrawer>

      <DeleteConfirmation
        open={Boolean(deletingRow)}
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
