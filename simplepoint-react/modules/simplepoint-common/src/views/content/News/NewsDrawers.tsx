import type {RJSFSchema} from '@rjsf/utils';
import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Divider, Empty, Input, Space, Tag, Typography} from 'antd';
import {useMemo, useRef, useState} from 'react';
import type {NewsCommentView, NewsView} from '@/api/content';
import {NEWS_CHANNELS, newsChannelLabel, publishStatusMeta} from '../contentLabels';

export interface NewsFormValues {
  title: string;
  channel: string;
  authorName: string;
  sourceDepartmentName: string;
  coverImageUrl: string;
  headline: boolean;
  carouselFeatured: boolean;
  carouselOrder: number;
  allowComments: boolean;
  summary: string;
  contentMarkdown: string;
}

export function defaultNewsForm(): NewsFormValues {
  return {
    title: '',
    channel: 'COMPANY',
    authorName: '',
    sourceDepartmentName: '',
    coverImageUrl: '',
    headline: false,
    carouselFeatured: false,
    carouselOrder: 100,
    allowComments: true,
    summary: '',
    contentMarkdown: '',
  };
}

export function toNewsForm(row: NewsView): NewsFormValues {
  return {
    title: row.title ?? '',
    channel: row.channel ?? 'COMPANY',
    authorName: row.authorName ?? '',
    sourceDepartmentName: row.sourceDepartmentName ?? '',
    coverImageUrl: row.coverImageUrl ?? '',
    headline: Boolean(row.headline),
    carouselFeatured: Boolean(row.carouselFeatured),
    carouselOrder: row.carouselOrder ?? 100,
    allowComments: row.allowComments !== false,
    summary: row.summary ?? '',
    contentMarkdown: row.contentMarkdown ?? '',
  };
}

const NEWS_UI_SCHEMA = {
  headline: {'ui:widget': 'Switch'},
  carouselFeatured: {'ui:widget': 'Switch'},
  allowComments: {'ui:widget': 'Switch'},
  summary: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  contentMarkdown: {'ui:widget': 'MarkdownEditor', 'ui:options': {minHeight: 360, maxHeight: 540, defaultMode: 'split'}},
};

