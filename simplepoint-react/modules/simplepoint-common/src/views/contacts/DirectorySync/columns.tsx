import type {ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {Tag, Typography} from 'antd';
import type {DirectoryConnectorView} from '@/api/directorySync';
import {type TranslateFn, connectorTypeColor, connectorTypeLabel, syncModeLabel, syncStatusMeta} from './model';

export interface ConnectorColumnsOptions {
  t: TranslateFn;
  locale: string;
  canView: boolean;
  canManage: boolean;
  busy: boolean;
  testingId: string | null;
  previewingId: string | null;
  syncingId: string | null;
  onTest: (row: DirectoryConnectorView) => void;
  onPreview: (row: DirectoryConnectorView) => void;
  onSync: (row: DirectoryConnectorView) => void;
  onViewLogs: (row: DirectoryConnectorView) => void;
  onEdit: (row: DirectoryConnectorView) => void;
  onDelete: (row: DirectoryConnectorView) => void;
}

export function buildConnectorColumns({
  t,
  locale,
  canView,
  canManage,
  busy,
  testingId,
  previewingId,
  syncingId,
  onTest,
  onPreview,
  onSync,
  onViewLogs,
  onEdit,
  onDelete,
}: ConnectorColumnsOptions): ColumnsType<DirectoryConnectorView> {
  return [
    {
      title: t('contacts.connectors.field.code', '编码'),
      dataIndex: 'code',
      key: 'code',
      width: 145,
      render: (val: string) => <Typography.Text code>{val}</Typography.Text>,
    },
    {
      title: t('contacts.connectors.field.name', '名称'),
      dataIndex: 'name',
      key: 'name',
      width: 180,
    },
    {
      title: t('contacts.connectors.field.type', '目录类型'),
      dataIndex: 'connectorType',
      key: 'connectorType',
      width: 115,
      render: (val: DirectoryConnectorView['connectorType']) => (
        <Tag color={connectorTypeColor(val)}>{connectorTypeLabel(val, t)}</Tag>
      ),
    },
    {
      title: t('contacts.connectors.field.endpointUrl', '接口地址'),
      dataIndex: 'endpointUrl',
      key: 'endpointUrl',
      width: 220,
      ellipsis: true,
      render: (val: string | null | undefined) => val || '—',
    },
    {
      title: t('contacts.connectors.field.corpOrTenantId', '企业 / 租户标识'),
      dataIndex: 'corpOrTenantId',
      key: 'corpOrTenantId',
      width: 150,
      ellipsis: true,
      render: (val: string | null | undefined) => val || '—',
    },
    {
      title: t('contacts.connectors.field.syncMode', '同步策略'),
      dataIndex: 'syncMode',
      key: 'syncMode',
      width: 165,
      render: (val: DirectoryConnectorView['syncMode']) => syncModeLabel(val, t),
    },
    {
      title: t('contacts.connectors.field.enabled', '启用状态'),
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
      title: t('contacts.connectors.field.lastSyncStatus', '最近同步'),
      dataIndex: 'lastSyncStatus',
      key: 'lastSyncStatus',
      width: 105,
      render: (val: DirectoryConnectorView['lastSyncStatus']) => {
        const meta = syncStatusMeta(val, t);
        return <StatusTag label={meta.label} tone={meta.tone} />;
      },
    },
    {
      title: t('contacts.connectors.field.lastSyncAt', '最近同步时间'),
      dataIndex: 'lastSyncAt',
      key: 'lastSyncAt',
      width: 165,
      render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
    },
    {
      title: t('contacts.connectors.field.lastSyncSummary', '最近摘要'),
      dataIndex: 'lastSyncSummary',
      key: 'lastSyncSummary',
      width: 220,
      ellipsis: true,
      render: (val: string | null | undefined) => val || '—',
    },
    {
      title: t('tenant.resources.createdAt', '创建时间'),
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 165,
      render: (val: string) => formatDateTime(val, locale),
    },
    {
      title: t('table.actions', '操作'),
      key: 'actions',
      fixed: 'right',
      width: 340,
      render: (_: unknown, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          buttons={[
            ...(canManage
              ? [
                  {
                    key: 'testConnection',
                    sort: 0,
                    icon: 'ApiOutlined',
                    text: t('contacts.connectors.action.test', '测试连通'),
                    loading: testingId === row.id,
                    disabled: busy,
                    onClick: () => onTest(row),
                  },
                  {
                    key: 'previewSync',
                    sort: 1,
                    icon: 'EyeOutlined',
                    text: t('contacts.connectors.action.preview', '演练预览'),
                    loading: previewingId === row.id,
                    disabled: busy,
                    onClick: () => onPreview(row),
                  },
                  {
                    key: 'executeSync',
                    sort: 2,
                    icon: 'SyncOutlined',
                    text: t('contacts.connectors.action.sync', '立即同步'),
                    loading: syncingId === row.id,
                    disabled: busy || !row.enabled,
                    onClick: () => onSync(row),
                  },
                ]
              : []),
            ...(canView
              ? [
                  {
                    key: 'viewLogs',
                    sort: 3,
                    icon: 'HistoryOutlined',
                    text: t('contacts.connectors.action.logs', '日志'),
                    disabled: busy,
                    onClick: () => onViewLogs(row),
                  },
                ]
              : []),
            ...(canManage
              ? [
                  {
                    key: 'edit',
                    sort: 4,
                    icon: 'EditOutlined',
                    text: t('table.button.edit', '编辑'),
                    disabled: busy,
                    onClick: () => onEdit(row),
                  },
                  {
                    key: 'delete',
                    sort: 5,
                    icon: 'DeleteOutlined',
                    text: t('table.button.delete', '删除'),
                    danger: true,
                    disabled: busy,
                    onClick: () => onDelete(row),
                  },
                ]
              : []),
          ]}
        />
      ),
    },
  ];
}
