import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  type AnnouncementView,
  type ContentCapabilitiesView,
  type ContentReceiptSummaryView,
  contentApi,
  contentUrls,
} from '@/api/content';
import {
  announcementCategoryLabel,
  audienceLabel,
  priorityMeta,
  publishStatusMeta,
} from '../contentLabels';
import {
  AnnouncementDetailDrawer,
  AnnouncementEditorDrawer,
  type AnnouncementFormValues,
  AnnouncementReceiptsDrawer,
  defaultAnnouncementForm,
  toAnnouncementForm,
} from './AnnouncementDrawers';

const I18N_NAMESPACES = ['content', 'table', 'common'];

function AnnouncementsSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(contentUrls.announcements);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const list = useRemoteList<AnnouncementView>(contentUrls.announcements, pageSelected);
  const [caps, setCaps] = useState<ContentCapabilitiesView | null>(null);

  useEffect(() => {
    if (!pageSelected) return;
    const ctrl = new AbortController();
    contentApi
      .announcementCapabilities(ctrl.signal)
      .then(res => {
        if (!ctrl.signal.aborted) setCaps(res);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [pageSelected]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<AnnouncementView | null>(null);
  const [formData, setFormData] = useState<AnnouncementFormValues>(() => defaultAnnouncementForm());
  const [saving, setSaving] = useState(false);

  const [detailRecord, setDetailRecord] = useState<AnnouncementView | null>(null);
  const [acking, setAcking] = useState(false);

  const [receiptsRecord, setReceiptsRecord] = useState<AnnouncementView | null>(null);
  const [receiptsData, setReceiptsData] = useState<ContentReceiptSummaryView | null>(null);
  const [receiptsLoading, setReceiptsLoading] = useState(false);
  const [reminding, setReminding] = useState(false);

  const [deleting, setDeleting] = useState<AnnouncementView | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasOverlay = editorOpen || Boolean(detailRecord) || Boolean(receiptsRecord) || Boolean(deleting);
  const busy = saving || acking || reminding || deleteBusy || operation.busy;
  usePageRetention(!hasOverlay && !busy, hasOverlay || busy);

  // Support deep link `/content/announcements?id=...` from Portal widgets & Notifications.
  useEffect(() => {
    if (!pageSelected) return;
    const params = new URLSearchParams(window.location.search);
    const deepId = params.get('id');
    if (!deepId) return;
    const ctrl = new AbortController();
    contentApi
      .getAnnouncement(deepId, ctrl.signal)
      .then(res => {
        if (!ctrl.signal.aborted) setDetailRecord(res);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [pageSelected]);

  const openRead = useCallback(
    async (row: AnnouncementView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const fresh = await contentApi.getAnnouncement(row.id, req.signal);
        if (operation.current(req.signal)) {
          setDetailRecord(fresh);
          void list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.notFound', '加载公告失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const openReceipts = useCallback(
    async (row: AnnouncementView) => {
      setReceiptsRecord(row);
      setReceiptsLoading(true);
      try {
        const data = await contentApi.announcementReceipts(row.id);
        setReceiptsData(data);
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.internal', '加载签收统计失败')));
      } finally {
        setReceiptsLoading(false);
      }
    },
    [message, t],
  );

  const handleSave = useCallback(
    async (values: AnnouncementFormValues) => {
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = {
          code: values.code?.trim() || null,
          title: values.title.trim(),
          category: values.category,
          priority: values.priority,
          audienceType: values.audienceType || 'ALL',
          pinned: Boolean(values.pinned),
          popupOnLogin: Boolean(values.popupOnLogin),
          requireAck: Boolean(values.requireAck),
          summary: values.summary?.trim() || null,
          contentMarkdown: values.contentMarkdown,
          workflowDefinitionKey: values.workflowDefinitionKey?.trim() || null,
        };
        if (editing) {
          await contentApi.updateAnnouncement(editing.id, payload, req.signal);
        } else {
          await contentApi.createAnnouncement(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        message.success(editing ? t('common.updated', '已更新') : t('common.created', '已创建'));
        setEditorOpen(false);
        setEditing(null);
        await list.refresh();
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('common.saveFailed', '保存失败')));
        }
      } finally {
        operation.finish(req);
        setSaving(false);
      }
    },
    [editing, list, message, operation, t],
  );

  const handlePublish = useCallback(
    async (row: AnnouncementView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.publishAnnouncement(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.announcements.published', '通知公告已发布'));
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '发布失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleArchive = useCallback(
    async (row: AnnouncementView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.archiveAnnouncement(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.announcements.archived', '通知公告已归档'));
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '归档失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleAck = useCallback(
    async (id: string, remark: string) => {
      setAcking(true);
      try {
        const updated = await contentApi.ackAnnouncement(id, remark);
        setDetailRecord(updated);
        message.success(t('content.announcements.acked', '签收成功'));
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '签收失败')));
      } finally {
        setAcking(false);
      }
    },
    [list, message, t],
  );

  const handleRemind = useCallback(
    async (id: string) => {
      setReminding(true);
      try {
        const res = await contentApi.remindAnnouncement(id);
        message.success(
          t('content.announcements.reminded', `已向 ${res.remindedCount} 位未签收成员发送提醒`).replace(
            '{count}',
            String(res.remindedCount),
          ),
        );
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '催办失败')));
      } finally {
        setReminding(false);
      }
    },
    [message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleting) return;
    setDeleteBusy(true);
    setDeleteError('');
    try {
      await contentApi.deleteAnnouncement(deleting.id);
      message.success(t('common.deleted', '已删除'));
      setDeleting(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(resolveApiErrorMessage(err, t('common.deleteFailed', '删除失败')));
    } finally {
      setDeleteBusy(false);
    }
  }, [deleting, list, message, t]);

  const columns = useMemo<ColumnsType<AnnouncementView>>(
    () => [
      {
        title: t('content.field.code', '公告编号'),
        dataIndex: 'code',
        key: 'code',
        width: 140,
      },
      {
        title: t('content.field.title', '标题'),
        dataIndex: 'title',
        key: 'title',
        width: 280,
        render: (val: string, row) => (
          <Space size={6} wrap>
            {row.pinned ? <Tag color="gold">{t('content.field.pinned', '置顶')}</Tag> : null}
            <Typography.Link onClick={() => void openRead(row)}>{val}</Typography.Link>
          </Space>
        ),
      },
      {
        title: t('content.field.category', '分类'),
        dataIndex: 'category',
        key: 'category',
        width: 110,
        render: (v: string) => <Tag color="blue">{announcementCategoryLabel(v, t)}</Tag>,
      },
      {
        title: t('content.field.priority', '重要程度'),
        dataIndex: 'priority',
        key: 'priority',
        width: 100,
        render: (v: string) => {
          const meta = priorityMeta(v, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('content.field.status', '状态'),
        dataIndex: 'status',
        key: 'status',
        width: 105,
        render: (v: string) => {
          const meta = publishStatusMeta(v, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('content.field.audienceType', '受众范围'),
        dataIndex: 'audienceType',
        key: 'audienceType',
        width: 110,
        render: (v: string) => audienceLabel(v, t),
      },
      {
        title: t('content.field.ackProgress', '阅读/签收进度'),
        dataIndex: 'ackProgressLabel',
        key: 'ackProgressLabel',
        width: 140,
        render: (val: string, row) => (
          <Space size={4}>
            <span>{val}</span>
            {row.requireAck && row.status === 'PUBLISHED' && !row.currentUserAcknowledged ? (
              <StatusTag label={t('content.portal.pendingAck', '待签收')} tone="warning" />
            ) : null}
          </Space>
        ),
      },
      {
        title: t('content.field.publishedByName', '发布人'),
        dataIndex: 'publishedByName',
        key: 'publishedByName',
        width: 120,
        render: (v: string | null | undefined, row) => v || row.createdByName || '—',
      },
      {
        title: t('content.field.publishAt', '发布时间'),
        dataIndex: 'publishAt',
        key: 'publishAt',
        width: 170,
        render: (v: string | null | undefined) => (v ? formatDateTime(v, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 240,
        render: (_: unknown, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'read',
                sort: 0,
                icon: 'EyeOutlined',
                text: t('content.button.read', '阅读'),
                onClick: () => void openRead(row),
              },
              ...(caps?.canEdit
                ? [
                    {
                      key: 'edit',
                      sort: 1,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      onClick: () => {
                        setEditing(row);
                        setFormData(toAnnouncementForm(row));
                        setEditorOpen(true);
                      },
                    },
                  ]
                : []),
              ...(caps?.canPublish && row.status !== 'PUBLISHED'
                ? [
                    {
                      key: 'publish',
                      sort: 2,
                      icon: 'SendOutlined',
                      text: t('content.button.publish', '发布'),
                      onClick: () => void handlePublish(row),
                    },
                  ]
                : []),
              ...(caps?.canManage && row.status === 'PUBLISHED'
                ? [
                    {
                      key: 'receipts',
                      sort: 3,
                      icon: 'AuditOutlined',
                      text: t('content.button.receipts', '签收'),
                      onClick: () => void openReceipts(row),
                    },
                    {
                      key: 'archive',
                      sort: 4,
                      icon: 'InboxOutlined',
                      text: t('content.button.archive', '归档'),
                      onClick: () => void handleArchive(row),
                    },
                  ]
                : []),
              ...(caps?.canDelete
                ? [
                    {
                      key: 'delete',
                      sort: 5,
                      icon: 'DeleteOutlined',
                      text: t('table.button.delete', '删除'),
                      danger: true,
                      onClick: () => {
                        setDeleteError('');
                        setDeleting(row);
                      },
                    },
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [caps, handleArchive, handlePublish, locale, openRead, openReceipts, t],
  );

  return (
    <div style={{height: '100%', display: 'flex', flexDirection: 'column', gap: 8}}>
      {list.error ? (
        <Alert type="error" showIcon title={resolveApiErrorMessage(list.error, t('content.error.internal', '加载失败'))} />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<AnnouncementView>
          {...list.tableProps}
          rowKey="id"
          defaultOrder="provided"
          selectable={false}
          storageKey="content.announcements"
          columns={list.columns(columns)}
          fitContainer
          refresh={() => {
            void list.refresh();
          }}
          toolbarExtra={
            caps?.canCreate ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'add',
                    sort: 0,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('table.button.create', '新建'),
                    disabled: busy,
                    onClick: () => {
                      setEditing(null);
                      setFormData(defaultAnnouncementForm());
                      setEditorOpen(true);
                    },
                  },
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <AnnouncementEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={values => void handleSave(values)}
        onClose={() => {
          if (!saving) {
            setEditorOpen(false);
            setEditing(null);
          }
        }}
      />

      <AnnouncementDetailDrawer
        open={pageSelected && Boolean(detailRecord)}
        record={detailRecord}
        acking={acking}
        onAck={(id, remark) => void handleAck(id, remark)}
        onClose={() => setDetailRecord(null)}
      />

      <AnnouncementReceiptsDrawer
        open={pageSelected && Boolean(receiptsRecord)}
        record={receiptsRecord}
        summary={receiptsData}
        loading={receiptsLoading}
        reminding={reminding}
        onRemind={id => void handleRemind(id)}
        onClose={() => {
          setReceiptsRecord(null);
          setReceiptsData(null);
        }}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleting)}
        pending={deleteBusy}
        error={deleteError || undefined}
        title={t('content.announcements.deleteConfirm', '确认删除该通知公告？')}
        onConfirm={() => void handleDelete()}
        onCancel={() => {
          if (!deleteBusy) setDeleting(null);
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>{deleting?.title ?? ''}</Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function AnnouncementsPage() {
  const scope = useQueryScope();
  return <AnnouncementsSession key={JSON.stringify(scope)} />;
}
