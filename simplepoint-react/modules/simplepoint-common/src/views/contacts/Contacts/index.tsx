import {Alert, Space, Spin, Tabs, Typography} from 'antd';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  subscribeQueryScope,
} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import {useCallback, useEffect, useState, useSyncExternalStore} from 'react';
import {
  contactsApi,
  type ContactsCapabilities,
  type ExternalContact,
  type FavoriteTargetType,
} from '@/api/contacts';
import ContactsFormsDrawer from '../components/ContactsFormsDrawer';
import ExternalContactsTab from '../components/ExternalContactsTab';
import FavoriteContactsTab from '../components/FavoriteContactsTab';
import MemberCardDrawer from '../components/MemberCardDrawer';
import OrganizationDirectoryTab from '../components/OrganizationDirectoryTab';
import {
  extractErrorMessage,
  resolveDefaultContactsTab,
  type ContactsTabKey,
} from '../components/model';
import {useContactsActions} from '../components/useContactsActions';
import '../components/contacts.css';

const ContactsPage = () => {
  const scope = useSyncExternalStore(
    subscribeQueryScope,
    getQueryScopeSnapshot,
    () => EMPTY_QUERY_SCOPE,
  );
  return <ContactsWorkspace key={scope} scope={scope} />;
};

const ContactsWorkspace = ({scope}: {scope: string}) => {
  const {t, ensure} = useI18n();

  useEffect(() => {
    void ensure(['contacts', 'table', 'common']);
  }, [ensure]);

  const [capabilities, setCapabilities] = useState<ContactsCapabilities | null>(null);
  const [capLoading, setCapLoading] = useState(true);
  const [capError, setCapError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<ContactsTabKey>('organization');
  const [reloadNonce, setReloadNonce] = useState(0);

  const triggerReload = useCallback(() => {
    setReloadNonce(prev => prev + 1);
  }, []);

  const {
    busy,
    detailOpen,
    detailLoading,
    selectedDetail,
    drawerMode,
    openMemberDetail,
    closeMemberDetail,
    openMyProfileDrawer,
    openMemberProfileDrawer,
    openExternalDrawer,
    closeFormsDrawer,
    copyText,
    toggleFavorite,
    handleSubmitMyProfile,
    handleSubmitMemberProfile,
    handleExportContacts,
    handleSubmitExternal,
    confirmDeleteExternal,
  } = useContactsActions({onReload: triggerReload});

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
        setActiveTab(resolveDefaultContactsTab(data));
      })
      .catch((err: unknown) => {
        if (controller.signal.aborted) return;
        setCapError(extractErrorMessage(err, t('contacts.error.invalidRequest', '通讯录请求参数无效')));
      })
      .finally(() => {
        if (!controller.signal.aborted) setCapLoading(false);
      });
    return () => controller.abort();
  }, [scope, t]);

  const handleExportOrganization = useCallback(
    (format: 'csv' | 'vcard', options: {orgId?: string; keyword?: string}) =>
      handleExportContacts(format, 'organization', options),
    [handleExportContacts],
  );

  const handleExportExternal = useCallback(
    (format: 'csv' | 'vcard', options: {keyword?: string}) =>
      handleExportContacts(format, 'external', options),
    [handleExportContacts],
  );

  const handleEditExternal = useCallback(
    (record: ExternalContact) => {
      openExternalDrawer(record, Boolean(capabilities?.sharedExternalContactsEnabled));
    },
    [capabilities?.sharedExternalContactsEnabled, openExternalDrawer],
  );

  const handleRemoveFavorite = useCallback(
    (targetType: FavoriteTargetType, targetId: string) =>
      toggleFavorite(targetType, targetId, true),
    [toggleFavorite],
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
      onClick: () => openExternalDrawer(null, capabilities.sharedExternalContactsEnabled),
    },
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
              <OrganizationDirectoryTab
                active={activeTab === 'organization'}
                capabilities={capabilities}
                reloadNonce={reloadNonce}
                busy={busy}
                onRefresh={triggerReload}
                onOpenMemberDetail={openMemberDetail}
                onToggleFavorite={toggleFavorite}
                onExport={handleExportOrganization}
              />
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
        <ExternalContactsTab
          active={activeTab === 'external'}
          capabilities={capabilities}
          reloadNonce={reloadNonce}
          busy={busy}
          onRefresh={triggerReload}
          onCopy={copyText}
          onToggleFavorite={toggleFavorite}
          onEditExternal={handleEditExternal}
          onDeleteExternal={confirmDeleteExternal}
          onExport={handleExportExternal}
        />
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
        <FavoriteContactsTab
          active={activeTab === 'favorites'}
          enabled={capabilities.externalContactsEnabled}
          reloadNonce={reloadNonce}
          busy={busy}
          onRefresh={triggerReload}
          onOpenMemberDetail={openMemberDetail}
          onCopy={copyText}
          onRemoveFavorite={handleRemoveFavorite}
        />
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
        onChange={key => setActiveTab(key as ContactsTabKey)}
        items={tabItems}
      />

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
        onSubmitExternal={handleSubmitExternal}
      />
    </div>
  );
};

export default ContactsPage;
