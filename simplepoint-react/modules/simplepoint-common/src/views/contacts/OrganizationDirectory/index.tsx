import DataTable, {
  type ColumnsType,
  type QuerySchema,
  type TableQueryState,
} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage} from '@simplepoint/shared/types/request';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, Avatar, Space, Spin} from 'antd';
import type {EventDataNode} from 'antd/es/tree';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  CONTACTS_MEMBERS_PAGE_URL,
  contactsApi,
  type ContactMember,
} from '@/api/contacts';
import ContactsFormsDrawer from '../components/ContactsFormsDrawer';
import MemberCardDrawer from '../components/MemberCardDrawer';
import OrgTreeSidebar, {toOrgTreeNodes, type OrgTreeNode} from '../components/OrgTreeSidebar';
import {
  attachOrgTreeChildren,
  formatAvatarInitial,
  resolvePrivacyFieldDisplay,
} from '../components/model';
import {useContactsActions} from '../components/useContactsActions';
import '../components/contacts.css';

function OrganizationDirectoryView() {
  const {t, ensure, locale} = useI18n();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();

  useEffect(() => {
    void ensure(['contacts', 'table', 'common']);
  }, [ensure, locale]);

  const [selectedOrgId, setSelectedOrgId] = useState<string | undefined>(undefined);
  const [includeSubOrgs, setIncludeSubOrgs] = useState(true);
  const [memberPage, setMemberPage] = useState(0);
  const [memberSize, setMemberSize] = useState<number>(DEFAULT_TABLE_PAGE_SIZE);
  const [memberQuery, setMemberQuery] = useState<TableQueryState>({filters: {}});
  const [treeData, setTreeData] = useState<OrgTreeNode[]>([]);

  const capQuery = useData(
    ['contacts', 'capabilities'],
    ({signal}) => contactsApi.capabilities(signal),
    {retry: false},
  );
  const capabilities = capQuery.data;
  const orgEnabled = Boolean(capabilities?.organizationDirectoryEnabled);

  const schemaQuery = useSchema(CONTACTS_MEMBERS_PAGE_URL, {
    enabled: orgEnabled,
    staleTime: 30_000,
    retry: false,
  });
  const querySchema = schemaQuery.data?.schema?.['x-query']
    ? (schemaQuery.data.schema as unknown as QuerySchema)
    : undefined;
  const serverButtons = schemaQuery.data?.buttons ?? [];

  const treeQuery = useOwnedData(
    ['contacts', 'org-tree'],
    ({signal}) => contactsApi.tree({page: 0, size: 200}, signal),
    {enabled: orgEnabled, retry: false},
  );

  useEffect(() => {
    if (!orgEnabled) {
      setTreeData([]);
      return;
    }
    if (treeQuery.data) {
      setTreeData(toOrgTreeNodes(treeQuery.data.content));
    }
  }, [orgEnabled, treeQuery.data]);

  const membersQuery = useOwnedData(
    [
      'contacts',
      'members-page',
      selectedOrgId ?? '',
      includeSubOrgs,
      memberPage,
      memberSize,
      memberQuery,
    ],
    ({signal}) =>
      contactsApi
        .membersPage(
          {
            ...transportFilters(memberQuery.filters),
            ...(memberQuery.sort ? {sort: memberQuery.sort} : {}),
            ...(selectedOrgId ? {orgId: selectedOrgId} : {}),
            includeSubOrgs,
            page: memberPage,
            size: memberSize,
          },
          signal,
        )
        .then(raw => normalizePage(raw, memberSize)),
    {enabled: orgEnabled && Boolean(querySchema), retry: false},
  );

  const refreshMembers = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, ['contacts', 'members-page']),
    });
  }, [queryClient, queryScope]);

  const {
    busy,
    hasActiveOverlay,
    detailOpen,
    detailLoading,
    selectedDetail,
    drawerMode,
    openMemberDetail,
    closeMemberDetail,
    openMyProfileDrawer,
    openMemberProfileDrawer,
    openMemberProfileById,
    closeFormsDrawer,
    copyText,
    toggleFavorite,
    handleSubmitMyProfile,
    handleSubmitMemberProfile,
    handleExportContacts,
  } = useContactsActions({
    ownerKey: CONTACTS_MEMBERS_PAGE_URL,
    onReload: refreshMembers,
  });

  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const canMyProfile = serverButtons.some(button => button.key === 'myProfile');
  const canExport = serverButtons.some(button => button.key === 'export');
  const canDetail = serverButtons.some(button => button.key === 'detail');
  const canToggleFavorite = serverButtons.some(button => button.key === 'toggleFavorite');
  const canManageProfiles = serverButtons.some(button => button.key === 'editProfile');

  const handleLoadOrgChildren = useCallback(async (node: EventDataNode<OrgTreeNode>) => {
    const key = String(node.key);
    if (node.children?.length || node.isLeaf) return;
    const page = await contactsApi.tree({parentId: key, page: 0, size: 200});
    setTreeData(prev => attachOrgTreeChildren(prev, key, toOrgTreeNodes(page.content)));
  }, []);

  const handleSelectOrg = useCallback((orgId: string | undefined) => {
    setSelectedOrgId(orgId);
    setMemberPage(0);
  }, []);

  const handleIncludeSubOrgsChange = useCallback((checked: boolean) => {
    setIncludeSubOrgs(checked);
    setMemberPage(0);
  }, []);

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    const buttons: TableButtonProps[] = [];
    if (canMyProfile) {
      buttons.push({
        key: 'myProfile',
        sort: 0,
        text: t('contacts.action.myProfile', '我的名片与隐私'),
        icon: 'IdcardOutlined',
        type: 'primary',
        disabled: busy,
        onClick: openMyProfileDrawer,
      });
    }
    if (canExport) {
      buttons.push(
        {
          key: 'export-csv',
          sort: 1,
          text: t('contacts.action.exportCsv', '导出 CSV'),
          icon: 'DownloadOutlined',
          disabled: busy,
          onClick: () => void handleExportContacts('csv', 'organization', {orgId: selectedOrgId}),
        },
        {
          key: 'export-vcard',
          sort: 2,
          text: t('contacts.action.exportVcard', '导出 vCard'),
          icon: 'IdcardOutlined',
          disabled: busy,
          onClick: () => void handleExportContacts('vcard', 'organization', {orgId: selectedOrgId}),
        },
      );
    }
    return buttons;
  }, [busy, canExport, canMyProfile, handleExportContacts, openMyProfileDrawer, selectedOrgId, t]);

  const columns = useMemo<ColumnsType<ContactMember>>(
    () => [
      {
        key: 'name',
        dataIndex: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 210,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={32} src={record.avatarUrl || undefined}>
              {formatAvatarInitial(record.name)}
            </Avatar>
            <div className="sp-contacts-person-meta">
              <span className="sp-contacts-person-name">
                <span>{record.name}</span>
                {record.departmentLeader && (
                  <StatusTag label={t('contacts.org.leader', '部门负责人')} tone="warning" />
                )}
                {record.self && (
                  <StatusTag label={t('contacts.status.self', '本人')} tone="processing" />
                )}
              </span>
            </div>
          </div>
        ),
      },
      {
        key: 'orgName',
        dataIndex: 'orgName',
        title: t('contacts.field.department', '所属部门'),
        width: 150,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'jobTitle',
        dataIndex: 'jobTitle',
        title: t('contacts.field.jobTitle', '职位'),
        width: 140,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'employeeNo',
        dataIndex: 'employeeNo',
        title: t('contacts.field.employeeNo', '工号'),
        width: 120,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 170,
        render: (_, record) => {
          const display = resolvePrivacyFieldDisplay({
            value: record.phone,
            visibility: record.phoneVisibility,
            hiddenText: t('contacts.status.hidden', '已隐藏'),
            formatValue: raw => formatPhoneDisplay(raw, locale),
          });
          return (
            <Space size={6}>
              <span>{display.text}</span>
              {display.masked && (
                <StatusTag label={t('contacts.status.masked', '已脱敏')} tone="warning" />
              )}
            </Space>
          );
        },
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 210,
        render: (_, record) => {
          const display = resolvePrivacyFieldDisplay({
            value: record.email,
            visibility: record.emailVisibility,
            hiddenText: t('contacts.status.hidden', '已隐藏'),
          });
          return (
            <Space size={6}>
              <span>{display.text}</span>
              {display.masked && (
                <StatusTag label={t('contacts.status.masked', '已脱敏')} tone="warning" />
              )}
            </Space>
          );
        },
      },
      {
        key: 'workLocation',
        dataIndex: 'workLocation',
        title: t('contacts.field.workLocation', '办公地点'),
        width: 140,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'favorite',
        dataIndex: 'favorite',
        title: t('contacts.status.favorite', '常用'),
        width: 90,
        render: (value: boolean) =>
          value ? <StatusTag label={t('contacts.status.favorite', '常用')} tone="success" /> : '-',
      },
      {
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: canManageProfiles ? 280 : 210,
        render: (_, record) => {
          const rowButtons: TableButtonProps[] = [];
          if (canDetail) {
            rowButtons.push({
              key: 'detail',
              sort: 0,
              text: t('contacts.action.detail', '查看名片'),
              icon: 'EyeOutlined',
              disabled: busy,
              onClick: () => openMemberDetail(record.userId),
            });
          }
          if (canToggleFavorite) {
            rowButtons.push({
              key: 'toggleFavorite',
              sort: 1,
              text: record.favorite
                ? t('contacts.action.unfavorite', '取消常用')
                : t('contacts.action.favorite', '设为常用'),
              icon: record.favorite ? 'StarFilled' : 'StarOutlined',
              disabled: busy,
              onClick: () => void toggleFavorite('MEMBER', record.userId, record.favorite),
            });
          }
          if (canManageProfiles || record.self) {
            rowButtons.push({
              key: 'editProfile',
              sort: 2,
              text: t('contacts.action.editProfile', '编辑企业名片'),
              icon: 'EditOutlined',
              disabled: busy,
              onClick: () => {
                if (record.self) {
                  openMyProfileDrawer();
                } else {
                  openMemberProfileById(record.userId);
                }
              },
            });
          }
          return (
            <TableActions
              appearance="row"
              buttons={rowButtons}
              selectedKeys={[record.userId]}
              selectedRows={[record]}
            />
          );
        },
      },
    ],
    [
      busy,
      canDetail,
      canManageProfiles,
      canToggleFavorite,
      locale,
      openMemberDetail,
      openMemberProfileById,
      openMyProfileDrawer,
      t,
      toggleFavorite,
    ],
  );

  if (capQuery.isLoading) {
    return (
      <div style={{display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100%'}}>
        <Spin />
      </div>
    );
  }

  if (capQuery.isError) {
    return (
      <Alert
        type="error"
        showIcon
        title={resolveApiErrorMessage(
          capQuery.error,
          t('contacts.error.invalidRequest', '通讯录请求参数无效'),
        )}
      />
    );
  }

  if (!capabilities || !capabilities.externalContactsEnabled) {
    return (
      <Alert
        type="info"
        showIcon
        title={t(
          'contacts.error.scopeUnsupported',
          '当前平台管理视图不支持通讯录，请切换到企业或个人工作空间',
        )}
      />
    );
  }

  if (!capabilities.organizationDirectoryEnabled) {
    return (
      <Alert
        type="info"
        showIcon
        title={t('contacts.error.orgDirectoryUnavailable', '当前个人空间不包含企业组织通讯录')}
      />
    );
  }

  const retryAction = (refetch: () => Promise<unknown>) => (
    <TableActions
      selectedKeys={[]}
      selectedRows={[]}
      buttons={[
        {
          key: 'retry',
          sort: 0,
          text: t('table.retry', '重试'),
          onClick: () => {
            void refetch();
          },
        },
      ]}
    />
  );

  return (
    <div className="sp-contacts-page">
      <div className="sp-contacts-org-layout">
        <OrgTreeSidebar
          treeData={treeData}
          treeLoading={treeQuery.isLoading}
          selectedOrgId={selectedOrgId}
          currentUserOrgId={capabilities.currentUserOrgId}
          includeSubOrgs={includeSubOrgs}
          onSelectOrg={handleSelectOrg}
          onIncludeSubOrgsChange={handleIncludeSubOrgsChange}
          onLoadChildren={handleLoadOrgChildren}
        />

        <section className="sp-contacts-main-pane">
          {schemaQuery.isError && (
            <Alert
              type="error"
              showIcon
              title={t('table.schemaLoadFail', '页面结构加载失败，请稍后重试。')}
              action={retryAction(schemaQuery.refetch)}
            />
          )}
          {membersQuery.isError && (
            <Alert
              type="error"
              showIcon
              title={resolveApiErrorMessage(
                membersQuery.error,
                t('table.pageLoadFail', '列表数据加载失败，请稍后重试。'),
              )}
              action={retryAction(membersQuery.refetch)}
            />
          )}
          <div className="sp-contacts-table-host">
            <DataTable<ContactMember>
              rowKey="userId"
              storageKey="contacts.organization-directory"
              fitContainer
              selectable={false}
              defaultOrder="provided"
              loading={membersQuery.isFetching || schemaQuery.isFetching}
              columns={columns}
              dataSource={membersQuery.isError ? [] : (membersQuery.data?.content ?? [])}
              refresh={() => {
                void refreshMembers();
              }}
              toolbarExtra={
                toolbarButtons.length > 0 ? (
                  <TableActions
                    appearance="toolbar"
                    buttons={toolbarButtons}
                    selectedKeys={[]}
                    selectedRows={[]}
                  />
                ) : undefined
              }
              query={
                querySchema
                  ? {
                      mode: 'remote',
                      schema: querySchema,
                      state: memberQuery,
                      onChange: next => {
                        setMemberQuery(next);
                        setMemberPage(0);
                      },
                    }
                  : undefined
              }
              scroll={{x: 1260}}
              pagination={{
                current: memberPage + 1,
                pageSize: memberSize,
                total: membersQuery.data?.page.totalElements ?? 0,
                onChange: (nextPage, nextSize) => {
                  setMemberSize(nextSize);
                  setMemberPage(nextSize === memberSize ? nextPage - 1 : 0);
                },
              }}
            />
          </div>
        </section>
      </div>

      <MemberCardDrawer
        open={detailOpen}
        loading={detailLoading}
        member={selectedDetail}
        busy={busy}
        onClose={closeMemberDetail}
        onToggleFavorite={member => void toggleFavorite('MEMBER', member.userId, member.favorite)}
        onCopy={val => void copyText(val)}
        onEditProfile={member => {
          if (member.self) {
            openMyProfileDrawer();
          } else {
            openMemberProfileDrawer(member);
          }
        }}
      />

      <ContactsFormsDrawer
        mode={drawerMode}
        submitting={busy}
        onClose={closeFormsDrawer}
        onSubmitMyProfile={handleSubmitMyProfile}
        onSubmitMemberProfile={handleSubmitMemberProfile}
        onSubmitExternal={async () => {}}
      />
    </div>
  );
}

export default function OrganizationDirectoryPage() {
  return <OrganizationDirectoryView key={JSON.stringify(useQueryScope())} />;
}
