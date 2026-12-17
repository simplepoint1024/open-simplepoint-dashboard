import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {App} from 'antd';
import {useCallback, useEffect, useLayoutEffect, useRef, useState} from 'react';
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
  hasVisibilityUpdate,
  normalizeSearchKeyword,
  patchMemberDetailFavorite,
} from './model';

type UseContactsActionsParams = {
  ownerKey: string;
  onReload: () => Promise<void> | void;
};

export function useContactsActions({ownerKey, onReload}: UseContactsActionsParams) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope(ownerKey);
  const selected = usePageSelected();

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

  useLayoutEffect(() => {
    if (!selected) {
      detailAbortRef.current?.abort();
      profileAbortRef.current?.abort();
    }
  }, [selected]);

  const closeAllOverlays = useCallback(() => {
    detailAbortRef.current?.abort();
    profileAbortRef.current?.abort();
    setDetailOpen(false);
    setDetailLoading(false);
    setSelectedDetail(null);
    setDrawerMode(null);
  }, []);

  const openMemberDetail = useCallback(
    (userId: string) => {
      if (!operation.current() || !operation.isSelected()) return;
      detailAbortRef.current?.abort();
      const controller = new AbortController();
      detailAbortRef.current = controller;
      setDetailOpen(true);
      setDetailLoading(true);
      setSelectedDetail(null);
      contactsApi
        .memberDetail(userId, controller.signal)
        .then(detail => {
          if (operation.current(controller.signal) && !controller.signal.aborted) {
            setSelectedDetail(detail);
          }
        })
        .catch((err: unknown) => {
          if (operation.current(controller.signal) && !controller.signal.aborted) {
            setSelectedDetail(null);
            if (operation.isSelected()) {
              message.error(
                resolveApiErrorMessage(err, t('contacts.error.memberNotFound', '未找到该组织成员')),
              );
            }
          }
        })
        .finally(() => {
          if (operation.current(controller.signal) && !controller.signal.aborted) {
            setDetailLoading(false);
          }
        });
    },
    [message, operation, t],
  );

  const closeMemberDetail = useCallback(() => {
    if (operation.isBusy()) return;
    detailAbortRef.current?.abort();
    setDetailOpen(false);
  }, [operation]);

  const openMyProfileDrawer = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
    profileAbortRef.current?.abort();
    const controller = new AbortController();
    profileAbortRef.current = controller;
    setDrawerMode({kind: 'myProfile', initial: null, loading: true});
    contactsApi
      .myProfile(controller.signal)
      .then(profile => {
        if (operation.current(controller.signal) && !controller.signal.aborted) {
          setDrawerMode({kind: 'myProfile', initial: profile, loading: false});
        }
      })
      .catch((err: unknown) => {
        if (operation.current(controller.signal) && !controller.signal.aborted) {
          setDrawerMode(null);
          if (operation.isSelected()) {
            message.error(
              resolveApiErrorMessage(err, t('contacts.error.invalidRequest', '通讯录请求参数无效')),
            );
          }
        }
      });
  }, [message, operation, t]);

  const openMemberProfileDrawer = useCallback(
    (member: ContactMemberDetail) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
      setDrawerMode({kind: 'memberProfile', member: structuredClone(member)});
    },
    [operation],
  );

  const openMemberProfileById = useCallback(
    (userId: string) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
      profileAbortRef.current?.abort();
      const controller = new AbortController();
      profileAbortRef.current = controller;
      contactsApi
        .memberDetail(userId, controller.signal)
        .then(detail => {
          if (!operation.current(controller.signal) || controller.signal.aborted) return;
          if (detail.self) {
            openMyProfileDrawer();
          } else {
            setDrawerMode({kind: 'memberProfile', member: detail});
          }
        })
        .catch((err: unknown) => {
          if (operation.current(controller.signal) && !controller.signal.aborted && operation.isSelected()) {
            message.error(
              resolveApiErrorMessage(err, t('contacts.error.memberNotFound', '未找到该组织成员')),
            );
          }
        });
    },
    [message, openMyProfileDrawer, operation, t],
  );

  const openExternalDrawer = useCallback(
    (editing: ExternalContact | null, sharedSupported: boolean) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
      setDrawerMode({
        kind: 'external',
        editing: editing ? structuredClone(editing) : null,
        sharedSupported,
      });
    },
    [operation],
  );

  const closeFormsDrawer = useCallback(() => {
    if (operation.isBusy()) return;
    profileAbortRef.current?.abort();
    setDrawerMode(null);
  }, [operation]);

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
      const req = operation.begin();
      if (!req) return;
      try {
        if (currentlyFavorite) {
          await contactsApi.removeFavorite(targetType, targetId, req.signal);
          if (operation.current(req.signal) && operation.isSelected()) {
            message.success(t('contacts.message.favoriteRemoved', '已移出常用联系人'));
          }
        } else {
          await contactsApi.addFavorite(targetType, targetId, req.signal);
          if (operation.current(req.signal) && operation.isSelected()) {
            message.success(t('contacts.message.favoriteAdded', '已加入常用联系人'));
          }
        }
        if (!operation.current(req.signal)) return;
        setSelectedDetail(prev =>
          patchMemberDetailFavorite(prev, targetType, targetId, currentlyFavorite),
        );
        await onReload();
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, onReload, operation, t],
  );

  const handleSubmitMyProfile = useCallback(
    async (payload: ContactProfileUpdateCommand) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contactsApi.updateMyProfile(payload, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('contacts.message.profileSaved', '名片与隐私设置已保存'));
        }
        setDrawerMode(null);
        await onReload();
        if (selectedDetail?.self) {
          openMemberDetail(selectedDetail.userId);
        }
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, onReload, openMemberDetail, operation, selectedDetail, t],
  );

  const handleSubmitMemberProfile = useCallback(
    async (userId: string, payload: ContactProfileUpdateCommand) => {
      const req = operation.begin();
      if (!req) return;
      try {
        let updated = await contactsApi.updateMemberProfile(userId, payload, req.signal);
        if (hasVisibilityUpdate(payload)) {
          updated = await contactsApi.updateMemberVisibility(
            userId,
            {
              phoneVisibility: payload.phoneVisibility,
              emailVisibility: payload.emailVisibility,
            },
            req.signal,
          );
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('contacts.message.memberProfileSaved', '成员企业名片已更新'));
        }
        setDrawerMode(null);
        setSelectedDetail(updated);
        await onReload();
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, onReload, operation, t],
  );

  const handleExportContacts = useCallback(
    async (
      format: 'csv' | 'vcard',
      exportScope: 'organization' | 'external',
      options?: {orgId?: string; keyword?: string},
    ) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const blob = await contactsApi.downloadExport(
          {
            format,
            scope: exportScope,
            orgId: exportScope === 'organization' ? options?.orgId : undefined,
            keyword: normalizeSearchKeyword(options?.keyword),
          },
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = buildExportFilename(format, exportScope);
        link.click();
        URL.revokeObjectURL(url);
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('contacts.error.exportFailed', '导出通讯录失败')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, operation, t],
  );

  const handleSubmitExternal = useCallback(
    async (editingId: string | null, payload: ExternalContactInput) => {
      const req = operation.begin();
      if (!req) return;
      try {
        if (editingId) {
          await contactsApi.updateExternalContact(editingId, payload, req.signal);
          if (operation.current(req.signal) && operation.isSelected()) {
            message.success(t('contacts.message.externalUpdated', '联系人已更新'));
          }
        } else {
          await contactsApi.createExternalContact(payload, req.signal);
          if (operation.current(req.signal) && operation.isSelected()) {
            message.success(t('contacts.message.externalCreated', '联系人已创建'));
          }
        }
        if (!operation.current(req.signal)) return;
        setDrawerMode(null);
        await onReload();
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, onReload, operation, t],
  );

  return {
    operation,
    busy: operation.busy,
    hasActiveOverlay: detailOpen || Boolean(drawerMode),
    detailOpen,
    detailLoading,
    selectedDetail,
    drawerMode,
    closeAllOverlays,
    openMemberDetail,
    closeMemberDetail,
    openMyProfileDrawer,
    openMemberProfileDrawer,
    openMemberProfileById,
    openExternalDrawer,
    closeFormsDrawer,
    copyText,
    toggleFavorite,
    handleSubmitMyProfile,
    handleSubmitMemberProfile,
    handleExportContacts,
    handleSubmitExternal,
  };
}
