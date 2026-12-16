import {App} from 'antd';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useCallback, useEffect, useRef, useState} from 'react';
import {
  contactsApi,
  type ContactMemberDetail,
  type ContactProfileUpdateCommand,
  type ExternalContact,
  type ExternalContactInput,
  type FavoriteTargetType,
} from '@/api/contacts';
import type {ContactsDrawerMode} from './ContactsFormsDrawer';
import {
  buildExportFilename,
  extractErrorMessage,
  hasVisibilityUpdate,
  normalizeSearchKeyword,
  patchMemberDetailFavorite,
} from './model';

type UseContactsActionsParams = {
  onReload: () => void;
};

export function useContactsActions({onReload}: UseContactsActionsParams) {
  const {t} = useI18n();
  const {message, modal} = App.useApp();

  const [busy, setBusy] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [selectedDetail, setSelectedDetail] = useState<ContactMemberDetail | null>(null);
  const [drawerMode, setDrawerMode] = useState<ContactsDrawerMode>(null);

  const detailAbortRef = useRef<AbortController | null>(null);
  const profileAbortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    return () => {
      detailAbortRef.current?.abort();
      profileAbortRef.current?.abort();
    };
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

  const closeMemberDetail = useCallback(() => {
    detailAbortRef.current?.abort();
    setDetailOpen(false);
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

  const openMemberProfileDrawer = useCallback((member: ContactMemberDetail) => {
    setDrawerMode({kind: 'memberProfile', member});
  }, []);

  const openExternalDrawer = useCallback(
    (editing: ExternalContact | null, sharedSupported: boolean) => {
      setDrawerMode({kind: 'external', editing, sharedSupported});
    },
    [],
  );

  const closeFormsDrawer = useCallback(() => {
    profileAbortRef.current?.abort();
    setDrawerMode(null);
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
          patchMemberDetailFavorite(prev, targetType, targetId, currentlyFavorite),
        );
        onReload();
      } finally {
        setBusy(false);
      }
    },
    [busy, message, onReload, t],
  );

  const handleSubmitMyProfile = useCallback(
    async (payload: ContactProfileUpdateCommand) => {
      setBusy(true);
      try {
        await contactsApi.updateMyProfile(payload);
        message.success(t('contacts.message.profileSaved', '名片与隐私设置已保存'));
        setDrawerMode(null);
        onReload();
        if (selectedDetail?.self) {
          openMemberDetail(selectedDetail.userId);
        }
      } finally {
        setBusy(false);
      }
    },
    [message, onReload, openMemberDetail, selectedDetail, t],
  );

  const handleSubmitMemberProfile = useCallback(
    async (userId: string, payload: ContactProfileUpdateCommand) => {
      setBusy(true);
      try {
        let updated = await contactsApi.updateMemberProfile(userId, payload);
        if (hasVisibilityUpdate(payload)) {
          updated = await contactsApi.updateMemberVisibility(userId, {
            phoneVisibility: payload.phoneVisibility,
            emailVisibility: payload.emailVisibility,
          });
        }
        message.success(t('contacts.message.memberProfileSaved', '成员企业名片已更新'));
        setDrawerMode(null);
        setSelectedDetail(updated);
        onReload();
      } finally {
        setBusy(false);
      }
    },
    [message, onReload, t],
  );

  const handleExportContacts = useCallback(
    async (
      format: 'csv' | 'vcard',
      exportScope: 'organization' | 'external',
      options?: {orgId?: string; keyword?: string},
    ) => {
      setBusy(true);
      try {
        const blob = await contactsApi.downloadExport({
          format,
          scope: exportScope,
          orgId: exportScope === 'organization' ? options?.orgId : undefined,
          keyword: normalizeSearchKeyword(options?.keyword),
        });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = buildExportFilename(format, exportScope);
        link.click();
        URL.revokeObjectURL(url);
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, t('contacts.error.exportFailed', '导出通讯录失败')));
      } finally {
        setBusy(false);
      }
    },
    [message, t],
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
        onReload();
      } finally {
        setBusy(false);
      }
    },
    [message, onReload, t],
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
            onReload();
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [message, modal, onReload, t],
  );

  return {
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
  };
}