export function NewsEditorDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: NewsView | null;
  formData: NewsFormValues;
  saving: boolean;
  onChange: (next: NewsFormValues) => void;
  onSubmit: (values: NewsFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['title', 'channel', 'contentMarkdown'],
      properties: {
        title: {type: 'string', title: t('content.field.title', '新闻标题'), maxLength: 240},
        channel: {
          type: 'string',
          title: t('content.field.channel', '新闻栏目'),
          oneOf: NEWS_CHANNELS.map(c => ({const: c, title: newsChannelLabel(c, t)})),
        },
        authorName: {type: 'string', title: t('content.field.authorName', '作者'), maxLength: 160},
        sourceDepartmentName: {
          type: 'string',
          title: t('content.field.sourceDepartmentName', '供稿部门'),
          maxLength: 160,
        },
        coverImageUrl: {type: 'string', title: t('content.field.coverImageUrl', '封面图 URL'), maxLength: 512},
        headline: {type: 'boolean', title: t('content.field.headline', '设为头条')},
        carouselFeatured: {type: 'boolean', title: t('content.field.carouselFeatured', '推送至门户轮播横幅')},
        carouselOrder: {
          type: 'integer',
          title: t('content.field.carouselOrder', '轮播排序（越小越靠前）'),
          minimum: 0,
          maximum: 9999,
        },
        allowComments: {type: 'boolean', title: t('content.field.allowComments', '开放员工评论')},
        summary: {type: 'string', title: t('content.field.summary', '导语摘要'), maxLength: 500},
        contentMarkdown: {type: 'string', title: t('content.field.contentMarkdown', '新闻正文 (Markdown)')},
      },
    }),
    [t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={editing ? t('content.news.editTitle', '编辑新闻动态') : t('content.news.createTitle', '新建新闻动态')}
      defaultWidth={980}
      locked={saving}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('common.cancel', '取消'), disabled: saving, onClick: onClose},
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('common.save', '保存'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {open ? (
        <SForm
          key={editing?.id ?? 'new-news'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['content', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={NEWS_UI_SCHEMA}
          formData={formData}
          onChange={event => onChange((event.formData ?? formData) as NewsFormValues)}
          onSubmit={event => onSubmit(event.formData as NewsFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}

export function NewsDetailDrawer({
  open,
  record,
  comments,
  liking,
  commenting,
  onLike,
  onAddComment,
  onDeleteComment,
  onClose,
}: {
  open: boolean;
  record: NewsView | null;
  comments: NewsCommentView[];
  liking: boolean;
  commenting: boolean;
  onLike: (id: string) => void;
  onAddComment: (id: string, body: string) => Promise<void>;
  onDeleteComment: (id: string, commentId: string) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const [commentText, setCommentText] = useState('');

  if (!record) return null;
  const st = publishStatusMeta(record.status, t);

  const submitComment = async () => {
    const trimmed = commentText.trim();
    if (!trimmed) return;
    await onAddComment(record.id, trimmed);
    setCommentText('');
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={record.title}
      defaultWidth={780}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose},
            ...(record.status === 'PUBLISHED'
              ? [
                  {
                    key: 'like',
                    sort: 1,
                    type: (record.currentUserLiked ? 'default' : 'primary') as 'default' | 'primary',
                    icon: 'LikeOutlined',
                    text: `${record.currentUserLiked ? t('content.button.liked', '已赞') : t('content.button.like', '点赞')} (${record.likeCount})`,
                    loading: liking,
                    onClick: () => onLike(record.id),
                  },
                ]
              : []),
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        <Space wrap size={8}>
          <Tag color="blue">{newsChannelLabel(record.channel, t)}</Tag>
          <StatusTag label={st.label} tone={st.tone} />
          {record.headline ? <Tag color="purple">{t('content.field.headline', '头条')}</Tag> : null}
          {record.carouselFeatured ? <Tag color="gold">{t('content.field.carouselFeatured', '轮播推荐')}</Tag> : null}
          <Typography.Text type="secondary">
            {record.authorName || record.publishedByName || '—'} ·{' '}
            {record.publishAt ? formatDateTime(record.publishAt, locale) : formatDateTime(record.createdAt, locale)} ·{' '}
            {record.viewCount} {t('content.field.viewCount', '浏览')}
          </Typography.Text>
        </Space>
        {record.coverImageUrl ? (
          <img
            src={record.coverImageUrl}
            alt={record.title}
            style={{width: '100%', maxHeight: 260, objectFit: 'cover', borderRadius: 8}}
          />
        ) : null}
        {record.summary ? <Typography.Paragraph type="secondary">{record.summary}</Typography.Paragraph> : null}
        <Divider style={{margin: '6px 0'}} />
        <SafeMarkdown content={record.contentMarkdown} />

        {record.status === 'PUBLISHED' && record.allowComments ? (
          <>
            <Divider style={{margin: '8px 0'}} />
            <Typography.Text strong>
              {t('content.news.commentsTitle', '互动评论')} ({comments.length})
            </Typography.Text>
            <Space.Compact style={{width: '100%'}}>
              <Input
                value={commentText}
                onChange={e => setCommentText(e.target.value)}
                onPressEnter={() => void submitComment()}
                maxLength={1000}
                placeholder={t('content.news.commentPlaceholder', '发表你的看法...')}
              />
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'postComment',
                    sort: 0,
                    type: 'primary',
                    icon: 'SendOutlined',
                    text: t('content.news.postComment', '发表'),
                    loading: commenting,
                    onClick: () => void submitComment(),
                  },
                ]}
              />
            </Space.Compact>
            {comments.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('content.news.noComments', '暂无评论，快来抢沙发')} />
            ) : (
              <Space orientation="vertical" size={8} style={{width: '100%'}}>
                {comments.map(c => (
                  <div
                    key={c.id}
                    style={{
                      padding: '8px 12px',
                      borderRadius: 8,
                      border: '1px solid var(--ant-color-border-secondary)',
                    }}
                  >
                    <Space style={{width: '100%', justifyContent: 'space-between'}}>
                      <Typography.Text strong>{c.userName}</Typography.Text>
                      <Space size={8}>
                        <Typography.Text type="secondary" style={{fontSize: 12}}>
                          {formatDateTime(c.createdAt, locale)}
                        </Typography.Text>
                        {c.canDelete ? (
                          <TableActions
                            appearance="row"
                            selectedKeys={[c.id]}
                            selectedRows={[c]}
                            buttons={[
                              {
                                key: 'delComment',
                                sort: 0,
                                icon: 'DeleteOutlined',
                                text: t('table.button.delete', '删除'),
                                danger: true,
                                onClick: () => onDeleteComment(record.id, c.id),
                              },
                            ]}
                          />
                        ) : null}
                      </Space>
                    </Space>
                    <Typography.Paragraph style={{margin: '6px 0 0'}}>{c.body}</Typography.Paragraph>
                  </div>
                ))}
              </Space>
            )}
          </>
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}
