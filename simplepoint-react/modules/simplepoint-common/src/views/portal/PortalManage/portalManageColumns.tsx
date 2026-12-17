import {
  resolvePortalText,
  type PortalSummaryView,
} from '@simplepoint/components/Portal';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Space, Tag, Typography} from 'antd';
import {STATUS_TONE} from './portalManageHelpers';

export interface PortalTableOptionLabels {
  draft: string;
  published: string;
  archived: string;
}

export function enrichPortalTableSchema<T extends TableSchema>(
  schema: T,
  labels: PortalTableOptionLabels,
): T {
  const next = structuredClone(schema);
  const properties = next.properties;
  if (properties?.status) {
    const {enum: _enum, ...rest} = properties.status;
    properties.status = {
      ...rest,
      oneOf: [
        {const: 'DRAFT', title: labels.draft},
        {const: 'PUBLISHED', title: labels.published},
        {const: 'ARCHIVED', title: labels.archived},
      ],
    };
  }
  return next;
}

export interface BuildPortalManageColumnOverridesOptions {
  t: (key: string, fallback?: string) => string;
  locale: string;
}

export function buildPortalManageColumnOverrides({
  t,
  locale,
}: BuildPortalManageColumnOverridesOptions): Record<
  string,
  SimpleTableColumnOverride<PortalSummaryView>
> {
  return {
    name: {
      width: 240,
      render: (_value: unknown, row: PortalSummaryView) => (
        <Space size={8}>
          {createIcon(row.icon || 'AppstoreOutlined')}
          <div>
            <Typography.Text strong>
              {resolvePortalText(row.nameLocalization, row.name, locale)}
            </Typography.Text>
            {(row.resourceCode || row.showInHomeSwitcher === false) && (
              <div>
                <Space size={4} wrap>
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
            )}
          </div>
        </Space>
      ),
    },
    code: {
      width: 170,
      render: (value: unknown) =>
        typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
    },
    status: {
      width: 110,
      render: (_value: unknown, row: PortalSummaryView) => (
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
    priority: {
      width: 110,
      render: (priority: unknown) => (
        <Tag color="blue">{typeof priority === 'number' ? priority : '—'}</Tag>
      ),
    },
    audience: {
      width: 220,
      render: (_value: unknown, row: PortalSummaryView) => {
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
            {row.audience.roleAuthorities.length === 0 &&
              row.audience.departmentIds.length === 0 && (
                <Tag color="geekblue">{t('portal.audience.TARGETED', '定向可见')}</Tag>
              )}
          </Space>
        );
      },
    },
    widgetCount: {
      width: 96,
      render: (count: unknown) => <Tag>{typeof count === 'number' ? count : 0}</Tag>,
    },
    publishedVersion: {
      width: 100,
      render: (ver: unknown) => (typeof ver === 'number' && ver > 0 ? `v${ver}` : '—'),
    },
    updatedAt: {
      width: 175,
      render: (val: unknown) =>
        typeof val === 'string' && val ? formatTemporal(val, {locale, kind: 'datetime'}) : '—',
    },
    publishedAt: {
      width: 175,
      render: (val: unknown) =>
        typeof val === 'string' && val ? formatTemporal(val, {locale, kind: 'datetime'}) : '—',
    },
    effectiveFrom: {
      width: 175,
      render: (val: unknown) =>
        typeof val === 'string' && val ? formatTemporal(val, {locale, kind: 'datetime'}) : '—',
    },
    effectiveTo: {
      width: 175,
      render: (val: unknown) =>
        typeof val === 'string' && val ? formatTemporal(val, {locale, kind: 'datetime'}) : '—',
    },
    resourceCode: {
      width: 200,
      render: (val: unknown) =>
        typeof val === 'string' && val ? <Typography.Text code>{val}</Typography.Text> : '—',
    },
  };
}
