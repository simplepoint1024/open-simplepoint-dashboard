import type {ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import type {CardViewConfig} from '@simplepoint/components/Table/CardView';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {Space, Tag, Tooltip, Typography} from 'antd';
import type {GlobalToken} from 'antd/es/theme/interface';
import {
  getExtensionTypeMeta,
  getPluginTierMeta,
  getTenantStatusPresentation,
  resolvePluginText,
  type ExtensionType,
  type PluginExtensionView,
  type PluginTier,
  type TenantActivationStatus,
  type TenantPluginView,
} from '@/api/plugins';
import {groupExtensionsByType, renderPluginAvatar, type TranslateFn} from '../../components/pluginShared';

export const TENANT_CARDS_CONFIG: CardViewConfig = {
  minWidth: 320,
  titleKey: 'name',
  subtitleKey: 'pluginId',
  statusKey: 'activationStatus',
  fieldKeys: ['tier', 'availableVersion', 'vendor', 'extensions', 'activatedAt'],
};

export interface BuildTenantActionsParams {
  t: TranslateFn;
  busy: boolean;
  resumingPluginId: string | null;
  canManageTenant: boolean;
  onDetail: (plugin: TenantPluginView) => void;
  onInstall: (plugin: TenantPluginView) => void;
  onSuspend: (plugin: TenantPluginView) => void;
  onResume: (plugin: TenantPluginView) => void;
  onUninstall: (plugin: TenantPluginView) => void;
}

export function buildTenantPluginActions(
  plugin: TenantPluginView,
  {
    t,
    busy,
    resumingPluginId,
    canManageTenant,
    onDetail,
    onInstall,
    onSuspend,
    onResume,
    onUninstall,
  }: BuildTenantActionsParams,
): TableButtonProps[] {
  const status = plugin.activationStatus;
  const isResuming = resumingPluginId === plugin.pluginId;

  const detailBtn: TableButtonProps = {
    key: 'detail',
    sort: 2,
    icon: 'EyeOutlined',
    text: t('plugins.action.detail', '详情'),
    disabled: busy && !isResuming,
    onClick: () => onDetail(plugin),
  };

  if (!canManageTenant) {
    return [detailBtn];
  }

  if (status === 'ACTIVE') {
    return [
      {...detailBtn, sort: 1},
      {
        key: 'suspend',
        sort: 2,
        icon: 'PauseCircleOutlined',
        text: t('plugins.action.disable', '停用'),
        disabled: busy,
        onClick: () => onSuspend(plugin),
      },
      {
        key: 'uninstall',
        sort: 3,
        danger: true,
        icon: 'DeleteOutlined',
        text: t('plugins.center.action.safeUninstall', '安全卸载'),
        disabled: busy,
        onClick: () => onUninstall(plugin),
      },
    ];
  }

  if (status === 'SUSPENDED') {
    return [
      {
        key: 'resume',
        sort: 1,
        type: 'primary',
        icon: 'PlayCircleOutlined',
        text: t('plugins.center.action.resume', '恢复启用'),
        loading: isResuming,
        disabled: busy && !isResuming,
        onClick: () => onResume(plugin),
      },
      detailBtn,
      {
        key: 'uninstall',
        sort: 3,
        danger: true,
        icon: 'DeleteOutlined',
        text: t('plugins.center.action.safeUninstall', '安全卸载'),
        disabled: busy,
        onClick: () => onUninstall(plugin),
      },
    ];
  }

  return [
    {
      key: 'install',
      sort: 1,
      type: 'primary',
      icon: 'CloudDownloadOutlined',
      text: t('plugins.center.action.install', '一键安装'),
      disabled: busy || !plugin.availableForInstall,
      onClick: () => onInstall(plugin),
    },
    detailBtn,
  ];
}

export interface BuildTenantColumnsParams extends BuildTenantActionsParams {
  locale: string;
  token: GlobalToken;
}

export function buildTenantColumns(params: BuildTenantColumnsParams): ColumnsType<TenantPluginView> {
  const {t, locale, token, canManageTenant} = params;

  return [
    {
      key: 'name',
      title: t('plugins.tenant.name', '插件名称'),
      dataIndex: 'name',
      width: 260,
      render: (_: unknown, plugin) => {
        const displayName = resolvePluginText(plugin.nameLocalization, plugin.name, locale);
        const displaySummary = resolvePluginText(plugin.summaryLocalization, plugin.summary, locale);
        return (
          <Space align="start" size={10}>
            {renderPluginAvatar(plugin.icon, plugin.tier, token, 34)}
            <div style={{minWidth: 0}}>
              <Space size={6} wrap>
                <Typography.Text strong>{displayName}</Typography.Text>
                {plugin.tenantOwned ? <Tag color="gold">自建</Tag> : null}
              </Space>
              {displaySummary ? (
                <Typography.Text
                  type="secondary"
                  ellipsis={{tooltip: displaySummary}}
                  style={{fontSize: 12, maxWidth: 195, display: 'block'}}
                >
                  {displaySummary}
                </Typography.Text>
              ) : null}
            </div>
          </Space>
        );
      },
    },
    {
      key: 'pluginId',
      title: t('plugins.tenant.pluginId', '插件标识'),
      dataIndex: 'pluginId',
      width: 205,
      ellipsis: true,
      render: (pluginId: string) => (
        <Typography.Text code style={{fontSize: 12}}>
          {pluginId}
        </Typography.Text>
      ),
    },
    {
      key: 'tier',
      title: t('plugins.tenant.tier', '运行层级'),
      dataIndex: 'tier',
      width: 125,
      render: (tier: PluginTier) => {
        const meta = getPluginTierMeta(tier);
        return (
          <Tooltip title={meta.description}>
            <Tag color={meta.color}>{meta.label}</Tag>
          </Tooltip>
        );
      },
    },
    {
      key: 'availableVersion',
      title: t('plugins.tenant.availableVersion', '版本'),
      dataIndex: 'availableVersion',
      width: 145,
      render: (_: unknown, plugin) => {
        const displayVersion = plugin.installedVersion || plugin.availableVersion;
        const hasNewer =
          Boolean(plugin.installedVersion) &&
          Boolean(plugin.availableVersion) &&
          plugin.installedVersion !== plugin.availableVersion;
        return (
          <Space size={4} wrap>
            <Tag style={{marginInlineEnd: 0}}>v{displayVersion}</Tag>
            {hasNewer ? (
              <Tooltip title={`平台最新版本 v${plugin.availableVersion}`}>
                <Tag color="blue" style={{marginInlineEnd: 0}}>
                  新版 v{plugin.availableVersion}
                </Tag>
              </Tooltip>
            ) : null}
          </Space>
        );
      },
    },
    {
      key: 'vendor',
      title: t('plugins.tenant.vendor', '发行厂商'),
      dataIndex: 'vendor',
      width: 140,
      ellipsis: true,
      render: (vendor: string | null | undefined) => vendor || '—',
    },
    {
      key: 'extensions',
      title: t('plugins.governance.col.extensions', '扩展能力'),
      dataIndex: 'extensions',
      width: 195,
      render: (_: unknown, plugin) => {
        const groups = groupExtensionsByType(plugin.extensions);
        if (groups.length === 0) {
          return (
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              标准业务扩展能力
            </Typography.Text>
          );
        }
        return (
          <Space size={[4, 4]} wrap>
            {groups.slice(0, 2).map((group) => (
              <Tooltip key={group.type} title={group.items.map((i) => i.title).join('、')}>
                <Tag color={group.meta.color} style={{marginInlineEnd: 0, fontSize: 11}}>
                  {group.meta.shortLabel}
                  {group.items.length > 1 ? ` · ${group.items.length}` : ''}
                </Tag>
              </Tooltip>
            ))}
            {groups.length > 2 ? (
              <Tooltip
                title={groups
                  .slice(2)
                  .map((g) => g.meta.label)
                  .join('、')}
              >
                <Tag style={{marginInlineEnd: 0, fontSize: 11}}>+{groups.length - 2}</Tag>
              </Tooltip>
            ) : null}
          </Space>
        );
      },
    },
    {
      key: 'activationStatus',
      title: t('plugins.tenant.activationStatus', '工作空间状态'),
      dataIndex: 'activationStatus',
      width: 115,
      render: (status: TenantActivationStatus | null | undefined) => {
        const presentation = getTenantStatusPresentation(status);
        return <StatusTag label={presentation.label} tone={presentation.tone} />;
      },
    },
    {
      key: 'activatedAt',
      title: t('plugins.tenant.activatedAt', '启用时间'),
      dataIndex: 'activatedAt',
      width: 170,
      render: (value: string | null | undefined) => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'actions',
      title: t('table.actions', '操作'),
      width: canManageTenant ? 235 : 100,
      fixed: 'right',
      render: (_: unknown, plugin) => (
        <TableActions
          appearance="row"
          selectedKeys={[plugin.pluginId]}
          selectedRows={[plugin]}
          buttons={buildTenantPluginActions(plugin, params)}
        />
      ),
    },
  ];
}

export function buildTenantDetailExtensionColumns(): ColumnsType<PluginExtensionView> {
  return [
    {
      key: 'extensionType',
      title: '能力分类',
      dataIndex: 'extensionType',
      width: 135,
      render: (type: ExtensionType) => {
        const meta = getExtensionTypeMeta(type);
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      key: 'title',
      title: '扩展能力',
      dataIndex: 'title',
      width: 240,
      render: (title: string, row) => (
        <div>
          <Typography.Text strong>{title}</Typography.Text>
          {row.description ? (
            <div>
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                {row.description}
              </Typography.Text>
            </div>
          ) : null}
        </div>
      ),
    },
    {
      key: 'extensionKey',
      title: '能力标识',
      dataIndex: 'extensionKey',
      width: 190,
      render: (value: string) => <Typography.Text code>{value}</Typography.Text>,
    },
  ];
}
