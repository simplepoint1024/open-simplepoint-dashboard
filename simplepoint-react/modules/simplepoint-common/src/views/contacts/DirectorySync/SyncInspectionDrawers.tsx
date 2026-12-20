import DataTable, {type ColumnsType, type QuerySchema, type TableQueryState} from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePage} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, toPagination} from '@simplepoint/shared/types/request';
import {Alert, Descriptions, Space, Tag, Typography} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {
  DIRECTORY_SYNC_LOGS_PAGE_URL,
  type DirectoryConnectorView,
  type DirectorySyncDiffItem,
  type DirectorySyncExecutionView,
  type DirectorySyncLogView,
  directorySyncApi,
} from '@/api/directorySync';
import {
  ALL_CONNECTOR_TYPES,
  SYNC_MODES,
  connectorTypeColor,
  connectorTypeLabel,
  diffActionMeta,
  enrichQueryEnums,
  logToExecutionView,
  parseDiffPreviewJson,
  syncModeLabel,
  syncStatusMeta,
} from './model';

interface SyncPreviewDrawerProps {
  open: boolean;
  connector: DirectoryConnectorView | null;
  execution: DirectorySyncExecutionView | null;
  canExecuteSync: boolean;
  syncing: boolean;
  onExecuteSync?: (connector: DirectoryConnectorView) => void;
  onClose: () => void;
}

