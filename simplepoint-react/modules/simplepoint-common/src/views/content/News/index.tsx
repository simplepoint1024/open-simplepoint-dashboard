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
  type ContentCapabilitiesView,
  type NewsCommentView,
  type NewsView,
  contentApi,
  contentUrls,
} from '@/api/content';
import {newsChannelLabel, publishStatusMeta} from '../contentLabels';
import {
  NewsDetailDrawer,
  NewsEditorDrawer,
  type NewsFormValues,
  defaultNewsForm,
  toNewsForm,
} from './NewsDrawers';

const I18N_NAMESPACES = ['content', 'table', 'common'];

function NewsSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(contentUrls.news);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const list = useRemoteList<NewsView>(contentUrls.news, pageSelected);
  const [caps, setCaps] = useState<ContentCapabilitiesView | null>(null);

  useEffect(() => {
    if (!pageSelected) return;
    const ctrl = new AbortController();
    contentApi
      .newsCapabilities(ctrl.signal)
      .then(res => {
        if (!ctrl.signal.aborted) setCaps(res);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [pageSelected]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<NewsView | null>(null);
  const [formData, setFormData] = useState<NewsFormValues>(() => defaultNewsForm());
  const [saving, setSaving] = useState(false);

  const [detailRecord, setDetailRecord] = useState<NewsView | null>(null);
  const [comments, setComments] = useState<NewsCommentView[]>([]);
  const [liking, setLiking] = useState(false);
  const [commenting, setCommenting] = useState(false);

  const [deleting, setDeleting] = useState<NewsView | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasOverlay = editorOpen || Boolean(detailRecord) || Boolean(deleting);
  const busy = saving || liking || commenting || deleteBusy || operation.busy;
  usePageRetention(!hasOverlay && !busy, hasOverlay || busy);

  const openRead = useCallback(
    async (id: string) => {
      try {
        const [article, commentItems] = await Promise.all([
          contentApi.getNews(id),
          contentApi.newsComments(id).catch(() => []),
        ]);
        setDetailRecord(article);
        setComments(commentItems);
        void list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.notFound', '加载新闻失败')));
      }
    },
    [list, message, t],
  );

  useEffect(() => {
    if (!pageSelected) return;
    const params = new URLSearchParams(window.location.search);
    const deepId = params.get('id');
    if (deepId) void openRead(deepId);
  }, [openRead, pageSelected]);

  const handleSave = useCallback(
    async (values: NewsFormValues) => {
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = {
          title: values.title.trim(),
          channel: values.channel,
          authorName: values.authorName?.trim() || null,
          sourceDepartmentName: values.sourceDepartmentName?.trim() || null,
          coverImageUrl: values.coverImageUrl?.trim() || null,
          headline: Boolean(values.headline),
          carouselFeatured: Boolean(values.carouselFeatured),
          carouselOrder: Number(values.carouselOrder ?? 100),
          allowComments: values.allowComments !== false,
          summary: values.summary?.trim() || null,
          contentMarkdown: values.contentMarkdown,
        };
        if (editing) {
          await contentApi.updateNews(editing.id, payload, req.signal);
        } else {
          await contentApi.createNews(payload, req.signal);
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
    async (row: NewsView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.publishNews(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.news.published', '新闻动态已发布'));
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
    async (row: NewsView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.archiveNews(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.news.archived', '新闻动态已归档'));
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

  const handleLike = useCallback(
    async (id: string) => {
      setLiking(true);
      try {
        const updated = await contentApi.toggleNewsLike(id);
        setDetailRecord(updated);
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '操作失败')));
      } finally {
        setLiking(false);
      }
    },
    [list, message, t],
  );

  const handleAddComment = useCallback(
    async (id: string, body: string) => {
      setCommenting(true);
      try {
        const added = await contentApi.addNewsComment(id, body);
        setComments(prev => [added, ...prev]);
        message.success(t('content.news.commentPosted', '评论已发表'));
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '发表评论失败')));
      } finally {
        setCommenting(false);
      }
    },
    [list, message, t],
  );

  const handleDeleteComment = useCallback(
    async (newsId: string, commentId: string) => {
      try {
        await contentApi.deleteNewsComment(newsId, commentId);
        setComments(prev => prev.filter(c => c.id !== commentId));
        message.success(t('common.deleted', '已删除'));
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('common.deleteFailed', '删除评论失败')));
      }
    },
    [list, message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleting) return;
    setDeleteBusy(true);
    setDeleteError('');
    try {
      await contentApi.deleteNews(deleting.id);
      message.success(t('common.deleted', '已删除'));
      setDeleting(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(resolveApiErrorMessage(err, t('common.deleteFailed', '删除失败')));
    } finally {
      setDeleteBusy(false);
    }
  }, [deleting, list, message, t]);

  const columns = useMemo<ColumnsType<NewsView>>(
    () => [
      {
        title: t('content.field.title', '标题'),
        dataIndex: 'title',
        key: 'title',
        width: 280,
        render: (val: string, row) => (
          <Space size={6} wrap>
            {row.headline ? <Tag color="purple">{t('content.field.headline', '头条')}</Tag> : null}
            {row.carouselFeatured ? <Tag color="gold">{t('content.field.carouselFeatured', '轮播')}</Tag> : null}
            <Typography.Link onClick={() => void openRead(row.id)}>{val}</Typography.Link>
          </Space>
        ),
      },
      {
        title: t('content.field.channel', '新闻栏目'),
        dataIndex: 'channel',
        key: 'channel',
        width: 110,
        render: (v: string) => <Tag color="blue">{newsChannelLabel(v, t)}</Tag>,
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
        title: t('content.field.authorName', '作者'),
        dataIndex: 'authorName',
        key: 'authorName',
        width: 120,
        render: (v: string | null | undefined) => v || '—',
      },
      {
        title: t('content.field.sourceDepartmentName', '供稿部门'),
        dataIndex: 'sourceDepartmentName',
        key: 'sourceDepartmentName',
        width: 130,
        render: (v: string | null | undefined) => v || '—',
      },
      {title: t('content.field.viewCount', '浏览量'), dataIndex: 'viewCount', key: 'viewCount', width: 90},
      {title: t('content.field.likeCount', '点赞数'), dataIndex: 'likeCount', key: 'likeCount', width: 90},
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
        width: 220,
        render: (_: unknown, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {key: 'read', sort: 0, icon: 'EyeOutlined', text: t('content.button.read', '阅读'), onClick: () => void openRead(row.id)},
              ...(caps?.canEdit
                ? [
                    {
                      key: 'edit',
                      sort: 1,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      onClick: () => {
                        setEditing(row);
                        setFormData(toNewsForm(row));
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
                      key: 'archive',
                      sort: 3,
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
                      sort: 4,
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
    [caps, handleArchive, handlePublish, locale, openRead, t],
  );

  return (
    <div style={{height: '100%', display: 'flex', flexDirection: 'column', gap: 8}}>
      {list.error ? (
        <Alert type="error" showIcon title={resolveApiErrorMessage(list.error, t('content.error.internal', '加载失败'))} />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<NewsView>
          {...list.tableProps}
          rowKey="id"
          defaultOrder="provided"
          selectable={false}
          storageKey="content.news"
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
                      setFormData(defaultNewsForm());
                      setEditorOpen(true);
                    },
                  },
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <NewsEditorDrawer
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

      <NewsDetailDrawer
        open={pageSelected && Boolean(detailRecord)}
        record={detailRecord}
        comments={comments}
        liking={liking}
        commenting={commenting}
        onLike={id => void handleLike(id)}
        onAddComment={handleAddComment}
        onDeleteComment={(newsId, commentId) => void handleDeleteComment(newsId, commentId)}
        onClose={() => {
          setDetailRecord(null);
          setComments([]);
        }}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleting)}
        pending={deleteBusy}
        error={deleteError || undefined}
        title={t('content.news.deleteConfirm', '确认删除该新闻动态？')}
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

export default function NewsPage() {
  const scope = useQueryScope();
  return <NewsSession key={JSON.stringify(scope)} />;
}
