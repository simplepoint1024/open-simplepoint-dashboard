import type {ColumnsType} from '@simplepoint/components/DataTable';
import {
  resolvePortalText,
  type PortalCapabilitiesView,
  type PortalSummaryView,
} from '@simplepoint/components/Portal';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Space, Tag, Typography} from 'antd';
import {STATUS_TONE} from './portalManageHelpers';

export interface BuildPortalManageColumnsOptions {
  t: (key: string, fallback?: string) => string;
  locale: string;
  busyId: string | null;
  capabilities: PortalCapabilitiesView | null;
  onEdit: (row: PortalSummaryView) => void;
  onPublish: (row: PortalSummaryView) => void;
  onArchive: (row: PortalSummaryView) => void;
  onOpenRevisions: (target: {id: string; name: string}) => void;
  onDuplicate: (row: PortalSummaryView) => void;
  onDelete: (row: PortalSummaryView) => void;
}

export function buildPortalManageColumns({
  t,
  locale,
  busyId,
  capabilities,
  onEdit,
  onPublish,
  onArchive,
  onOpenRevisions,
  onDuplicate,
  onDelete,
}: BuildPortalManageColumnsOptions): ColumnsType<PortalSummaryView> {
  return [
    {
      key: 'name',
      dataIndex: 'name',
      title: t('portal.field.name', '门户名称'),
      width: 240,
      render: (_, row) => (
        <Space size={8}>
          {createIcon(row.icon || 'AppstoreOutlined')}
          <div>
            <Typography.Text strong>
              {resolvePortalText(row.nameLocalization, row.name, locale)}
            </Typography.Text>
            <div>
              <Space size={4} wrap>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {row.code}
                </Typography.Text>
                {row.resourceCode && (
                  <Tag color="geekblue" style={{fontSize: 11, marginInlineEnd: 0}}>
                    {row.resourceCode}
                  </Tag>
                )}
                {row.showInHomeSwitcher === false && (
                  <Tag style={{fontSize: 11, marginInlineEnd: 0}}>
                    {t('portal.field.menuOnlyBadge', '仅菜单')}
                  </Tag>
                )}
              </Space>
            </div>
          </div>
        </Space>
      ),
    },
    {
      key: 'status',
      dataIndex: 'status',
      title: t('portal.field.status', '发布状态'),
      width: 110,
      render: (_, row) => (
        <StatusTag
          tone={STATUS_TONE[row.status] ?? 'neutral'}
          label={
            row.status === 'PUBLISHED'
              ? t('portal.status.PUBLISHED', '已发布')
              : row.status === 'DRAFT'
                ? t('portal.status.DRAFT', '草稿')
                : row.status === 'ARCHIVED'
                  ? t('portal.status.ARCHIVED', '已归档')
                  : row.status
          }
        />
      ),
    },
    {
      key: 'priority',
      dataIndex: 'priority',
      title: t('portal.field.priority', '展示优先级'),
      width: 110,
      render: (priority: number) => <Tag color="blue">{priority}</Tag>,
    },
    {
      key: 'audience',
      dataIndex: 'audience',
      title: t('portal.field.audience', '分发受众'),
      width: 220,
      render: (_, row) => {
        if (!row.audience || row.audience.scope === 'ALL') {
          return <Tag color="green">{t('portal.audience.ALL', '全员可见')}</Tag>;
        }
        return (
          <Space size={4} wrap>
            {row.audience.roleAuthorities.length > 0 && (
              <Tag color="geekblue">
                {t('portal.audience.roles', '角色')} ×{row.audience.roleAuthorities.length}
              </Tag>
            )}
            {row.audience.departmentIds.length > 0 && (
              <Tag color="purple">
                {t('portal.audience.departments', '部门')} ×{row.audience.departmentIds.length}
              </Tag>
            )}
          </Space>
        );
      },
    },
    {
      key: 'widgetCount',
      dataIndex: 'widgetCount',
      title: t('portal.field.widgets', '区块数'),
      width: 90,
      render: (count: number) => <Tag>{count}</Tag>,
    },
    {
      key: 'publishedVersion',
      dataIndex: 'publishedVersion',
      title: t('portal.field.publishedVersion', '版本'),
      width: 90,
      render: (ver?: number | null) => (ver ? `v${ver}` : '—'),
    },
    {
      key: 'updatedAt',
      dataIndex: 'updatedAt',
      title: t('portal.field.updatedAt', '更新时间'),
      width: 170,
      render: (val?: string | null) =>
        val ? formatTemporal(val, {locale, kind: 'datetime'}) : '—',
    },
    {
      key: 'actions',
      title: t('table.actions', '操作'),
      fixed: 'right',
      width: 340,
      render: (_, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          buttons={[
            ...((capabilities?.manageEdit ?? true)
              ? [
                  {
                    key: 'design',
                    sort: 0,
                    icon: 'EditOutlined',
                    text: t('portal.action.edit', '编排'),
                    disabled: busyId === row.id,
                    onClick: () => onEdit(row),
                  },
                ]
              : []),
            ...(row.status !== 'PUBLISHED'
              ? (capabilities?.managePublish ?? true)
                ? [
                    {
                      key: 'publish',
                      sort: 1,
                      icon: 'RocketOutlined',
                      text: t('portal.action.publish', '发布'),
                      disabled: busyId === row.id,
                      onClick: () => onPublish(row),
                    },
                  ]
                : []
              : (capabilities?.manageArchive ?? true)
                ? [
                    {
                      key: 'archive',
                      sort: 1,
                      icon: 'StopOutlined',
                      text: t('portal.action.archive', '归档'),
                      disabled: busyId === row.id,
                      onClick: () => onArchive(row),
                    },
                  ]
                : []),
            ...((capabilities?.manageRevisions ?? true)
              ? [
                  {
                    key: 'revisions',
                    sort: 2,
                    icon: 'HistoryOutlined',
                    text: t('portal.action.revisions', '版本'),
                    disabled: busyId === row.id,
                    onClick: () =>
                      onOpenRevisions({
                        id: row.id,
                        name: resolvePortalText(row.nameLocalization, row.name, locale),
                      }),
                  },
                ]
              : []),
            ...((capabilities?.manageDuplicate ?? true)
              ? [
                  {
                    key: 'duplicate',
                    sort: 3,
                    icon: 'CopyOutlined',
                    text: t('portal.action.duplicate', '复制'),
                    disabled: busyId === row.id,
                    onClick: () => onDuplicate(row),
                  },
                ]
              : []),
            ...((capabilities?.manageDelete ?? true)
              ? [
                  {
                    key: 'delete',
                    sort: 4,
                    icon: 'DeleteOutlined',
                    text: t('portal.action.delete', '删除'),
                    danger: true,
                    disabled: busyId === row.id,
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
