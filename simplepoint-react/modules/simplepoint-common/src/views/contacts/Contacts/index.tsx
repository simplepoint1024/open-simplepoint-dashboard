import {
  Alert,
  App,
  Avatar,
  Empty,
  Input,
  Segmented,
  Space,
  Spin,
  Switch,
  Tabs,
  Tag,
  Tree,
  Typography,
} from 'antd';
import type {DataNode} from 'antd/es/tree';
import {useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore} from 'react';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  subscribeQueryScope,
} from '@simplepoint/shared/api/queryScope';
import {createIcon} from '@simplepoint/shared/types/icon';
import {
  contactsApi,
  type ContactFavoriteItem,
  type ContactMember,
  type ContactMemberDetail,
  type ContactOrgNode,
  type ContactProfileUpdateCommand,
  type ContactsCapabilities,
  type ExternalContact,
  type ExternalContactInput,
  type ExternalContactScope,
  type FavoriteTargetType,
} from '@/api/contacts';
import MemberCardDrawer from '../components/MemberCardDrawer';
import ContactsFormsDrawer, {type ContactsDrawerMode} from '../components/ContactsFormsDrawer';
import '../components/contacts.css';

type OrgTreeNode = DataNode & {
  key: string;
  org: ContactOrgNode;
  children?: OrgTreeNode[];
};

const ALL_ORG_KEY = '__ALL__';

function toTreeNodes(nodes: ContactOrgNode[]): OrgTreeNode[] {
  return nodes.map(org => ({
    key: org.id,
    org,
    isLeaf: !org.hasChildren,
    title: (
      <span className="sp-contacts-org-tree-node">
        <span>{org.name}</span>
        <span className="sp-contacts-org-count">({org.totalMemberCount})</span>
      </span>
    ),
  }));
}

function attachChildren(
  list: OrgTreeNode[],
  targetKey: string,
  children: OrgTreeNode[],
): OrgTreeNode[] {
  return list.map(item => {
    if (item.key === targetKey) {
      return {...item, children};
    }
    if (item.children) {
      return {...item, children: attachChildren(item.children, targetKey, children)};
    }
    return item;
  });
}

const ContactsPage = () => {
  const scope = useSyncExternalStore(
    subscribeQueryScope,
    getQueryScopeSnapshot,
    () => EMPTY_QUERY_SCOPE,
  );
  return <ContactsWorkspace key={scope} scope={scope} />;
};

