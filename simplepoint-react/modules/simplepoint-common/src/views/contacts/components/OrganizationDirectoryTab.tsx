import {Avatar, Input, Space, Switch} from 'antd';
import type {EventDataNode} from 'antd/es/tree';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  contactsApi,
  type ContactMember,
  type ContactsCapabilities,
  type FavoriteTargetType,
} from '@/api/contacts';
import {
  attachOrgTreeChildren,
  formatAvatarInitial,
  normalizeSearchKeyword,
  resolvePrivacyFieldDisplay,
} from './model';
import OrgTreeSidebar, {toOrgTreeNodes, type OrgTreeNode} from './OrgTreeSidebar';

type Props = {
  active: boolean;
  capabilities: ContactsCapabilities;
  reloadNonce: number;
  busy: boolean;
  onRefresh: () => void;
  onOpenMemberDetail: (userId: string) => void;
  onToggleFavorite: (
    targetType: FavoriteTargetType,
    targetId: string,
    currentlyFavorite: boolean,
  ) => Promise<void>;
  onExport: (
    format: 'csv' | 'vcard',
    options: {orgId?: string; keyword?: string},
  ) => Promise<void>;
};

export default function OrganizationDirectoryTab({
  active,
  capabilities,
  reloadNonce,
  busy,
  onRefresh,
  onOpenMemberDetail,
  onToggleFavorite,
  onExport,
}: Props) {
  const {t, locale} = useI18n();

  const [treeData, setTreeData] = useState<OrgTreeNode[]>([]);
  const [treeLoading, setTreeLoading] = useState(false);
  const [selectedOrgId, setSelectedOrgId] = useState<string | undefined>(undefined);
  const [includeSubOrgs, setIncludeSubOrgs] = useState(true);
  const [memberKeyword, setMemberKeyword] = useState('');
  const [memberFavoritesOnly, setMemberFavoritesOnly] = useState(false);
  const [memberPage, setMemberPage] = useState(0);
  const [memberSize, setMemberSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [members, setMembers] = useState<ContactMember[]>([]);
  const [memberTotal, setMemberTotal] = useState(0);
  const [membersLoading, setMembersLoading] = useState(false);

  // Load organization root tree
  useEffect(() => {
    if (!capabilities.organizationDirectoryEnabled) {
      setTreeData([]);
      return;
    }
    const controller = new AbortController();
    setTreeLoading(true);
    contactsApi
      .tree({page: 0, size: 200}, controller.signal)
      .then(page => {
        if (controller.signal.aborted) return;
        setTreeData(toOrgTreeNodes(page.content));
      })
      .catch(() => {
        if (!controller.signal.aborted) setTreeData([]);
      })
      .finally(() => {
        if (!controller.signal.aborted) setTreeLoading(false);
      });
    return () => controller.abort();
  }, [capabilities.organizationDirectoryEnabled, reloadNonce]);

  // Load organization members
  useEffect(() => {
    if (!capabilities.organizationDirectoryEnabled || !active) return;
    const controller = new AbortController();
    setMembersLoading(true);
    contactsApi
      .members(
        {
          orgId: selectedOrgId,
          includeSubOrgs,
          keyword: normalizeSearchKeyword(memberKeyword),
          favoritesOnly: memberFavoritesOnly,
          page: memberPage,
          size: memberSize,
        },
        controller.signal,
      )
      .then(page => {
        if (controller.signal.aborted) return;
        setMembers(page.content);
        setMemberTotal(page.totalElements);
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setMembers([]);
          setMemberTotal(0);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setMembersLoading(false);
      });
    return () => controller.abort();
  }, [
    capabilities.organizationDirectoryEnabled,
    active,
    selectedOrgId,
    includeSubOrgs,
    memberKeyword,
    memberFavoritesOnly,
    memberPage,
    memberSize,
    reloadNonce,
  ]);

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

  const columns = useMemo<ColumnsType<ContactMember>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 210,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34} src={record.avatarUrl || undefined}>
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
              {record.employeeNo && (
                <span className="sp-contacts-person-sub">{record.employeeNo}</span>
              )}
            </div>
          </div>
        ),
      },
      {
        key: 'orgName',
        dataIndex: 'orgName',
        title: t('contacts.field.department', '所属部门'),
        width: 160,
        render: (value?: string | null) => value || '-',
      },
      {
        key: 'jobTitle',
        dataIndex: 'jobTitle',
        title: t('contacts.field.jobTitle', '职位'),
        width: 150,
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
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: 200,
        render: (_, record) => {
          const rowButtons: TableButtonProps[] = [
            {
              key: 'detail',
              sort: 0,
              text: t('contacts.action.detail', '查看名片'),
              icon: 'EyeOutlined',
              disabled: busy,
              onClick: () => onOpenMemberDetail(record.userId),
            },
            {
              key: 'favorite',
              sort: 1,
              text: record.favorite
                ? t('contacts.action.unfavorite', '取消常用')
                : t('contacts.action.favorite', '设为常用'),
              icon: record.favorite ? 'StarFilled' : 'StarOutlined',
              disabled: busy,
              onClick: () => void onToggleFavorite('MEMBER', record.userId, record.favorite),
            },
          ];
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
    [busy, locale, onOpenMemberDetail, onToggleFavorite, t],
  );

  return (
    <div className="sp-contacts-org-layout">
      <OrgTreeSidebar
        treeData={treeData}
        treeLoading={treeLoading}
        selectedOrgId={selectedOrgId}
        currentUserOrgId={capabilities.currentUserOrgId}
        includeSubOrgs={includeSubOrgs}
        onSelectOrg={handleSelectOrg}
        onIncludeSubOrgsChange={handleIncludeSubOrgsChange}
        onLoadChildren={handleLoadOrgChildren}
      />

      <section className="sp-contacts-main-pane">
        <div className="sp-contacts-filter-bar">
          <div className="sp-contacts-filter-group">
            <Input.Search
              allowClear
              style={{width: 320}}
              value={memberKeyword}
              placeholder={t(
                'contacts.search.memberPlaceholder',
                '搜索姓名、职位、工号、部门或可见手机号/邮箱',
              )}
              onChange={e => {
                setMemberKeyword(e.target.value);
                setMemberPage(0);
              }}
              onSearch={val => {
                setMemberKeyword(val);
                setMemberPage(0);
              }}
            />
            <Space size={6}>
              <Switch
                size="small"
                checked={memberFavoritesOnly}
                onChange={checked => {
                  setMemberFavoritesOnly(checked);
                  setMemberPage(0);
                }}
              />
              <span>{t('contacts.filter.favoritesOnly', '仅看常用')}</span>
            </Space>
          </div>
          {capabilities.allowExportToDeviceContacts && (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'export-csv',
                  sort: 0,
                  icon: 'DownloadOutlined',
                  text: t('contacts.action.exportCsv', '导出 CSV'),
                  disabled: busy,
                },
                {
                  key: 'export-vcard',
                  sort: 1,
                  icon: 'IdcardOutlined',
                  text: t('contacts.action.exportVcard', '导出 vCard'),
                  disabled: busy,
                },
              ]}
              onButtonEvents={{
                'export-csv': () =>
                  void onExport('csv', {orgId: selectedOrgId, keyword: memberKeyword}),
                'export-vcard': () =>
                  void onExport('vcard', {orgId: selectedOrgId, keyword: memberKeyword}),
              }}
            />
          )}
        </div>
        <div className="sp-contacts-table-host">
          <DataTable<ContactMember>
            rowKey="userId"
            fitContainer
            selectable={false}
            defaultOrder="provided"
            loading={membersLoading}
            columns={columns}
            dataSource={members}
            refresh={onRefresh}
            scroll={{x: 1120}}
            onRow={record => ({
              onClick: () => onOpenMemberDetail(record.userId),
              style: {cursor: 'pointer'},
            })}
            pagination={{
              current: memberPage + 1,
              pageSize: memberSize,
              total: memberTotal,
              onChange: (nextPage, nextSize) => {
                setMemberPage(nextPage - 1);
                setMemberSize(nextSize);
              },
            }}
          />
        </div>
      </section>
    </div>
  );
}
