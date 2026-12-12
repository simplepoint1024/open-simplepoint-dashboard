import {useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {Alert, Input, Segmented, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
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
  const [operationFilter, setOperationFilter] = useState<string>('ALL');
  const [keyword, setKeyword] = useState('');

  const query = useOwnedData(
    ['permissionAutomationLedger', scope, open, page, pageSize, operationFilter, keyword],
    async ({signal}) => normalizePage(await get<RawPage<PermissionAutomationLedgerItem>>(
      ledgerEndpoint,
      {
        page,
        size: pageSize,
        ...(operationFilter !== 'ALL' ? {operation: operationFilter} : {}),
        ...(keyword.trim() ? {keyword: keyword.trim()} : {}),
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

  const operationOptions = useMemo(() => [
    {value: 'ALL', label: t('tenant-members.permissionLedger.allOperations', '全部操作')},
    {value: 'GRANT_ROLES', label: operationLabels.GRANT_ROLES},
    {value: 'REPLACE_ROLES', label: operationLabels.REPLACE_ROLES},
    {value: 'REVOKE_ROLES', label: operationLabels.REVOKE_ROLES},
    {value: 'OFFBOARD_TENANT_MEMBER', label: operationLabels.OFFBOARD_TENANT_MEMBER},
    {value: 'SYNC_MEMBER_ORG', label: operationLabels.SYNC_MEMBER_ORG},
  ], [operationLabels, t]);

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
          <Typography.Text strong>{row.targetUserName || row.targetUserId}</Typography.Text>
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
        <Alert
          type="info"
          showIcon
          title={t('tenant-members.permissionLedger.hint', '展示本租户内由业务表单或自动化流程触发的入职拉人、角色授予/回收、组织同步与离职移出留痕记录。')}
        />
        <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
          <Segmented
            value={operationFilter}
            options={operationOptions}
            onChange={value => {
              setOperationFilter(String(value));
              setPage(0);
            }}
          />
          <Input.Search
            allowClear
            style={{width: 280}}
            placeholder={t('tenant-members.permissionLedger.searchPlaceholder', '搜索成员姓名、邮箱、操作单号或源记录 ID')}
            onSearch={value => {
              setKeyword(value);
              setPage(0);
            }}
            onChange={event => {
              if (!event.target.value && keyword) {
                setKeyword('');
                setPage(0);
              }
            }}
          />
        </Space>
        {query.error && (
          <Alert
            type="error"
            showIcon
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
        <div style={{flex: 1, minHeight: 0}}>
          <DataTable<PermissionAutomationLedgerItem>
            rowKey="operationId"
            storageKey="tenant-permission-automation-ledger"
            dataSource={rows}
            loading={query.isFetching}
            columns={columns}
            refresh={() => void query.refetch()}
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