const ContactsWorkspace = ({scope}: {scope: string}) => {
  const {t, locale, ensure} = useI18n();
  const {message, modal} = App.useApp();

  useEffect(() => {
    void ensure(['contacts', 'table', 'common']);
  }, [ensure]);

  const [capabilities, setCapabilities] = useState<ContactsCapabilities | null>(null);
  const [capLoading, setCapLoading] = useState(true);
  const [capError, setCapError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<'organization' | 'external' | 'favorites'>('organization');

  // Organization directory state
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

  // External / Personal contacts state
  const [externalKeyword, setExternalKeyword] = useState('');
  const [externalScope, setExternalScope] = useState<'ALL' | ExternalContactScope>('ALL');
  const [externalGroup, setExternalGroup] = useState<string | undefined>(undefined);
  const [externalGroups, setExternalGroups] = useState<string[]>([]);
  const [externalFavoritesOnly, setExternalFavoritesOnly] = useState(false);
  const [externalPage, setExternalPage] = useState(0);
  const [externalSize, setExternalSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [externals, setExternals] = useState<ExternalContact[]>([]);
  const [externalTotal, setExternalTotal] = useState(0);
  const [externalsLoading, setExternalsLoading] = useState(false);

  // Favorites tab state
  const [favoritePage, setFavoritePage] = useState(0);
  const [favoriteSize, setFavoriteSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [favorites, setFavorites] = useState<ContactFavoriteItem[]>([]);
  const [favoriteTotal, setFavoriteTotal] = useState(0);
  const [favoritesLoading, setFavoritesLoading] = useState(false);

  // Drawers & write lock
  const [busy, setBusy] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [selectedDetail, setSelectedDetail] = useState<ContactMemberDetail | null>(null);
  const [drawerMode, setDrawerMode] = useState<ContactsDrawerMode>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const detailAbortRef = useRef<AbortController | null>(null);
  const profileAbortRef = useRef<AbortController | null>(null);

  const triggerReload = useCallback(() => {
    setReloadNonce(prev => prev + 1);
  }, []);

  // Load capabilities for active scope
  useEffect(() => {
    const controller = new AbortController();
    setCapLoading(true);
    setCapError(null);
    contactsApi
      .capabilities(controller.signal)
      .then(data => {
        if (controller.signal.aborted) return;
        setCapabilities(data);
        setActiveTab(data.organizationDirectoryEnabled ? 'organization' : 'external');
      })
      .catch(err => {
        if (controller.signal.aborted) return;
        setCapError(err?.message || t('contacts.error.invalidRequest', '通讯录请求参数无效'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setCapLoading(false);
      });
    return () => controller.abort();
  }, [scope, t]);

  // Load organization root tree when organization directory is enabled
  useEffect(() => {
    if (!capabilities?.organizationDirectoryEnabled) {
      setTreeData([]);
      return;
    }
    const controller = new AbortController();
    setTreeLoading(true);
    contactsApi
      .tree({page: 0, size: 200}, controller.signal)
      .then(page => {
        if (controller.signal.aborted) return;
        setTreeData(toTreeNodes(page.content));
      })
      .catch(() => {
        if (!controller.signal.aborted) setTreeData([]);
      })
      .finally(() => {
        if (!controller.signal.aborted) setTreeLoading(false);
      });
    return () => controller.abort();
  }, [capabilities?.organizationDirectoryEnabled, reloadNonce]);

  // Load organization members
  useEffect(() => {
    if (!capabilities?.organizationDirectoryEnabled || activeTab !== 'organization') return;
    const controller = new AbortController();
    setMembersLoading(true);
    contactsApi
      .members(
        {
          orgId: selectedOrgId,
          includeSubOrgs,
          keyword: memberKeyword.trim() || undefined,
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
    capabilities?.organizationDirectoryEnabled,
    activeTab,
    selectedOrgId,
    includeSubOrgs,
    memberKeyword,
    memberFavoritesOnly,
    memberPage,
    memberSize,
    reloadNonce,
  ]);

  // Load external / personal contacts and groups
  useEffect(() => {
    if (!capabilities?.externalContactsEnabled || activeTab !== 'external') return;
    const controller = new AbortController();
    setExternalsLoading(true);
    Promise.all([
      contactsApi.externalContacts(
        {
          keyword: externalKeyword.trim() || undefined,
          groupName: externalGroup,
          scope: externalScope === 'ALL' ? undefined : externalScope,
          favoritesOnly: externalFavoritesOnly,
          page: externalPage,
          size: externalSize,
        },
        controller.signal,
      ),
      contactsApi.externalGroups(controller.signal),
    ])
      .then(([page, groups]) => {
        if (controller.signal.aborted) return;
        setExternals(page.content);
        setExternalTotal(page.totalElements);
        setExternalGroups(groups);
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setExternals([]);
          setExternalTotal(0);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setExternalsLoading(false);
      });
    return () => controller.abort();
  }, [
    capabilities?.externalContactsEnabled,
    activeTab,
    externalKeyword,
    externalGroup,
    externalScope,
    externalFavoritesOnly,
    externalPage,
    externalSize,
    reloadNonce,
  ]);

  // Load favorites tab
  useEffect(() => {
    if (!capabilities?.externalContactsEnabled || activeTab !== 'favorites') return;
    const controller = new AbortController();
    setFavoritesLoading(true);
    contactsApi
      .favorites({page: favoritePage, size: favoriteSize}, controller.signal)
      .then(page => {
        if (controller.signal.aborted) return;
        setFavorites(page.content);
        setFavoriteTotal(page.totalElements);
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setFavorites([]);
          setFavoriteTotal(0);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setFavoritesLoading(false);
      });
    return () => controller.abort();
  }, [capabilities?.externalContactsEnabled, activeTab, favoritePage, favoriteSize, reloadNonce]);

  useEffect(() => {
    return () => {
      detailAbortRef.current?.abort();
      profileAbortRef.current?.abort();
    };
  }, []);

  const handleLoadOrgChildren = useCallback(async (node: any) => {
    const key = String(node.key);
    if (node.children?.length || node.isLeaf) return;
    const page = await contactsApi.tree({parentId: key, page: 0, size: 200});
    setTreeData(prev => attachChildren(prev, key, toTreeNodes(page.content)));
  }, []);

  const openMemberDetail = useCallback((userId: string) => {
    detailAbortRef.current?.abort();
    const controller = new AbortController();
    detailAbortRef.current = controller;
    setDetailOpen(true);
    setDetailLoading(true);
    setSelectedDetail(null);
    contactsApi
      .memberDetail(userId, controller.signal)
      .then(detail => {
        if (!controller.signal.aborted) setSelectedDetail(detail);
      })
      .catch(() => {
        if (!controller.signal.aborted) setSelectedDetail(null);
      })
      .finally(() => {
        if (!controller.signal.aborted) setDetailLoading(false);
      });
  }, []);

  const openMyProfileDrawer = useCallback(() => {
    profileAbortRef.current?.abort();
    const controller = new AbortController();
    profileAbortRef.current = controller;
    setDrawerMode({kind: 'myProfile', initial: null, loading: true});
    contactsApi
      .myProfile(controller.signal)
      .then(profile => {
        if (!controller.signal.aborted) {
          setDrawerMode({kind: 'myProfile', initial: profile, loading: false});
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) setDrawerMode(null);
      });
  }, []);

  const copyText = useCallback(
    async (value: string) => {
      try {
        await navigator.clipboard.writeText(value);
        message.success(t('contacts.message.copied', '已复制到剪贴板'));
      } catch {
        message.warning(value);
      }
    },
    [message, t],
  );

  const toggleFavorite = useCallback(
    async (targetType: FavoriteTargetType, targetId: string, currentlyFavorite: boolean) => {
      if (busy) return;
      setBusy(true);
      try {
        if (currentlyFavorite) {
          await contactsApi.removeFavorite(targetType, targetId);
          message.success(t('contacts.message.favoriteRemoved', '已移出常用联系人'));
        } else {
          await contactsApi.addFavorite(targetType, targetId);
          message.success(t('contacts.message.favoriteAdded', '已加入常用联系人'));
        }
        setSelectedDetail(prev =>
          prev && targetType === 'MEMBER' && prev.userId === targetId
            ? {...prev, favorite: !currentlyFavorite}
            : prev,
        );
        triggerReload();
      } finally {
        setBusy(false);
      }
    },
    [busy, message, t, triggerReload],
  );

  const handleSubmitMyProfile = useCallback(
    async (payload: ContactProfileUpdateCommand) => {
      setBusy(true);
      try {
        await contactsApi.updateMyProfile(payload);
        message.success(t('contacts.message.profileSaved', '名片与隐私设置已保存'));
        setDrawerMode(null);
        triggerReload();
        if (selectedDetail?.self) {
          openMemberDetail(selectedDetail.userId);
        }
      } finally {
        setBusy(false);
      }
    },
    [message, openMemberDetail, selectedDetail, t, triggerReload],
  );

  const handleSubmitMemberProfile = useCallback(
    async (userId: string, payload: ContactProfileUpdateCommand) => {
      setBusy(true);
      try {
        let updated = await contactsApi.updateMemberProfile(userId, payload);
        if (payload.phoneVisibility || payload.emailVisibility) {
          updated = await contactsApi.updateMemberVisibility(userId, {
            phoneVisibility: payload.phoneVisibility,
            emailVisibility: payload.emailVisibility,
          });
        }
        message.success(t('contacts.message.memberProfileSaved', '成员企业名片已更新'));
        setDrawerMode(null);
        setSelectedDetail(updated);
        triggerReload();
      } finally {
        setBusy(false);
      }
    },
    [message, t, triggerReload],
  );

  const handleExportContacts = useCallback(
    async (format: 'csv' | 'vcard', exportScope: 'organization' | 'external') => {
      setBusy(true);
      try {
        const blob = await contactsApi.downloadExport({
          format,
          scope: exportScope,
          orgId: exportScope === 'organization' ? selectedOrgId : undefined,
          keyword:
            exportScope === 'organization'
              ? memberKeyword.trim() || undefined
              : externalKeyword.trim() || undefined,
        });
        const ext = format === 'vcard' ? 'vcf' : 'csv';
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `contacts-${exportScope}.${ext}`;
        link.click();
        URL.revokeObjectURL(url);
      } catch (err: any) {
        message.error(err?.message || t('contacts.error.exportFailed', '导出通讯录失败'));
      } finally {
        setBusy(false);
      }
    },
    [externalKeyword, memberKeyword, message, selectedOrgId, t],
  );

  const handleSubmitExternal = useCallback(
    async (editingId: string | null, payload: ExternalContactInput) => {
      setBusy(true);
      try {
        if (editingId) {
          await contactsApi.updateExternalContact(editingId, payload);
          message.success(t('contacts.message.externalUpdated', '联系人已更新'));
        } else {
          await contactsApi.createExternalContact(payload);
          message.success(t('contacts.message.externalCreated', '联系人已创建'));
        }
        setDrawerMode(null);
        triggerReload();
      } finally {
        setBusy(false);
      }
    },
    [message, t, triggerReload],
  );

  const confirmDeleteExternal = useCallback(
    (record: ExternalContact) => {
      modal.confirm({
        title: t('contacts.action.deleteExternal', '删除'),
        content: t(
          'contacts.message.deleteConfirm',
          '确定删除该联系人吗？删除后将从常用联系人中同步移除。',
        ),
        okType: 'danger',
        onOk: async () => {
          setBusy(true);
          try {
            await contactsApi.deleteExternalContact(record.id);
            message.success(t('contacts.message.externalDeleted', '联系人已删除'));
            triggerReload();
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [message, modal, t, triggerReload],
  );

  const memberColumns = useMemo<ColumnsType<ContactMember>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 210,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34} src={record.avatarUrl || undefined}>
              {record.name?.slice(0, 1).toUpperCase()}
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
        render: value => value || '-',
      },
      {
        key: 'jobTitle',
        dataIndex: 'jobTitle',
        title: t('contacts.field.jobTitle', '职位'),
        width: 150,
        render: value => value || '-',
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 170,
        render: (_, record) => (
          <Space size={6}>
            <span>
              {record.phone
                ? formatPhoneDisplay(record.phone, locale)
                : record.phoneVisibility === 'HIDDEN'
                  ? t('contacts.status.hidden', '已隐藏')
                  : '-'}
            </span>
            {record.phoneVisibility === 'MASKED' && (
              <StatusTag label={t('contacts.status.masked', '已脱敏')} tone="warning" />
            )}
          </Space>
        ),
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 210,
        render: (_, record) => (
          <Space size={6}>
            <span>
              {record.email ??
                (record.emailVisibility === 'HIDDEN'
                  ? t('contacts.status.hidden', '已隐藏')
                  : '-')}
            </span>
            {record.emailVisibility === 'MASKED' && (
              <StatusTag label={t('contacts.status.masked', '已脱敏')} tone="warning" />
            )}
          </Space>
        ),
      },
      {
        key: 'workLocation',
        dataIndex: 'workLocation',
        title: t('contacts.field.workLocation', '办公地点'),
        width: 140,
        render: value => value || '-',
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
              onClick: () => openMemberDetail(record.userId),
            },
            {
              key: 'favorite',
              sort: 1,
              text: record.favorite
                ? t('contacts.action.unfavorite', '取消常用')
                : t('contacts.action.favorite', '设为常用'),
              icon: record.favorite ? 'StarFilled' : 'StarOutlined',
              disabled: busy,
              onClick: () => void toggleFavorite('MEMBER', record.userId, record.favorite),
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
    [busy, openMemberDetail, t, toggleFavorite],
  );

  const externalColumns = useMemo<ColumnsType<ExternalContact>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 180,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34}>{record.name?.slice(0, 1).toUpperCase()}</Avatar>
            <div className="sp-contacts-person-meta">
              <span className="sp-contacts-person-name">
                <span>{record.name}</span>
                {record.favorite && (
                  <StatusTag label={t('contacts.status.favorite', '常用')} tone="success" />
                )}
              </span>
              {record.jobTitle && (
                <span className="sp-contacts-person-sub">{record.jobTitle}</span>
              )}
            </div>
          </div>
        ),
      },
      {
        key: 'company',
        dataIndex: 'company',
        title: t('contacts.field.company', '公司 / 单位'),
        width: 180,
        render: (_, record) =>
          [record.company, record.department].filter(Boolean).join(' · ') || '-',
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 150,
        render: value => (value ? formatPhoneDisplay(value, locale) : '-'),
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 200,
        render: value => value || '-',
      },
      {
        key: 'groupName',
        dataIndex: 'groupName',
        title: t('contacts.field.groupName', '分组标签'),
        width: 120,
        render: value => (value ? <Tag>{value}</Tag> : '-'),
      },
      ...(capabilities?.sharedExternalContactsEnabled
        ? [
            {
              key: 'scopeType',
              dataIndex: 'scopeType',
              title: t('contacts.field.scopeType', '可见范围'),
              width: 120,
              render: (value: ExternalContactScope) => (
                <StatusTag
                  label={
                    value === 'SHARED'
                      ? t('contacts.scope.shared', '企业共享')
                      : t('contacts.scope.personal', '个人私有')
                  }
                  tone={value === 'SHARED' ? 'processing' : 'neutral'}
                />
              ),
            } as ColumnsType<ExternalContact>[number],
          ]
        : []),
      {
        key: 'remark',
        dataIndex: 'remark',
        title: t('contacts.field.remark', '备注'),
        width: 180,
        ellipsis: true,
        render: value => value || '-',
      },
      {
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: 260,
        render: (_, record) => {
          const rowButtons: TableButtonProps[] = [
            {
              key: 'favorite',
              sort: 0,
              text: record.favorite
                ? t('contacts.action.unfavorite', '取消常用')
                : t('contacts.action.favorite', '设为常用'),
              icon: record.favorite ? 'StarFilled' : 'StarOutlined',
              disabled: busy,
              onClick: () => void toggleFavorite('EXTERNAL', record.id, record.favorite),
            },
            ...(record.phone
              ? [
                  {
                    key: 'copy',
                    sort: 1,
                    text: t('contacts.action.copyPhone', '复制手机号'),
                    icon: 'CopyOutlined',
                    disabled: busy,
                    onClick: () => void copyText(record.phone!),
                  } satisfies TableButtonProps,
                ]
              : []),
            ...(record.editable
              ? [
                  {
                    key: 'edit',
                    sort: 2,
                    text: t('contacts.action.editExternal', '编辑联系人'),
                    icon: 'EditOutlined',
                    disabled: busy,
                    onClick: () =>
                      setDrawerMode({
                        kind: 'external',
                        editing: record,
                        sharedSupported: Boolean(capabilities?.sharedExternalContactsEnabled),
                      }),
                  } satisfies TableButtonProps,
                  {
                    key: 'delete',
                    sort: 3,
                    text: t('contacts.action.deleteExternal', '删除'),
                    icon: 'DeleteOutlined',
                    danger: true,
                    disabled: busy,
                    onClick: () => confirmDeleteExternal(record),
                  } satisfies TableButtonProps,
                ]
              : []),
          ];
          return (
            <TableActions
              appearance="row"
              buttons={rowButtons}
              selectedKeys={[record.id]}
              selectedRows={[record]}
            />
          );
        },
      },
    ],
    [
      busy,
      capabilities?.sharedExternalContactsEnabled,
      confirmDeleteExternal,
      copyText,
      t,
      toggleFavorite,
    ],
  );

  const favoriteColumns = useMemo<ColumnsType<ContactFavoriteItem>>(
    () => [
      {
        key: 'name',
        title: t('contacts.field.name', '姓名'),
        width: 220,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={34} src={record.avatarUrl || undefined}>
              {record.name?.slice(0, 1).toUpperCase()}
            </Avatar>
            <div className="sp-contacts-person-meta">
              <span className="sp-contacts-person-name">
                <span>{record.name}</span>
                <StatusTag
                  label={
                    record.targetType === 'MEMBER'
                      ? t('contacts.tabs.organization', '企业通讯录')
                      : t('contacts.tabs.external', '外部联系人')
                  }
                  tone={record.targetType === 'MEMBER' ? 'processing' : 'neutral'}
                />
              </span>
              {record.subtitle && (
                <span className="sp-contacts-person-sub">{record.subtitle}</span>
              )}
            </div>
          </div>
        ),
      },
      {
        key: 'phone',
        dataIndex: 'phone',
        title: t('contacts.field.phone', '手机号'),
        width: 170,
        render: (_, record) => (record.phone ? formatPhoneDisplay(record.phone, locale) : '-'),
      },
      {
        key: 'email',
        dataIndex: 'email',
        title: t('contacts.field.email', '邮箱'),
        width: 220,
        render: (_, record) => record.email || '-',
      },
      {
        key: 'actions',
        title: t('contacts.field.actions', '操作'),
        fixed: 'right',
        width: 220,
        render: (_, record) => {
          const rowButtons: TableButtonProps[] = [
            ...(record.targetType === 'MEMBER'
              ? [
                  {
                    key: 'detail',
                    sort: 0,
                    text: t('contacts.action.detail', '查看名片'),
                    icon: 'EyeOutlined',
                    disabled: busy,
                    onClick: () => openMemberDetail(record.targetId),
                  } satisfies TableButtonProps,
                ]
              : []),
            ...(record.phoneVisible && record.phone
              ? [
                  {
                    key: 'copyPhone',
                    sort: 1,
                    text: t('contacts.action.copyPhone', '复制手机号'),
                    icon: 'CopyOutlined',
                    disabled: busy,
                    onClick: () => void copyText(record.phone!),
                  } satisfies TableButtonProps,
                ]
              : []),
            {
              key: 'unfavorite',
              sort: 2,
              text: t('contacts.action.unfavorite', '取消常用'),
              icon: 'StarFilled',
              disabled: busy,
              onClick: () => void toggleFavorite(record.targetType, record.targetId, true),
            },
          ];
          return (
            <TableActions
              appearance="row"
              buttons={rowButtons}
              selectedKeys={[`${record.targetType}:${record.targetId}`]}
              selectedRows={[record]}
            />
          );
        },
      },
    ],
    [busy, copyText, openMemberDetail, t, toggleFavorite],
  );

  if (capLoading) {
    return (
      <div style={{display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100%'}}>
        <Spin />
      </div>
    );
  }

  if (capError) {
    return <Alert type="error" showIcon title={capError} />;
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

  const headerButtons: TableButtonProps[] = [
    ...(capabilities.organizationDirectoryEnabled
      ? [
          {
            key: 'myProfile',
            sort: 0,
            text: t('contacts.action.myProfile', '我的名片与隐私'),
            icon: 'IdcardOutlined',
            disabled: busy,
            onClick: openMyProfileDrawer,
          } satisfies TableButtonProps,
        ]
      : []),
    {
      key: 'newExternal',
      sort: 1,
      text: t('contacts.action.newExternal', '新建联系人'),
      icon: 'PlusOutlined',
      type: 'primary',
      disabled: busy,
      onClick: () =>
        setDrawerMode({
          kind: 'external',
          editing: null,
          sharedSupported: capabilities.sharedExternalContactsEnabled,
        }),
    },
  ];

  const orgShortcutButtons: TableButtonProps[] = [
    {
      key: 'allOrgs',
      sort: 0,
      text: t('contacts.org.all', '全部成员'),
      icon: 'TeamOutlined',
      type: selectedOrgId ? 'default' : 'primary',
      onClick: () => {
        setSelectedOrgId(undefined);
        setMemberPage(0);
      },
    },
    ...(capabilities.currentUserOrgId
      ? [
          {
            key: 'myDept',
            sort: 1,
            text: t('contacts.org.myDepartment', '我的部门'),
            icon: 'ApartmentOutlined',
            type: selectedOrgId === capabilities.currentUserOrgId ? 'primary' : 'default',
            onClick: () => {
              setSelectedOrgId(capabilities.currentUserOrgId ?? undefined);
              setMemberPage(0);
            },
          } satisfies TableButtonProps,
        ]
      : []),
  ];

  const tabItems = [
    ...(capabilities.organizationDirectoryEnabled
      ? [
          {
            key: 'organization',
            label: (
              <Space size={6}>
                {createIcon('ApartmentOutlined')}
                <span>{t('contacts.tabs.organization', '企业通讯录')}</span>
              </Space>
            ),
            children: (
              <div className="sp-contacts-org-layout">
                <aside className="sp-contacts-org-sidebar">
                  <div className="sp-contacts-org-sidebar-head">
                    <Typography.Text strong>
                      {t('contacts.org.treeTitle', '组织架构')}
                    </Typography.Text>
                    <TableActions
                      appearance="toolbar"
                      buttons={orgShortcutButtons}
                      selectedKeys={[]}
                      selectedRows={[]}
                    />
                    <Space size={8}>
                      <Switch
                        size="small"
                        checked={includeSubOrgs}
                        onChange={checked => {
                          setIncludeSubOrgs(checked);
                          setMemberPage(0);
                        }}
                      />
                      <Typography.Text type="secondary">
                        {t('contacts.org.includeSubOrgs', '包含子部门')}
                      </Typography.Text>
                    </Space>
                  </div>
                  <div className="sp-contacts-org-sidebar-body">
                    {treeLoading ? (
                      <div style={{display: 'flex', justifyContent: 'center', padding: 24}}>
                        <Spin size="small" />
                      </div>
                    ) : treeData.length === 0 ? (
                      <Empty
                        image={Empty.PRESENTED_IMAGE_SIMPLE}
                        description={t('contacts.org.empty', '暂无组织部门')}
                      />
                    ) : (
                      <Tree
                        blockNode
                        treeData={treeData}
                        loadData={handleLoadOrgChildren}
                        selectedKeys={selectedOrgId ? [selectedOrgId] : [ALL_ORG_KEY]}
                        onSelect={keys => {
                          const next = keys[0] ? String(keys[0]) : undefined;
                          setSelectedOrgId(next === ALL_ORG_KEY ? undefined : next);
                          setMemberPage(0);
                        }}
                      />
                    )}
                  </div>
                </aside>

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
                          'export-csv': () => void handleExportContacts('csv', 'organization'),
                          'export-vcard': () => void handleExportContacts('vcard', 'organization'),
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
                      columns={memberColumns}
                      dataSource={members}
                      refresh={triggerReload}
                      scroll={{x: 1120}}
                      onRow={record => ({
                        onClick: () => openMemberDetail(record.userId),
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
            ),
          },
        ]
      : []),
    {
      key: 'external',
      label: (
        <Space size={6}>
          {createIcon('ContactsOutlined')}
          <span>
            {capabilities.organizationDirectoryEnabled
              ? t('contacts.tabs.external', '外部联系人')
              : t('contacts.tabs.personal', '我的联系人')}
          </span>
        </Space>
      ),
      children: (
        <section className="sp-contacts-main-pane">
          <div className="sp-contacts-filter-bar">
            <div className="sp-contacts-filter-group">
              <Input.Search
                allowClear
                style={{width: 320}}
                value={externalKeyword}
                placeholder={t(
                  'contacts.search.externalPlaceholder',
                  '搜索姓名、公司、分组、电话、邮箱或备注',
                )}
                onChange={e => {
                  setExternalKeyword(e.target.value);
                  setExternalPage(0);
                }}
                onSearch={val => {
                  setExternalKeyword(val);
                  setExternalPage(0);
                }}
              />
              {capabilities.sharedExternalContactsEnabled && (
                <Segmented
                  value={externalScope}
                  options={[
                    {value: 'ALL', label: t('contacts.filter.allScopes', '全部范围')},
                    {value: 'PERSONAL', label: t('contacts.scope.personal', '个人私有')},
                    {value: 'SHARED', label: t('contacts.scope.shared', '企业共享')},
                  ]}
                  onChange={val => {
                    setExternalScope(val as 'ALL' | ExternalContactScope);
                    setExternalPage(0);
                  }}
                />
              )}
              <Space size={6}>
                <Switch
                  size="small"
                  checked={externalFavoritesOnly}
                  onChange={checked => {
                    setExternalFavoritesOnly(checked);
                    setExternalPage(0);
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
                  'export-csv': () => void handleExportContacts('csv', 'external'),
                  'export-vcard': () => void handleExportContacts('vcard', 'external'),
                }}
              />
            )}
          </div>

          {externalGroups.length > 0 && (
            <div className="sp-contacts-group-chips">
              <Tag.CheckableTag
                className="sp-contacts-group-chip"
                checked={!externalGroup}
                onChange={() => {
                  setExternalGroup(undefined);
                  setExternalPage(0);
                }}
              >
                {t('contacts.filter.allGroups', '全部分组')}
              </Tag.CheckableTag>
              {externalGroups.map(group => (
                <Tag.CheckableTag
                  key={group}
                  className="sp-contacts-group-chip"
                  checked={externalGroup === group}
                  onChange={checked => {
                    setExternalGroup(checked ? group : undefined);
                    setExternalPage(0);
                  }}
                >
                  {group}
                </Tag.CheckableTag>
              ))}
            </div>
          )}

          <div className="sp-contacts-table-host">
            <DataTable<ExternalContact>
              rowKey="id"
              fitContainer
              selectable={false}
              defaultOrder="provided"
              loading={externalsLoading}
              columns={externalColumns}
              dataSource={externals}
              refresh={triggerReload}
              scroll={{x: 1180}}
              pagination={{
                current: externalPage + 1,
                pageSize: externalSize,
                total: externalTotal,
                onChange: (nextPage, nextSize) => {
                  setExternalPage(nextPage - 1);
                  setExternalSize(nextSize);
                },
              }}
            />
          </div>
        </section>
      ),
    },
    {
      key: 'favorites',
      label: (
        <Space size={6}>
          {createIcon('StarOutlined')}
          <span>{t('contacts.tabs.favorites', '常用联系人')}</span>
        </Space>
      ),
      children: (
        <section className="sp-contacts-main-pane">
          <div className="sp-contacts-table-host">
            <DataTable<ContactFavoriteItem>
              rowKey={record => `${record.targetType}:${record.targetId}`}
              fitContainer
              selectable={false}
              defaultOrder="provided"
              loading={favoritesLoading}
              columns={favoriteColumns}
              dataSource={favorites}
              refresh={triggerReload}
              scroll={{x: 920}}
              pagination={{
                current: favoritePage + 1,
                pageSize: favoriteSize,
                total: favoriteTotal,
                onChange: (nextPage, nextSize) => {
                  setFavoritePage(nextPage - 1);
                  setFavoriteSize(nextSize);
                },
              }}
            />
          </div>
        </section>
      ),
    },
  ];

  return (
    <div className="sp-contacts-page">
      <div className="sp-contacts-header">
        <Space size={10} wrap>
          <Typography.Title level={4} style={{margin: 0}}>
            {t('contacts.title', '通讯录')}
          </Typography.Title>
          {capabilities.tenantName && (
            <StatusTag
              label={capabilities.tenantName}
              tone={capabilities.organizationDirectoryEnabled ? 'processing' : 'neutral'}
            />
          )}
        </Space>
        <TableActions
          appearance="toolbar"
          buttons={headerButtons}
          selectedKeys={[]}
          selectedRows={[]}
        />
      </div>

      <Tabs
        className="sp-contacts-tabs"
        activeKey={activeTab}
        onChange={key => setActiveTab(key as 'organization' | 'external' | 'favorites')}
        items={tabItems}
      />

      <MemberCardDrawer
        open={detailOpen}
        loading={detailLoading}
        member={selectedDetail}
        busy={busy}
        onClose={() => {
          detailAbortRef.current?.abort();
          setDetailOpen(false);
        }}
        onToggleFavorite={member => void toggleFavorite('MEMBER', member.userId, member.favorite)}
        onCopy={val => void copyText(val)}
        onEditProfile={member => {
          if (member.self) {
            openMyProfileDrawer();
          } else {
            setDrawerMode({kind: 'memberProfile', member});
          }
        }}
      />

      <ContactsFormsDrawer
        mode={drawerMode}
        submitting={busy}
        onClose={() => {
          profileAbortRef.current?.abort();
          setDrawerMode(null);
        }}
        onSubmitMyProfile={handleSubmitMyProfile}
        onSubmitMemberProfile={handleSubmitMemberProfile}
        onSubmitExternal={handleSubmitExternal}
      />
    </div>
  );
};

export default ContactsPage;