export function SyncPreviewDrawer({
  open,
  connector,
  execution,
  canExecuteSync,
  syncing,
  onExecuteSync,
  onClose,
}: SyncPreviewDrawerProps) {
  const {t, locale} = useI18n();
  const pageSelected = usePageSelected();
  const visible = pageSelected && open && Boolean(execution);

  const columns = useMemo<ColumnsType<DirectorySyncDiffItem>>(
    () => [
      {
        title: t('contacts.connectors.diff.action', '变更动作'),
        dataIndex: 'action',
        key: 'action',
        width: 95,
        render: (val: string) => {
          const meta = diffActionMeta(val, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('contacts.connectors.diff.name', '姓名'),
        dataIndex: 'name',
        key: 'name',
        width: 130,
      },
      {
        title: t('contacts.connectors.diff.department', '部门'),
        dataIndex: 'department',
        key: 'department',
        width: 150,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('contacts.connectors.diff.phone', '手机号'),
        dataIndex: 'phone',
        key: 'phone',
        width: 140,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('contacts.connectors.diff.email', '邮箱'),
        dataIndex: 'email',
        key: 'email',
        width: 190,
        ellipsis: true,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('contacts.connectors.diff.changedFields', '变更字段'),
        dataIndex: 'changedFields',
        key: 'changedFields',
        width: 180,
        render: (fields: string[] | undefined) =>
          fields && fields.length > 0 ? (
            <Space size={4} wrap>
              {fields.map((field) => (
                <Tag key={field}>{field}</Tag>
              ))}
            </Space>
          ) : (
            '—'
          ),
      },
      {
        title: t('contacts.connectors.diff.externalKey', '外部标识'),
        dataIndex: 'externalKey',
        key: 'externalKey',
        width: 180,
        ellipsis: true,
        render: (val: string) => <Typography.Text code>{val}</Typography.Text>,
      },
    ],
    [t],
  );

  const localFields = useMemo(
    () => ({
      action: {
        type: 'string' as const,
        label: t('contacts.connectors.diff.action', '变更动作'),
        enum: ['CREATE', 'UPDATE', 'SKIP'],
      },
      name: {type: 'string' as const, label: t('contacts.connectors.diff.name', '姓名')},
      department: {type: 'string' as const, label: t('contacts.connectors.diff.department', '部门')},
      phone: {type: 'string' as const, label: t('contacts.connectors.diff.phone', '手机号')},
      email: {type: 'string' as const, label: t('contacts.connectors.diff.email', '邮箱')},
      externalKey: {type: 'string' as const, label: t('contacts.connectors.diff.externalKey', '外部标识')},
    }),
    [t],
  );

  const statusMeta = execution ? syncStatusMeta(execution.status, t) : null;
  const allowRunSync =
    Boolean(connector) &&
    Boolean(execution) &&
    execution?.mode === 'DRY_RUN' &&
    canExecuteSync &&
    Boolean(connector?.enabled) &&
    Boolean(onExecuteSync);

  return (
    <ResourceDrawer
      open={visible}
      placement="right"
      defaultWidth={920}
      locked={syncing}
      title={
        execution
          ? `${
              execution.mode === 'DRY_RUN'
                ? t('contacts.connectors.previewTitle', '目录同步 Dry-Run 差异预览')
                : t('contacts.connectors.syncResultTitle', '目录同步执行结果')
            }${connector ? ` · ${connector.name}` : ''}`
          : t('contacts.connectors.previewTitle', '目录同步差异预览')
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
              disabled: syncing,
              onClick: onClose,
            },
            ...(allowRunSync && connector && onExecuteSync
              ? [
                  {
                    key: 'executeSync',
                    sort: 1,
                    type: 'primary' as const,
                    icon: 'SyncOutlined',
                    text: t('contacts.connectors.action.sync', '立即执行同步'),
                    loading: syncing,
                    onClick: () => onExecuteSync(connector),
                  },
                ]
              : []),
          ]}
        />
      }
    >
      {execution ? (
        <div style={{display: 'flex', flexDirection: 'column', gap: 12, flex: 1, minHeight: 0}}>
          <Descriptions size="small" column={4} bordered>
            <Descriptions.Item label={t('contacts.connectors.field.type', '目录类型')}>
              <Tag color={connectorTypeColor(execution.connectorType)}>
                {connectorTypeLabel(execution.connectorType, t)}
              </Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.field.syncMode', '执行模式')}>
              {syncModeLabel(execution.mode, t)}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.status', '状态')}>
              {statusMeta ? <StatusTag label={statusMeta.label} tone={statusMeta.tone} /> : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.finishedAt', '完成时间')}>
              {execution.finishedAt ? formatDateTime(execution.finishedAt, locale) : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.departmentsFetched', '拉取部门')}>
              {execution.departmentsFetched}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.usersFetched', '拉取成员')}>
              {execution.usersFetched}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.createdUpdated', '新增 / 更新')}>
              {`${execution.createdCount} / ${execution.updatedCount}`}
            </Descriptions.Item>
            <Descriptions.Item label={t('contacts.connectors.logs.skippedCount', '跳过')}>
              {execution.skippedCount}
            </Descriptions.Item>
          </Descriptions>

          {execution.errorMessage ? <Alert type="error" showIcon title={execution.errorMessage} /> : null}

          <div style={{flex: 1, minHeight: 320}}>
            <DataTable<DirectorySyncDiffItem>
              rowKey="externalKey"
              fitContainer
              defaultOrder="provided"
              selectable={false}
              storageKey="contacts.connectors.diffPreview"
              columns={columns}
              dataSource={execution.diffPreview}
              query={{mode: 'local', scope: 'complete', fields: localFields}}
            />
          </div>
        </div>
      ) : null}
    </ResourceDrawer>
  );
}

interface SyncLogsDrawerProps {
  open: boolean;
  connector: DirectoryConnectorView | null;
  onInspectLog: (execution: DirectorySyncExecutionView) => void;
  onClose: () => void;
}

export function SyncLogsDrawer({open, connector, onInspectLog, onClose}: SyncLogsDrawerProps) {
  const {t, locale} = useI18n();
  const pageSelected = usePageSelected();
  const visible = pageSelected && open;
  const connectorId = connector?.id ?? null;

  const [state, setState] = useState<TableQueryState>({filters: {}});
  const [pagination, setPagination] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});

  useEffect(() => {
    setState({filters: {}});
    setPagination({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  }, [connectorId, open]);

  const schemaResult = useSchema(DIRECTORY_SYNC_LOGS_PAGE_URL, {enabled: visible, retry: false});
  const baseSchema = schemaResult.data?.schema?.['x-query']
    ? (schemaResult.data.schema as unknown as QuerySchema)
    : undefined;

  const enrichedSchema = useMemo(
    () =>
      enrichQueryEnums(baseSchema, {
        connectorType: ALL_CONNECTOR_TYPES.map((type) => ({const: type, title: connectorTypeLabel(type, t)})),
        mode: SYNC_MODES.map((mode) => ({const: mode, title: syncModeLabel(mode, t)})),
        status: [
          {const: 'SUCCEEDED', title: syncStatusMeta('SUCCEEDED', t).label},
          {const: 'FAILED', title: syncStatusMeta('FAILED', t).label},
        ],
      }),
    [baseSchema, t],
  );

  const logsQuery = usePage<DirectorySyncLogView>(
    [DIRECTORY_SYNC_LOGS_PAGE_URL, connectorId ?? 'all', state, pagination],
    async ({signal}) => {
      const params = {
        ...transportFilters(state.filters),
        ...pagination,
        ...(state.sort ? {sort: state.sort} : {}),
      };
      const raw = connectorId
        ? await directorySyncApi.connectorLogsPage(connectorId, params, signal)
        : await directorySyncApi.logsPage(params, signal);
      return normalizePage(raw, pagination.size);
    },
    {enabled: visible && Boolean(baseSchema), retry: false},
  );

  const page =
    logsQuery.data ??
    normalizePage<DirectorySyncLogView>({content: [], totalElements: 0, number: 0, size: pagination.size});
  const loadError = schemaResult.error ?? logsQuery.error;

  const columns = useMemo<ColumnsType<DirectorySyncLogView>>(
    () => [
      {
        title: t('contacts.connectors.field.type', '目录类型'),
        dataIndex: 'connectorType',
        key: 'connectorType',
        width: 110,
        render: (val: DirectorySyncLogView['connectorType']) => (
          <Tag color={connectorTypeColor(val)}>{connectorTypeLabel(val, t)}</Tag>
        ),
      },
      {
        title: t('contacts.connectors.field.syncMode', '执行模式'),
        dataIndex: 'mode',
        key: 'mode',
        width: 150,
        render: (val: DirectorySyncLogView['mode']) => syncModeLabel(val, t),
      },
      {
        title: t('contacts.connectors.logs.status', '状态'),
        dataIndex: 'status',
        key: 'status',
        width: 95,
        render: (val: DirectorySyncLogView['status']) => {
          const meta = syncStatusMeta(val, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('contacts.connectors.logs.departmentsFetched', '部门'),
        dataIndex: 'departmentsFetched',
        key: 'departmentsFetched',
        width: 75,
      },
      {
        title: t('contacts.connectors.logs.usersFetched', '成员'),
        dataIndex: 'usersFetched',
        key: 'usersFetched',
        width: 75,
      },
      {
        title: t('contacts.connectors.logs.createdCount', '新增'),
        dataIndex: 'createdCount',
        key: 'createdCount',
        width: 75,
      },
      {
        title: t('contacts.connectors.logs.updatedCount', '更新'),
        dataIndex: 'updatedCount',
        key: 'updatedCount',
        width: 75,
      },
      {
        title: t('contacts.connectors.logs.skippedCount', '跳过'),
        dataIndex: 'skippedCount',
        key: 'skippedCount',
        width: 75,
      },
      {
        title: t('contacts.connectors.logs.errorMessage', '错误信息'),
        dataIndex: 'errorMessage',
        key: 'errorMessage',
        width: 200,
        ellipsis: true,
        render: (val: string | null | undefined) => val || '—',
      },
      {
        title: t('contacts.connectors.logs.startedAt', '开始时间'),
        dataIndex: 'startedAt',
        key: 'startedAt',
        width: 165,
        render: (val: string) => formatDateTime(val, locale),
      },
      {
        title: t('contacts.connectors.logs.finishedAt', '结束时间'),
        dataIndex: 'finishedAt',
        key: 'finishedAt',
        width: 165,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 120,
        render: (_: unknown, row) => {
          const diffCount = parseDiffPreviewJson(row.diffPreviewJson).length;
          return (
            <TableActions
              appearance="row"
              selectedKeys={[row.id]}
              selectedRows={[row]}
              buttons={[
                {
                  key: 'inspectDiff',
                  sort: 0,
                  icon: 'EyeOutlined',
                  text:
                    diffCount > 0
                      ? t('contacts.connectors.logs.inspectDiffCount', '差异 ({count})', {count: diffCount})
                      : t('contacts.connectors.logs.inspectDiff', '详情'),
                  onClick: () => onInspectLog(logToExecutionView(row)),
                },
              ]}
            />
          );
        },
      },
    ],
    [locale, onInspectLog, t],
  );

  return (
    <ResourceDrawer
      open={visible}
      placement="right"
      defaultWidth={1020}
      title={
        connector
          ? `${t('contacts.connectors.logs.title', '目录同步执行日志')} · ${connector.name}`
          : t('contacts.connectors.logs.allTitle', '全部目录同步执行日志')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[{key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose}]}
        />
      }
    >
      <div style={{display: 'flex', flexDirection: 'column', gap: 10, flex: 1, minHeight: 0}}>
        {loadError ? (
          <Alert
            type="error"
            showIcon
            title={resolveApiErrorMessage(loadError, t('contacts.connectors.logs.loadFailed', '加载同步日志失败'))}
          />
        ) : null}
        <div style={{flex: 1, minHeight: 360}}>
          <DataTable<DirectorySyncLogView>
            rowKey="id"
            fitContainer
            defaultOrder="provided"
            selectable={false}
            storageKey="contacts.connectors.logs"
            columns={columns}
            dataSource={loadError ? [] : page.content}
            loading={logsQuery.isFetching || schemaResult.isFetching}
            scroll={{x: 1360}}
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
              void logsQuery.refetch();
            }}
          />
        </div>
      </div>
    </ResourceDrawer>
  );
}
