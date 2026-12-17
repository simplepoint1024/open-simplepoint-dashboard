import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatPhoneDisplay} from '@simplepoint/shared/format/regional';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Avatar, Modal, Spin, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState, type Key} from 'react';
import {
  CONTACTS_EXTERNAL_PAGE_URL,
  contactsApi,
  type ExternalContact,
  type ExternalContactScope,
} from '@/api/contacts';
import ContactsFormsDrawer from '../components/ContactsFormsDrawer';
import {
  enrichExternalContactsTableSchema,
  formatAvatarInitial,
} from '../components/model';
import {useContactsActions} from '../components/useContactsActions';
import '../components/contacts.css';

const TABLE_NAME = 'contacts-external';
const I18N_NAMESPACES = ['contacts', 'table', 'common'];

function ExternalContactsView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [deleting, setDeleting] = useState<ExternalContact | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);

  const capQuery = useData(
    ['contacts', 'capabilities'],
    ({signal}) => contactsApi.capabilities(signal),
    {retry: false},
  );
  const capabilities = capQuery.data;

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [CONTACTS_EXTERNAL_PAGE_URL, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const {
    operation,
    busy: actionsBusy,
    hasActiveOverlay: drawerActive,
    drawerMode,
    closeAllOverlays: closeActionOverlays,
    openExternalDrawer,
    closeFormsDrawer,
    toggleFavorite,
    handleExportContacts,
    handleSubmitExternal,
  } = useContactsActions({
    ownerKey: CONTACTS_EXTERNAL_PAGE_URL,
    onReload: refreshTable,
  });

  const hasActiveOverlay = drawerActive || Boolean(deleting);
  const busy = actionsBusy || deletingBusy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const closeAllOverlays = useCallback(() => {
    closeActionOverlays();
    setDeleting(null);
  }, [closeActionOverlays]);

  const handleConfirmDelete = useCallback(async () => {
    if (!deleting) return;
    const target = deleting;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    try {
      await contactsApi.deleteExternalContact(target.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('contacts.message.externalDeleted', '联系人已删除'));
      }
      setDeleting(null);
      await refreshTable();
    } catch (reason: unknown) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(
          resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
        );
      }
    } finally {
      operation.finish(req);
      if (operation.current()) {
        setDeletingBusy(false);
      }
    }
  }, [deleting, message, operation, refreshTable, t]);

  const sharedSupported = Boolean(capabilities?.sharedExternalContactsEnabled);
  const allowExport = Boolean(capabilities?.allowExportToDeviceContacts);

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichExternalContactsTableSchema(schema, {
        personal: t('contacts.scope.personal', '个人私有'),
        shared: t('contacts.scope.shared', '企业共享'),
        hideScopeColumn: !sharedSupported,
      }),
    [sharedSupported, t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<ExternalContact>>>(
    () => ({
      name: {
        width: 180,
        render: (_, record) => (
          <div className="sp-contacts-person-cell">
            <Avatar size={30}>{formatAvatarInitial(record.name)}</Avatar>
            <span className="sp-contacts-person-name">{record.name}</span>
          </div>
        ),
      },
      company: {
        width: 160,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      department: {
        width: 130,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      jobTitle: {
        width: 130,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      phone: {
        width: 150,
        render: (value: unknown) =>
          typeof value === 'string' && value ? formatPhoneDisplay(value, locale) : '-',
      },
      email: {
        width: 200,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      groupName: {
        width: 120,
        render: (value: unknown) => (typeof value === 'string' && value ? <Tag>{value}</Tag> : '-'),
      },
      scopeType: {
        width: 120,
        render: (value: unknown) => {
          const scope = value as ExternalContactScope;
          return (
            <StatusTag
              label={
                scope === 'SHARED'
                  ? t('contacts.scope.shared', '企业共享')
                  : t('contacts.scope.personal', '个人私有')
              }
              tone={scope === 'SHARED' ? 'processing' : 'neutral'}
            />
          );
        },
      },
      favorite: {
        width: 90,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('contacts.status.favorite', '常用')} tone="success" />
          ) : (
            '-'
          ),
      },
      remark: {
        width: 180,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      address: {
        width: 180,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '-'),
      },
      updatedAt: {
        width: 170,
        render: (value: unknown) =>
          typeof value === 'string' && value ? formatDateTime(value, locale) : '-',
      },
    }),
    [locale, t],
  );

  const customButtons = useMemo<TableButtonProps[]>(() => {
    const buttons: TableButtonProps[] = [
      {
        key: 'unfavorite',
        sort: 2,
        icon: 'StarFilled',
        text: t('contacts.action.unfavorite', '取消常用'),
        argumentMinSize: 1,
        argumentMaxSize: 1,
      },
    ];
    if (allowExport) {
      buttons.push({
        key: 'exportVcard',
        sort: 1.5,
        icon: 'IdcardOutlined',
        text: t('contacts.action.exportVcard', '导出 vCard'),
        argumentMinSize: 0,
        argumentMaxSize: -1,
      });
    }
    return buttons;
  }, [allowExport, t]);

  const isButtonVisible = useCallback((button: TableButtonProps, rows: ExternalContact[]) => {
    if (button.key === 'toggleFavorite') {
      return rows.length === 0 || rows.some(row => !row.favorite);
    }
    if (button.key === 'unfavorite') {
      return rows.length > 0 && rows.every(row => row.favorite);
    }
    return true;
  }, []);

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: ExternalContact[]) => {
      if (hasActiveOverlay || busy || !operation.selected) {
        return true;
      }
      if (button.key === 'edit' || button.key === 'delete') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]) || !rows[0].editable;
      }
      if (button.key === 'toggleFavorite' || button.key === 'unfavorite') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]);
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => openExternalDrawer(null, sharedSupported),
      edit: (_keys: Key[], rows: ExternalContact[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0]) && rows[0].editable) {
          openExternalDrawer(rows[0], sharedSupported);
        }
      },
      delete: (_keys: Key[], rows: ExternalContact[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          rows[0].editable
        ) {
          setDeleting(structuredClone(rows[0]));
        }
      },
      toggleFavorite: (_keys: Key[], rows: ExternalContact[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          void toggleFavorite('EXTERNAL', rows[0].id, rows[0].favorite);
        }
      },
      unfavorite: (_keys: Key[], rows: ExternalContact[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          void toggleFavorite('EXTERNAL', rows[0].id, true);
        }
      },
      export: () => {
        void handleExportContacts('csv', 'external');
      },
      exportVcard: () => {
        void handleExportContacts('vcard', 'external');
      },
    }),
    [
      handleExportContacts,
      hasActiveOverlay,
      openExternalDrawer,
      operation,
      sharedSupported,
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

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<ExternalContact>
        baseUrl={CONTACTS_EXTERNAL_PAGE_URL}
        name={TABLE_NAME}
        storageKey="contacts.external"
        i18nNamespaces={I18N_NAMESPACES}
        schemaStaleTime={30_000}
        rowActions
        allowTabEviction={!hasActiveOverlay && !busy}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtons={customButtons}
        customButtonEvents={customButtonEvents}
        isButtonVisible={isButtonVisible}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
        onReadAccessDenied={closeAllOverlays}
      />

      <ContactsFormsDrawer
        mode={drawerMode}
        submitting={busy}
        onClose={closeFormsDrawer}
        onSubmitMyProfile={async () => {}}
        onSubmitMemberProfile={async () => {}}
        onSubmitExternal={handleSubmitExternal}
      />

      <Modal
        open={Boolean(deleting) && selected}
        title={t('table.confirmDeleteTitle', '确认删除')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!deletingBusy}
        keyboard={!deletingBusy}
        onCancel={() => {
          if (!deletingBusy) setDeleting(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: deletingBusy,
                onClick: () => setDeleting(null),
              },
              {
                key: 'confirmDelete',
                sort: 2,
                type: 'primary',
                danger: true,
                icon: 'DeleteOutlined',
                text: t('contacts.action.deleteExternal', '删除'),
                loading: deletingBusy,
                onClick: () => {
                  void handleConfirmDelete();
                },
              },
            ]}
          />
        }
      >
        {deleting ? (
          <Typography.Paragraph style={{marginBottom: 0}}>
            {t(
              'contacts.message.deleteConfirm',
              '确定删除该联系人吗？删除后将从常用联系人中同步移除。',
            )}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function ExternalContactsPage() {
  return <ExternalContactsView key={JSON.stringify(useQueryScope())} />;
}
