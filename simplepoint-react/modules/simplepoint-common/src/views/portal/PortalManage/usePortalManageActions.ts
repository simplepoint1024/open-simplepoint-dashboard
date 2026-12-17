import {
  archivePortalDefinition,
  createPortalDefinition,
  deletePortalDefinition,
  duplicatePortalDefinition,
  fetchPortalDefinition,
  publishPortalDefinition,
  updatePortalDefinition,
  type PortalDefinitionView,
  type PortalDesignerMeta,
  type PortalDocument,
  type PortalSummaryView,
} from '@simplepoint/components/Portal';
import {App} from 'antd';
import {useCallback, useState} from 'react';
import {
  buildCreatePortalCommand,
  buildDefinitionPortalMeta,
  buildUpdatePortalCommand,
} from './portalManageHelpers';

export interface UsePortalManageActionsOptions {
  t: (key: string, fallback?: string) => string;
  extractError: (err: unknown, fallback: string) => string;
  refreshTable: () => Promise<void> | void;
  loadDesignerAssets: () => Promise<void>;
  onOpenEditing: (next: {meta: PortalDesignerMeta; document: PortalDocument} | null) => void;
}

export function usePortalManageActions({
  t,
  extractError,
  refreshTable,
  loadDesignerAssets,
  onOpenEditing,
}: UsePortalManageActionsOptions) {
  const {message, modal} = App.useApp();
  const [busyId, setBusyId] = useState<string | null>(null);
  const [savingDesign, setSavingDesign] = useState(false);

  const openEditDesigner = useCallback(
    async (row: PortalSummaryView) => {
      setBusyId(row.id);
      try {
        const [detail] = await Promise.all([fetchPortalDefinition(row.id), loadDesignerAssets()]);
        onOpenEditing({
          meta: buildDefinitionPortalMeta(detail),
          document: detail.draftDocument,
        });
      } catch (err) {
        message.error(extractError(err, '加载门户详情失败'));
      } finally {
        setBusyId(null);
      }
    },
    [loadDesignerAssets, onOpenEditing, message, extractError],
  );

  const persistPortal = useCallback(
    async (meta: PortalDesignerMeta, document: PortalDocument, publishAfter: boolean) => {
      setSavingDesign(true);
      try {
        let saved: PortalDefinitionView;
        if (meta.id) {
          saved = await updatePortalDefinition(meta.id, buildUpdatePortalCommand(meta, document));
        } else {
          saved = await createPortalDefinition(buildCreatePortalCommand(meta, document));
        }
        if (publishAfter) {
          await publishPortalDefinition(saved.id);
          message.success(t('portal.message.published', '门户已发布生效'));
        } else {
          message.success(
            meta.id
              ? t('portal.message.saved', '门户配置已保存')
              : t('portal.message.created', '门户草稿已创建'),
          );
        }
        onOpenEditing(null);
        await refreshTable();
      } catch (err) {
        const msg = extractError(err, '保存门户失败');
        message.error(msg);
        throw new Error(msg);
      } finally {
        setSavingDesign(false);
      }
    },
    [message, t, onOpenEditing, refreshTable, extractError],
  );

  const handlePublishRow = useCallback(
    (row: PortalSummaryView) => {
      modal.confirm({
        title: t('portal.action.publish', '发布门户'),
        content: t(
          'portal.confirm.publish',
          '确认发布当前门户？发布后目标角色和部门成员将立即按优先级看到此门户。',
        ),
        onOk: async () => {
          setBusyId(row.id);
          try {
            await publishPortalDefinition(row.id);
            message.success(t('portal.message.published', '门户已发布生效'));
            await refreshTable();
          } catch (err) {
            message.error(extractError(err, '发布失败'));
          } finally {
            setBusyId(null);
          }
        },
      });
    },
    [modal, t, message, refreshTable, extractError],
  );

  const handleArchiveRow = useCallback(
    (row: PortalSummaryView) => {
      modal.confirm({
        title: t('portal.action.archive', '下线归档'),
        content: t(
          'portal.confirm.archive',
          '确认下线归档此门户？归档后成员首页将不再展示该门户。',
        ),
        onOk: async () => {
          setBusyId(row.id);
          try {
            await archivePortalDefinition(row.id);
            message.success(t('portal.message.archived', '门户已归档下线'));
            await refreshTable();
          } catch (err) {
            message.error(extractError(err, '归档失败'));
          } finally {
            setBusyId(null);
          }
        },
      });
    },
    [modal, t, message, refreshTable, extractError],
  );

  const handleDuplicateRow = useCallback(
    async (row: PortalSummaryView) => {
      setBusyId(row.id);
      try {
        await duplicatePortalDefinition(row.id);
        message.success(t('portal.message.duplicated', '已复制为新门户草稿'));
        await refreshTable();
      } catch (err) {
        message.error(extractError(err, '复制失败'));
      } finally {
        setBusyId(null);
      }
    },
    [message, t, refreshTable, extractError],
  );

  const handleDeleteRow = useCallback(
    (row: PortalSummaryView) => {
      modal.confirm({
        title: t('portal.action.delete', '删除门户'),
        content: t(
          'portal.confirm.delete',
          '确认删除此门户？删除后将同时清理关联的个人微调记录。',
        ),
        okButtonProps: {danger: true},
        onOk: async () => {
          setBusyId(row.id);
          try {
            await deletePortalDefinition(row.id);
            message.success(t('portal.message.deleted', '门户已删除'));
            await refreshTable();
          } catch (err) {
            message.error(extractError(err, '删除失败'));
          } finally {
            setBusyId(null);
          }
        },
      });
    },
    [modal, t, message, refreshTable, extractError],
  );

  return {
    busyId,
    savingDesign,
    openEditDesigner,
    persistPortal,
    handlePublishRow,
    handleArchiveRow,
    handleDuplicateRow,
    handleDeleteRow,
  };
}
