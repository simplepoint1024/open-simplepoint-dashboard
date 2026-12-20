import type {ColumnsType, LocalFields} from '@simplepoint/components/DataTable';
import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import {referenceLabelFor} from '@simplepoint/components/ReferenceLabel/model';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {CloseCircleOutlined, InfoCircleOutlined, WarningOutlined, createIcon} from '@simplepoint/shared/types/icon';
import {Space, Tag, Typography} from 'antd';
import type {GlobalToken} from 'antd/es/theme/interface';
import {
  formatAuditAction,
  getExtensionTypeMeta,
  getPlatformStatusPresentation,
  getPluginTierMeta,
  getTenantStatusPresentation,
  type ExtensionType,
  type PluginExtensionView,
  type PluginLifecycleAuditView,
  type PluginPreflightItem,
  type PluginTier,
  type TenantActivationStatus,
} from '@/api/plugins';

export type TranslateFn = (key: string, fallback?: string, params?: Record<string, string | number>) => string;

export function resolveStudioDrawerWidth(): number {
  return typeof window === 'undefined' ? 1360 : Math.round(window.innerWidth * 0.92);
}

export function groupExtensionsByType(extensions: PluginExtensionView[]) {
  const map = new Map<ExtensionType, PluginExtensionView[]>();
  for (const ext of extensions) {
    const list = map.get(ext.extensionType) ?? [];
    list.push(ext);
    map.set(ext.extensionType, list);
  }
  return Array.from(map.entries()).map(([type, items]) => ({
    type,
    meta: getExtensionTypeMeta(type),
    items,
  }));
}

export function renderPreflightSeverityTag(severity: PluginPreflightItem['severity'], t: TranslateFn) {
  if (severity === 'BLOCK') {
    return (
      <Tag color="error" icon={<CloseCircleOutlined />}>
        {t('plugins.preflight.severity.block', '阻塞项')}
      </Tag>
    );
  }
  if (severity === 'WARN') {
    return (
      <Tag color="warning" icon={<WarningOutlined />}>
        {t('plugins.preflight.severity.warn', '提醒项')}
      </Tag>
    );
  }
  return (
    <Tag color="processing" icon={<InfoCircleOutlined />}>
      {t('plugins.preflight.severity.info', '说明')}
    </Tag>
  );
}

export function renderPluginAvatar(icon: string | null | undefined, tier: PluginTier, token: GlobalToken, size = 36) {
  const tierMeta = getPluginTierMeta(tier);
  return (
    <div
      style={{
        width: size,
        height: size,
        borderRadius: token.borderRadiusLG,
        background: token.colorFillAlter,
        border: `1px solid ${token.colorBorderSecondary}`,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        fontSize: Math.round(size * 0.5),
        color: token.colorPrimary,
        flexShrink: 0,
      }}
    >
      {createIcon(icon || tierMeta.fallbackIcon) ?? createIcon(tierMeta.fallbackIcon)}
    </div>
  );
}

export const EXTENSION_LOCAL_QUERY_FIELDS: LocalFields = {
  extensionType: {type: 'string'},
  extensionKey: {type: 'string'},
  title: {type: 'string'},
  requiredAuthority: {type: 'string'},
  enabled: {type: 'boolean'},
};

export const VERSION_LOCAL_QUERY_FIELDS: LocalFields = {
  version: {type: 'string'},
  packageFilename: {type: 'string'},
  createdAt: {type: 'date-time'},
  createdBy: {type: 'string'},
};

