import {useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {Alert, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import DataTable, {type QuerySchema, type TableQueryState} from '@simplepoint/components/DataTable';
import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import {filterNode, readDocument, type QueryNode} from '@simplepoint/components/Table/query';
import {get} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import {contextPath} from '@/services';

export interface PermissionAutomationRoleItem {
  id: string;
  roleName: string;
  authority: string;
  protectedAdmin: boolean;
}

export interface PermissionAutomationLedgerItem {
  operationId: string;
  tenantId: string;
  operation: string;
  status: string;
  targetUserId: string;
  targetUserName?: string | null;
  targetUserEmail?: string | null;
  actorId?: string | null;
  actorName?: string | null;
  membershipCreated: boolean;
  membershipRemoved: boolean;
  organizationUpdated: boolean;
  organizationId?: string | null;
  organizationName?: string | null;
  beforeRoles: PermissionAutomationRoleItem[];
  grantedRoles: PermissionAutomationRoleItem[];
  revokedRoles: PermissionAutomationRoleItem[];
  afterRoles: PermissionAutomationRoleItem[];
  sourceModule?: string | null;
  sourceApplicationId?: string | null;
  sourcePageId?: string | null;
  sourceFormId?: string | null;
  sourceRecordId?: string | null;
  sourceStepKey?: string | null;
  completedAt: string;
}

const operationTone: Record<string, string> = {
  GRANT_ROLES: 'success',
  REVOKE_ROLES: 'warning',
  REPLACE_ROLES: 'processing',
  REVOKE_ALL_NON_ADMIN_ROLES: 'warning',
  OFFBOARD_TENANT_MEMBER: 'error',
  SYNC_MEMBER_ORG: 'blue',
};

const ledgerEndpoint = `${contextPath}/permission-automation/ledger`;

function extractLedgerFilters(filters: Record<string, string>): {operation?: string; keyword?: string} {
  let operation: string | undefined;
  let keyword: string | undefined;
  const visit = (node?: QueryNode) => {
    if (!node) return;
    if (node.op === 'and' && Array.isArray(node.children)) {
      node.children.forEach(visit);
      return;
    }
    if (node.op === 'or' || node.op === 'not') {
      throw new Error('当前台账仅支持“满足全部”组合筛选');
    }
    if (node.field === 'operation' && node.op === 'equals' && typeof node.value === 'string' && node.value.trim()) {
      const value = node.value.trim();
      if (operation && operation !== value) {
        throw new Error('变更类型仅支持单个筛选条件');
      }
      operation = value;
    } else if (node.field === 'targetUser' && node.op === 'like' && typeof node.value === 'string' && node.value.trim()) {
      const value = node.value.trim();
      if (keyword && keyword !== value) {
        throw new Error('目标成员关键词仅支持单个筛选条件');
      }
      keyword = value;
    }
  };
  for (const [field, raw] of Object.entries(filters)) {
    visit(field === '$query' ? readDocument(raw) : filterNode(field, raw));
  }
  return {
    ...(operation ? {operation} : {}),
    ...(keyword ? {keyword} : {}),
  };
}

interface Props {
  open: boolean;
  scope: string;
  onClose: () => void;
}

export default function PermissionAutomationLedgerDrawer({open, scope, onClose}: Props) {
  const {t, locale} = useI18n();
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(50);
  const [tableQuery, setTableQuery] = useState<TableQueryState>({filters: {}});

  const ledgerFilters = useMemo(() => extractLedgerFilters(tableQuery.filters), [tableQuery.filters]);

  const query = useOwnedData(
    ['permissionAutomationLedger', scope, open, page, pageSize, ledgerFilters],
    async ({signal}) => normalizePage(await get<RawPage<PermissionAutomationLedgerItem>>(
      ledgerEndpoint,
      {
        page,
        size: pageSize,
        ...ledgerFilters,
      },
      {signal, notifyOnError: false},
    )),
    {enabled: open, retry: false},
  );

  const operationLabels = useMemo<Record<string, string>>(() => ({
    GRANT_ROLES: t('tenant-members.permissionLedger.op.GRANT_ROLES', '授予角色'),
    REVOKE_ROLES: t('tenant-members.permissionLedger.op.REVOKE_ROLES', '回收角色'),
    REPLACE_ROLES: t('tenant-members.permissionLedger.op.REPLACE_ROLES', '替换角色'),
    REVOKE_ALL_NON_ADMIN_ROLES: t('tenant-members.permissionLedger.op.REVOKE_ALL_NON_ADMIN_ROLES', '清空普通角色'),
    OFFBOARD_TENANT_MEMBER: t('tenant-members.permissionLedger.op.OFFBOARD_TENANT_MEMBER', '离职移出租户'),
    SYNC_MEMBER_ORG: t('tenant-members.permissionLedger.op.SYNC_MEMBER_ORG', '同步组织部门'),
  }), [t]);

  const ledgerQuerySchema = useMemo<QuerySchema>(() => ({
    properties: {
      targetUser: {
        title: t('tenant-members.permissionLedger.col.targetUser', '目标成员'),
        type: 'string',
      },
      operation: {
        title: t('tenant-members.permissionLedger.col.operation', '变更类型'),
        type: 'string',
        oneOf: [
          {const: 'GRANT_ROLES', title: operationLabels.GRANT_ROLES},
          {const: 'REPLACE_ROLES', title: operationLabels.REPLACE_ROLES},
          {const: 'REVOKE_ROLES', title: operationLabels.REVOKE_ROLES},
          {const: 'REVOKE_ALL_NON_ADMIN_ROLES', title: operationLabels.REVOKE_ALL_NON_ADMIN_ROLES},
          {const: 'OFFBOARD_TENANT_MEMBER', title: operationLabels.OFFBOARD_TENANT_MEMBER},
          {const: 'SYNC_MEMBER_ORG', title: operationLabels.SYNC_MEMBER_ORG},
        ],
      },
    },
    'x-query': {
      version: 1,
      maxSort: 0,
      maxDepth: 1,
      maxNodes: 2,
      fields: {
        targetUser: {javaType: 'String', sortable: false, operators: ['like']},
        operation: {javaType: 'String', sortable: false, operators: ['equals']},
      },
    },
  }), [operationLabels, t]);

  const columns = useMemo<ColumnsType<PermissionAutomationLedgerItem>>(() => [
    {
      key: 'completedAt',
      dataIndex: 'completedAt',
      title: t('tenant-members.permissionLedger.col.completedAt', '执行时间'),
      width: 175,
      render: (value: string) => value ? formatDateTime(value, locale) : '—',
    },
    {
      key: 'targetUser',
      title: t('tenant-members.permissionLedger.col.targetUser', '目标成员'),
      width: 220,
      render: (_: unknown, row) => (
        <Space direction="vertical" size={2}>
          <Typography.Text strong>
            <ReferenceLabel
              value={row.targetUserId}
              projection={{id: row.targetUserId, label: row.targetUserName || null}}
            />
          </Typography.Text>
          {row.targetUserEmail && <Typography.Text type="secondary" style={{fontSize: 12}}>{row.targetUserEmail}</Typography.Text>}
          <Space size={4} wrap>
            {row.membershipCreated && <Tag color="processing">{t('tenant-members.permissionLedger.badge.joined', '自动拉入租户')}</Tag>}
            {row.membershipRemoved && <Tag color="error">{t('tenant-members.permissionLedger.badge.removed', '已移出租户')}</Tag>}
            {row.organizationUpdated && (
              <Tag color="blue">
                {t('tenant-members.permissionLedger.badge.orgUpdated', '组织同步')}
                {row.organizationName ? `: ${row.organizationName}` : ''}
              </Tag>
            )}
          </Space>
        </Space>
      ),
    },
    {
      key: 'operation',
      dataIndex: 'operation',
      title: t('tenant-members.permissionLedger.col.operation', '变更类型'),
      width: 150,
      render: (op: string, row) => (
        <Space direction="vertical" size={2}>
          <Tag color={operationTone[op] ?? 'default'}>
            {operationLabels[op] ?? op}
          </Tag>
          {row.status && row.status !== 'APPLIED' && <Tag color="default">{row.status}</Tag>}
        </Space>
      ),
    },
    {
      key: 'diff',
      title: t('tenant-members.permissionLedger.col.diff', '权限与组织变更明细'),
      width: 340,
      render: (_: unknown, row) => (
        <Space direction="vertical" size={4}>
          {row.grantedRoles.length > 0 && (
            <Space size={4} wrap>
              {row.grantedRoles.map(role => (
                <Tag key={`g-${role.id}`} color="success">+ {role.roleName || role.id}</Tag>
              ))}
            </Space>
          )}
          {row.revokedRoles.length > 0 && (
            <Space size={4} wrap>
              {row.revokedRoles.map(role => (
                <Tag key={`r-${role.id}`} color="error">- {role.roleName || role.id}</Tag>
              ))}
            </Space>
          )}
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {t('tenant-members.permissionLedger.afterRoles', '变更后角色')}:{' '}
            {row.afterRoles.length > 0
              ? row.afterRoles.map(role => role.roleName || role.id).join('、')
              : t('tenant-members.permissionLedger.noRoles', '无普通角色')}
          </Typography.Text>
        </Space>
      ),
    },
    {
      key: 'source',
      title: t('tenant-members.permissionLedger.col.source', '触发来源'),
      width: 210,
      render: (_: unknown, row) => {
        const runtimeHref = row.sourceApplicationId && row.sourcePageId
          ? `/app/runtime/${encodeURIComponent(row.sourceApplicationId)}/${encodeURIComponent(row.sourcePageId)}`
          : undefined;
        return (
          <Space direction="vertical" size={2}>
            <Typography.Text style={{fontSize: 12}}>
              {row.sourceModule || 'app-form'}
              {row.sourceStepKey ? ` · ${row.sourceStepKey}` : ''}
            </Typography.Text>
            {runtimeHref && (
              <Typography.Link
                href={`#${runtimeHref}`}
                onClick={event => {
                  event.preventDefault();
                  onClose();
                  void navigate(runtimeHref);
                }}
              >
                {t('tenant-members.permissionLedger.openSourcePage', '打开来源表单')}
              </Typography.Link>
            )}
          </Space>
        );
      },
    },
    {
      key: 'actorName',
      dataIndex: 'actorName',
      title: t('tenant-members.permissionLedger.col.actor', '触发人'),
      width: 130,
      render: (value?: string | null) => value || '—',
    },
  ], [locale, navigate, onClose, operationLabels, t]);

  const rows = query.error ? [] : query.data?.content ?? [];
  const defaultHeight = typeof window === 'undefined' ? 700 : Math.min(820, Math.round(window.innerHeight * 0.84));

  return (
    <ResourceDrawer
      rootClassName="tenant-permission-ledger-drawer"
      open={open}
      onClose={onClose}
      defaultHeight={defaultHeight}
      minHeight={420}
      title={t('tenant-members.permissionLedger', '自动权限变更台账')}
    >
      <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
        {query.error && (
          <Alert
            type="error"
            showIcon
            style={{flexShrink: 0}}
            title={resolveApiErrorMessage(query.error, t('tenant-members.permissionLedger.loadFailed', '自动权限变更台账加载失败，请稍后重试'))}
            action={(
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试'), onClick: () => void query.refetch()}]}
              />
            )}
          />
        )}
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
          <DataTable<PermissionAutomationLedgerItem>
            fitContainer
            defaultOrder="provided"
            rowKey="operationId"
            storageKey="tenant-permission-automation-ledger"
            dataSource={rows}
            loading={query.isFetching}
            columns={columns}
            refresh={() => void query.refetch()}
            query={{
              mode: 'remote',
              schema: ledgerQuerySchema,
              state: tableQuery,
              contextKey: scope,
              onChange: next => {
                extractLedgerFilters(next.filters);
                setTableQuery(next);
                setPage(0);
              },
            }}
            pagination={{
              current: page + 1,
              pageSize,
              total: query.data?.page?.totalElements ?? 0,
              showSizeChanger: true,
              pageSizeOptions: [50, 100, 200, 500],
              onChange: (nextPage, nextSize) => {
                setPage(nextSize === pageSize ? nextPage - 1 : 0);
                setPageSize(nextSize);
              },
            }}
            scroll={{x: 1180}}
          />
        </div>
      </div>
    </ResourceDrawer>
  );
}
