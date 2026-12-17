import SimpleTable from '@simplepoint/components/SimpleTable';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, Avatar, Spin} from 'antd';
import {useCallback, useEffect, useMemo, type Key} from 'react';
import {
  CONTACTS_FAVORITES_PAGE_URL,
  contactsApi,
  type ContactFavoriteItem,
  type FavoriteTargetType,
} from '@/api/contacts';
import ContactsFormsDrawer from '../components/ContactsFormsDrawer';
import MemberCardDrawer from '../components/MemberCardDrawer';
import {
  enrichFavoriteContactsTableSchema,
  formatAvatarInitial,
} from '../components/model';
import {useContactsActions} from '../components/useContactsActions';
import '../components/contacts.css';

const TABLE_NAME = 'contacts-favorites';
const I18N_NAMESPACES = ['contacts', 'table', 'common'];

function FavoriteContactsView() {
  const {t, ensure, locale} = useI18n();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const capQuery = useData(
    ['contacts', 'capabilities'],
    ({signal}) => contactsApi.capabilities(signal),
    {retry: false},
  );
  const capabilities = capQuery.data;

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [CONTACTS_FAVORITES_PAGE_URL, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const {
    operation,
    busy,
    hasActiveOverlay,
    detailOpen,
    detailLoading,
    selectedDetail,
    drawerMode,
    closeAllOverlays,
    openMemberDetail,
    closeMemberDetail,
    openMyProfileDrawer,
    openMemberProfileDrawer,
    closeFormsDrawer,
    copyText,
    toggleFavorite,
    handleSubmitMyProfile,
    handleSubmitMemberProfile,
  } = useContactsActions({
    ownerKey: CONTACTS_FAVORITES_PAGE_URL,
    onReload: refreshTable,
  });

  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichFavoriteContactsTableSchema(schema, {
        member: t('contacts.tabs.organization', '企业通讯录'),
        external: t('contacts.tabs.external', '外部联系人'),
      }),
    [t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<ContactFavoriteItem>>>(
    () => ({
      name: {
        width: 200,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={30} src={record.avatarUrl || undefined}>
              {formatAvatarInitial(record.name)}
            </Avatar>
            <span className="sp-contacts-person-name">{record.name}</span>
          </div>
        ),
      },
      targetType: {
        width: 130,
        render: (value: unknown) => {
          const targetType = value as FavoriteTargetType;
          return (
            <StatusTag
              label={
                targetType === 'MEMBER'
                  ? t('contacts.tabs.organization', '企业通讯录')
                  : t('contacts.tabs.external', '外部联系人')
              }
              tone={targetType === 'MEMBER' ? 'processing' : 'neutral'}
            />
          );
        },
      },
      subtitle: {
        width: 200,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      phone: {
        width: 160,
        render: (value: unknown) =>
          typeof value === 'string' && value ? formatPhoneDisplay(value, locale) : '-',
      },
      email: {
        width: 210,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      favoritedAt: {
        width: 170,
        render: (value: unknown) =>
          typeof value === 'string' && value ? formatDateTime(value, locale) : '-',
      },
    }),
    [locale, t],
  );

  const isButtonVisible = useCallback((button: TableButtonProps, rows: ContactFavoriteItem[]) => {
    if (button.key === 'detail') {
      return rows.length === 0 || rows.every(row => row.targetType === 'MEMBER');
    }
    return true;
  }, []);

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: ContactFavoriteItem[]) => {
      if (hasActiveOverlay || busy || !operation.selected) {
        return true;
      }
      if (button.key === 'detail') {
        return rows.length !== 1 || rows[0].targetType !== 'MEMBER';
      }
      if (button.key === 'removeFavorite') {
        return rows.length !== 1;
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected],
  );

  const customButtonEvents = useMemo(
    () => ({
      detail: (_keys: Key[], rows: ContactFavoriteItem[]) => {
        if (rows.length === 1 && rows[0].targetType === 'MEMBER') {
          openMemberDetail(rows[0].targetId);
        }
      },
      removeFavorite: (_keys: Key[], rows: ContactFavoriteItem[]) => {
        if (rows.length === 1) {
          void toggleFavorite(rows[0].targetType, rows[0].targetId, true);
        }
      },
    }),
    [openMemberDetail, toggleFavorite],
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

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<ContactFavoriteItem>
        baseUrl={CONTACTS_FAVORITES_PAGE_URL}
        name={TABLE_NAME}
        storageKey="contacts.favorites"
        i18nNamespaces={I18N_NAMESPACES}
        schemaStaleTime={30_000}
        rowActions
        allowTabEviction={!hasActiveOverlay && !busy}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonVisible={isButtonVisible}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
        onReadAccessDenied={closeAllOverlays}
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
        onSubmitExternal={async () => {}}
      />
    </div>
  );
}

export default function FavoriteContactsPage() {
  return <FavoriteContactsView key={JSON.stringify(useQueryScope())} />;
}