export function formatPrettyJson(raw?: string | null): string {
  if (!raw?.trim()) return '';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

export function buildPluginAuditColumns({
  locale,
  t,
  includePluginColumn = true,
  onInspect,
}: {
  locale: string;
  t: TranslateFn;
  includePluginColumn?: boolean;
  includeOperatorIdColumn?: boolean;
  onInspect?: (row: PluginLifecycleAuditView) => void;
}): ColumnsType<PluginLifecycleAuditView> {
  const columns: ColumnsType<PluginLifecycleAuditView> = [
    {
      key: 'createdAt',
      title: t('plugins.audits.createdAt', '时间'),
      dataIndex: 'createdAt',
      width: 175,
      render: (value: string | null | undefined) => (value ? formatDateTime(value, locale) : '—'),
    },
    {
      key: 'scopeType',
      title: t('plugins.audits.scopeType', '作用域'),
      dataIndex: 'scopeType',
      width: 110,
      render: (scopeType: string) => (
        <Tag color={scopeType === 'PLATFORM' ? 'blue' : 'purple'}>
          {scopeType === 'PLATFORM'
            ? t('plugins.audits.scope.platform', '平台级')
            : t('plugins.audits.scope.tenant', '租户级')}
        </Tag>
      ),
    },
    {
      key: 'tenantId',
      title: t('plugins.audits.tenantId', '所属租户'),
      dataIndex: 'tenantId',
      width: 150,
      ellipsis: true,
      render: (value: string | null | undefined, row) =>
        value ? (
          <ReferenceLabel value={value} projection={referenceLabelFor(row, '$displayLabels', 'tenantId')} />
        ) : (
          '—'
        ),
    },
  ];

  if (includePluginColumn) {
    columns.push({
      key: 'pluginId',
      title: t('plugins.audits.pluginId', '插件标识'),
      dataIndex: 'pluginId',
      width: 210,
      ellipsis: true,
      render: (pluginId: string) => (
        <Typography.Text code style={{fontSize: 12}}>
          {pluginId}
        </Typography.Text>
      ),
    });
  }

  columns.push(
    {
      key: 'version',
      title: t('plugins.audits.version', '版本'),
      dataIndex: 'version',
      width: 110,
      render: (version: string | null | undefined) => (version ? <Tag>v{version}</Tag> : '—'),
    },
    {
      key: 'action',
      title: t('plugins.audits.action', '生命周期动作'),
      dataIndex: 'action',
      width: 145,
      render: (action: string) => <Tag>{formatAuditAction(action)}</Tag>,
    },
    {
      key: 'previousStatus',
      title: t('plugins.audits.previousStatus', '原状态'),
      dataIndex: 'previousStatus',
      width: 120,
      render: (value: string | null | undefined, row) =>
        value
          ? row.scopeType === 'TENANT'
            ? getTenantStatusPresentation(value as TenantActivationStatus).label
            : getPlatformStatusPresentation(value).label
          : '—',
    },
    {
      key: 'targetStatus',
      title: t('plugins.audits.targetStatus', '目标状态'),
      dataIndex: 'targetStatus',
      width: 120,
      render: (value: string | null | undefined, row) =>
        value ? (
          <Typography.Text strong>
            {row.scopeType === 'TENANT'
              ? getTenantStatusPresentation(value as TenantActivationStatus).label
              : getPlatformStatusPresentation(value).label}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
  );

  columns.push(
    {
      key: 'operatorName',
      title: t('plugins.audits.operatorName', '操作人'),
      dataIndex: 'operatorName',
      width: 130,
      ellipsis: true,
      render: (value: string | null | undefined, row) =>
        row.operatorId ? (
          <ReferenceLabel
            value={row.operatorId}
            projection={
              referenceLabelFor(row, '$displayLabels', 'operatorId') ?? {
                id: row.operatorId,
                label: value || null,
              }
            }
          />
        ) : (
          value || '—'
        ),
    },
    {
      key: 'reason',
      title: t('plugins.audits.reason', '说明 / 原因'),
      dataIndex: 'reason',
      width: 220,
      ellipsis: true,
      render: (value: string | null | undefined) => value || '—',
    },
  );

  if (onInspect) {
    columns.push({
      key: 'actions',
      title: t('table.actions', '操作'),
      width: 100,
      fixed: 'right',
      render: (_: unknown, row) => {
        const buttons: TableButtonProps[] = [
          {
            key: 'detail',
            sort: 1,
            icon: 'EyeOutlined',
            text: t('plugins.action.detail', '详情'),
            onClick: () => onInspect(row),
          },
        ];
        return <TableActions appearance="row" selectedKeys={[row.id]} selectedRows={[row]} buttons={buttons} />;
      },
    });
  }

  return columns;
}

export function renderStatusTransition(row: PluginLifecycleAuditView) {
  return (
    <Space size={6} wrap>
      <Typography.Text type="secondary">{row.previousStatus || '—'}</Typography.Text>
      <Typography.Text type="secondary">→</Typography.Text>
      <Typography.Text strong>{row.targetStatus || '—'}</Typography.Text>
    </Space>
  );
}
