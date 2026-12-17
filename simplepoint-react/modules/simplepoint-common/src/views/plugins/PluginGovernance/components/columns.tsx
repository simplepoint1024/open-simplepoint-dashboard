import type {ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {Badge, Space, Tag, Tooltip, Typography} from 'antd';
import type {GlobalToken} from 'antd/es/theme/interface';
import {
  formatByteSize,
  getExtensionTypeMeta,
  getPlatformStatusPresentation,
  getPluginTierMeta,
  resolvePluginText,
  type ExtensionType,
  type PlatformPluginStatus,
  type PluginCatalogView,
  type PluginExtensionView,
  type PluginTier,
  type PluginVersionView,
} from '@/api/plugins';
import {renderPluginAvatar, type TranslateFn} from '../../components/pluginShared';

export interface BuildCatalogColumnsParams {
  t: TranslateFn;
  locale: string;
  token: GlobalToken;
  busy: boolean;
  togglingPluginId: string | null;
  canManagePlatform: boolean;
  onDetail: (pluginId: string) => void;
  onEnable: (row: PluginCatalogView) => void;
  onDisable: (row: PluginCatalogView) => void;
  onHealth: (row: PluginCatalogView) => void;
  onUninstall: (row: PluginCatalogView) => void;
}

export function buildCatalogColumns({
  t,
  locale,
  token,
  busy,
  togglingPluginId,
  canManagePlatform,
  onDetail,
  onEnable,
  onDisable,
  onHealth,
  onUninstall,
}: BuildCatalogColumnsParams): ColumnsType<PluginCatalogView> {
  return [
    {
      key: 'name',
      title: t('plugins.catalog.name', '插件名称'),
      dataIndex: 'name',
      width: 260,
      render: (_: unknown, row) => {
        const displayName = resolvePluginText(row.nameLocalization, row.name, locale);
        const displaySummary = resolvePluginText(row.summaryLocalization, row.summary, locale);
        return (
          <Space align="start" size={10}>
            {renderPluginAvatar(row.icon, row.tier, token, 34)}
            <div style={{minWidth: 0}}>
              <Space size={6} wrap>
                <Typography.Text strong>{displayName}</Typography.Text>
                {row.builtIn ? <Tag color="default">内置</Tag> : null}
                {row.scopeOwnerTenantId ? <Tag color="gold">租户私有</Tag> : null}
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
      title: t('plugins.catalog.pluginId', '插件标识'),
      dataIndex: 'pluginId',
      width: 210,
      ellipsis: true,
      render: (pluginId: string) => (
        <Typography.Text code style={{fontSize: 12}}>
          {pluginId}
        </Typography.Text>
      ),
    },
    {
      key: 'tier',
      title: t('plugins.governance.col.tier', '运行层级'),
      dataIndex: 'tier',
      width: 140,
      render: (tier: PluginTier) => {
        const meta = getPluginTierMeta(tier);
        return (
          <Tooltip title={meta.description}>
            <Tag color={meta.color}>
              {meta.badge} · {meta.label}
            </Tag>
          </Tooltip>
        );
      },
    },
    {
      key: 'currentVersion',
      title: t('plugins.catalog.currentVersion', '当前版本'),
      dataIndex: 'currentVersion',
      width: 110,
      render: (version: string) => <Tag>v{version}</Tag>,
    },
    {
      key: 'vendor',
      title: t('plugins.catalog.vendor', '发行厂商'),
      dataIndex: 'vendor',
      width: 145,
      ellipsis: true,
      render: (vendor: string | null | undefined) => vendor || '—',
    },
    {
      key: 'extensions',
      title: t('plugins.governance.col.extensions', '已索引扩展点'),
      dataIndex: 'extensions',
      width: 170,
      render: (_: unknown, row) => {
        const count = row.extensions.length;
        if (count === 0) {
          return <Typography.Text type="secondary">0 个扩展点</Typography.Text>;
        }
        const types = Array.from(new Set(row.extensions.map((ext) => ext.extensionType)));
        return (
          <Space orientation="vertical" size={4}>
            <Badge count={count} color={token.colorPrimary} showZero>
              <Tag style={{marginInlineEnd: 8}}>扩展点</Tag>
            </Badge>
            <Space size={[4, 4]} wrap>
              {types.slice(0, 2).map((type) => {
                const meta = getExtensionTypeMeta(type);
                return (
                  <Tag key={type} color={meta.color} style={{fontSize: 11, marginInlineEnd: 0}}>
                    {meta.shortLabel}
                  </Tag>
                );
              })}
              {types.length > 2 ? (
                <Tooltip
                  title={types
                    .slice(2)
                    .map((type) => getExtensionTypeMeta(type).label)
                    .join('、')}
                >
                  <Tag style={{fontSize: 11, marginInlineEnd: 0}}>+{types.length - 2}</Tag>
                </Tooltip>
              ) : null}
            </Space>
          </Space>
        );
      },
    },
    {
      key: 'activeTenantCount',
      title: t('plugins.governance.col.activeTenants', '启用租户'),
      dataIndex: 'activeTenantCount',
      width: 100,
      render: (count: number) => (
        <Typography.Text strong={count > 0} type={count > 0 ? undefined : 'secondary'}>
          {count}
        </Typography.Text>
      ),
    },
    {
      key: 'platformStatus',
      title: t('plugins.governance.col.status', '平台状态'),
      dataIndex: 'platformStatus',
      width: 115,
      render: (status: PlatformPluginStatus) => {
        const presentation = getPlatformStatusPresentation(status);
        return <StatusTag label={presentation.label} tone={presentation.tone} />;
      },
    },
    {
      key: 'updatedAt',
      title: t('plugins.governance.col.updatedAt', '更新时间'),
      dataIndex: 'updatedAt',
      width: 170,
      render: (value: string | null | undefined) => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'actions',
      title: t('table.actions', '操作'),
      width: canManagePlatform ? 280 : 165,
      fixed: 'right',
      render: (_: unknown, row) => {
        const isEnabled = row.platformStatus === 'ENABLED';
        const canEnable =
          row.platformStatus === 'INSTALLED' || row.platformStatus === 'DISABLED' || row.platformStatus === 'VERIFIED';
        const canUninstall = row.platformStatus !== 'UNINSTALLED' && row.platformStatus !== 'PURGED';
        const isToggling = togglingPluginId === row.pluginId;

        const buttons: TableButtonProps[] = [
          {
            key: 'detail',
            sort: 1,
            icon: 'EyeOutlined',
            text: t('plugins.action.detail', '详情'),
            disabled: busy && !isToggling,
            onClick: () => onDetail(row.pluginId),
          },
        ];

        if (canManagePlatform && isEnabled) {
          buttons.push({
            key: 'disable',
            sort: 2,
            icon: 'PauseCircleOutlined',
            text: t('plugins.action.disable', '停用'),
            disabled: busy,
            onClick: () => onDisable(row),
          });
        } else if (canManagePlatform && canEnable) {
          buttons.push({
            key: 'enable',
            sort: 2,
            icon: 'PlayCircleOutlined',
            text: t('plugins.action.enable', '启用'),
            loading: isToggling,
            disabled: busy && !isToggling,
            onClick: () => onEnable(row),
          });
        }

        buttons.push({
          key: 'health',
          sort: 3,
          icon: 'HeartOutlined',
          text: t('plugins.action.healthCheck', '健康检查'),
          disabled: busy,
          onClick: () => onHealth(row),
        });

        if (canManagePlatform && canUninstall) {
          buttons.push({
            key: 'uninstall',
            sort: 4,
            icon: 'DeleteOutlined',
            danger: true,
            text: t('plugins.action.uninstall', '卸载'),
            disabled: busy,
            onClick: () => onUninstall(row),
          });
        }

        return <TableActions appearance="row" selectedKeys={[row.pluginId]} selectedRows={[row]} buttons={buttons} />;
      },
    },
  ];
}

export function buildDetailExtensionColumns(): ColumnsType<PluginExtensionView> {
  return [
    {
      key: 'extensionType',
      title: '扩展类型',
      dataIndex: 'extensionType',
      width: 140,
      render: (type: ExtensionType) => {
        const meta = getExtensionTypeMeta(type);
        return <Tag color={meta.color}>{meta.label}</Tag>;
      },
    },
    {
      key: 'extensionKey',
      title: '扩展点标识',
      dataIndex: 'extensionKey',
      width: 210,
      render: (value: string) => <Typography.Text code>{value}</Typography.Text>,
    },
    {
      key: 'title',
      title: '标题与说明',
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
      key: 'requiredAuthority',
      title: '权限点 / 远端组件',
      dataIndex: 'requiredAuthority',
      width: 200,
      render: (_: unknown, row) => (
        <Space orientation="vertical" size={2}>
          {row.requiredAuthority ? (
            <Typography.Text code style={{fontSize: 12}}>
              {row.requiredAuthority}
            </Typography.Text>
          ) : (
            <Typography.Text type="secondary">无额外权限要求</Typography.Text>
          )}
          {row.remoteComponent ? (
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {row.remoteComponent}
            </Typography.Text>
          ) : null}
        </Space>
      ),
    },
    {
      key: 'enabled',
      title: '索引状态',
      dataIndex: 'enabled',
      width: 95,
      render: (enabled: boolean) => (
        <StatusTag label={enabled ? '生效中' : '未启用'} tone={enabled ? 'success' : 'neutral'} />
      ),
    },
  ];
}

export function buildDetailVersionColumns(locale: string): ColumnsType<PluginVersionView> {
  return [
    {
      key: 'version',
      title: '版本号',
      dataIndex: 'version',
      width: 130,
      render: (version: string, row) => (
        <Space size={6}>
          <Tag color={row.active ? 'blue' : 'default'}>v{version}</Tag>
          {row.active ? <Tag color="success">当前</Tag> : null}
        </Space>
      ),
    },
    {
      key: 'packageFilename',
      title: '归档包信息',
      dataIndex: 'packageFilename',
      width: 220,
      render: (_: unknown, row) =>
        row.packageFilename ? (
          <Space orientation="vertical" size={2}>
            <Typography.Text>{row.packageFilename}</Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {formatByteSize(row.packageSizeBytes)}
            </Typography.Text>
          </Space>
        ) : (
          <Typography.Text type="secondary">清单直接注册</Typography.Text>
        ),
    },
    {
      key: 'packageSha256',
      title: 'SHA-256 校验',
      width: 220,
      render: (_: unknown, row) =>
        row.packageSha256 ? (
          <Space orientation="vertical" size={2}>
            <StatusTag
              label={row.checksumVerified ? '校验通过' : '仅记录摘要'}
              tone={row.checksumVerified ? 'success' : 'processing'}
            />
            <Typography.Text code copyable={{text: row.packageSha256}} style={{fontSize: 11}}>
              {row.packageSha256.slice(0, 18)}…
            </Typography.Text>
          </Space>
        ) : (
          <Typography.Text type="secondary">—</Typography.Text>
        ),
    },
    {
      key: 'createdAt',
      title: '发布时间',
      dataIndex: 'createdAt',
      width: 170,
      render: (value: string | null | undefined) => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'createdBy',
      title: '操作人',
      dataIndex: 'createdBy',
      width: 120,
      render: (value: string | null | undefined) => value || '—',
    },
  ];
}
