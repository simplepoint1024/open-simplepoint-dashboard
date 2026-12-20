import type {RJSFSchema} from '@rjsf/utils';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Descriptions, Divider, Input, Space, Tag, Typography} from 'antd';
import {useMemo, useRef, useState} from 'react';
import type {
  AnnouncementView,
  ContentCapabilitiesView,
  ContentReceiptSummaryView,
  ContentReceiptView,
} from '@/api/content';
import {
  ANNOUNCEMENT_CATEGORIES,
  AUDIENCE_OPTIONS,
  PRIORITY_OPTIONS,
  announcementCategoryLabel,
  audienceLabel,
  isSubmittableStatus,
  priorityMeta,
  publishStatusMeta,
} from '../contentLabels';

export interface AnnouncementFormValues {
  code: string;
  title: string;
  category: string;
  priority: string;
  audienceType: string;
  pinned: boolean;
  popupOnLogin: boolean;
  requireAck: boolean;
  summary: string;
  contentMarkdown: string;
  workflowDefinitionKey: string;
  publishAt?: string;
  expireAt?: string;
}

export function defaultAnnouncementForm(): AnnouncementFormValues {
  return {
    code: '',
    title: '',
    category: 'GENERAL',
    priority: 'NORMAL',
    audienceType: 'ALL',
    pinned: false,
    popupOnLogin: false,
    requireAck: false,
    summary: '',
    contentMarkdown: '',
    workflowDefinitionKey: '',
    publishAt: undefined,
    expireAt: undefined,
  };
}

export function toAnnouncementForm(row: AnnouncementView): AnnouncementFormValues {
  return {
    code: row.code ?? '',
    title: row.title ?? '',
    category: row.category ?? 'GENERAL',
    priority: row.priority ?? 'NORMAL',
    audienceType: row.audienceType ?? 'ALL',
    pinned: Boolean(row.pinned),
    popupOnLogin: Boolean(row.popupOnLogin),
    requireAck: Boolean(row.requireAck),
    summary: row.summary ?? '',
    contentMarkdown: row.contentMarkdown ?? '',
    workflowDefinitionKey: row.workflowDefinitionKey ?? '',
    publishAt: row.publishAt ?? undefined,
    expireAt: row.expireAt ?? undefined,
  };
}

const ANNOUNCEMENT_UI_SCHEMA = {
  pinned: {'ui:widget': 'Switch'},
  popupOnLogin: {'ui:widget': 'Switch'},
  requireAck: {'ui:widget': 'Switch'},
  summary: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  contentMarkdown: {
    'ui:widget': 'MarkdownEditor',
    'ui:options': {minHeight: 360, maxHeight: 540, defaultMode: 'split'},
  },
};

export function buildAnnouncementRowButtons({
  row,
  caps,
  busy,
  t,
  onRead,
  onEdit,
  onSubmitApproval,
  onPublish,
  onRemind,
  onReceipts,
  onArchive,
  onDelete,
}: {
  row: AnnouncementView;
  caps: ContentCapabilitiesView | null;
  busy: boolean;
  t: (key: string, fallback?: string) => string;
  onRead: (row: AnnouncementView) => void;
  onEdit: (row: AnnouncementView) => void;
  onSubmitApproval: (row: AnnouncementView) => void;
  onPublish: (row: AnnouncementView) => void;
  onRemind: (id: string) => void;
  onReceipts: (row: AnnouncementView) => void;
  onArchive: (row: AnnouncementView) => void;
  onDelete: (row: AnnouncementView) => void;
}): TableButtonProps[] {
  const submittable = isSubmittableStatus(row.status);
  const canSubmitApproval = submittable && Boolean(caps?.canPublish || caps?.canEdit);
  const canDirectPublish = Boolean(
    caps?.canPublish &&
      row.status !== 'PUBLISHED' &&
      row.status !== 'IN_APPROVAL' &&
      !row.workflowDefinitionKey?.trim(),
  );
  const canRemind = Boolean(caps?.canManage && row.status === 'PUBLISHED' && row.requireAck);

  return [
    {key: 'read', sort: 0, icon: 'EyeOutlined', text: t('content.button.read', '阅读'), onClick: () => onRead(row)},
    ...(caps?.canEdit
      ? [{key: 'edit', sort: 1, icon: 'EditOutlined', text: t('table.button.edit', '编辑'), onClick: () => onEdit(row)}]
      : []),
    ...(canSubmitApproval
      ? [
          {
            key: 'submitApproval',
            sort: 2,
            icon: 'AuditOutlined',
            text: t('content.button.submitApproval', '提交审批'),
            disabled: busy,
            onClick: () => onSubmitApproval(row),
          },
        ]
      : []),
    ...(canDirectPublish
      ? [
          {
            key: 'publish',
            sort: 3,
            icon: 'SendOutlined',
            text: t('content.button.publish', '发布'),
            disabled: busy,
            onClick: () => onPublish(row),
          },
        ]
      : []),
    ...(canRemind
      ? [
          {
            key: 'remindUnread',
            sort: 4,
            icon: 'BellOutlined',
            text: t('content.button.remind', '未签收催办'),
            disabled: busy,
            onClick: () => onRemind(row.id),
          },
        ]
      : []),
    ...(caps?.canManage && row.status === 'PUBLISHED'
      ? [
          {
            key: 'receipts',
            sort: 5,
            icon: 'CheckSquareOutlined',
            text: t('content.button.receipts', '签收'),
            onClick: () => onReceipts(row),
          },
          {
            key: 'archive',
            sort: 6,
            icon: 'InboxOutlined',
            text: t('content.button.archive', '归档'),
            onClick: () => onArchive(row),
          },
        ]
      : []),
    ...(caps?.canDelete
      ? [
          {
            key: 'delete',
            sort: 7,
            icon: 'DeleteOutlined',
            text: t('table.button.delete', '删除'),
            danger: true,
            onClick: () => onDelete(row),
          },
        ]
      : []),
  ];
}

export function AnnouncementEditorDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: AnnouncementView | null;
  formData: AnnouncementFormValues;
  saving: boolean;
  onChange: (next: AnnouncementFormValues) => void;
  onSubmit: (values: AnnouncementFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['title', 'category', 'priority', 'contentMarkdown'],
      properties: {
        code: {type: 'string', title: t('content.field.code', '公告编号'), maxLength: 64},
        title: {type: 'string', title: t('content.field.title', '公告标题'), maxLength: 240},
        category: {
          type: 'string',
          title: t('content.field.category', '公告分类'),
          oneOf: ANNOUNCEMENT_CATEGORIES.map((c) => ({const: c, title: announcementCategoryLabel(c, t)})),
        },
        priority: {
          type: 'string',
          title: t('content.field.priority', '重要程度'),
          oneOf: PRIORITY_OPTIONS.map((p) => ({const: p, title: priorityMeta(p, t).label})),
        },
        audienceType: {
          type: 'string',
          title: t('content.field.audienceType', '受众范围'),
          oneOf: AUDIENCE_OPTIONS.map((a) => ({const: a, title: audienceLabel(a, t)})),
        },
        pinned: {type: 'boolean', title: t('content.field.pinned', '首页置顶')},
        popupOnLogin: {type: 'boolean', title: t('content.field.popupOnLogin', '登录强提醒')},
        requireAck: {type: 'boolean', title: t('content.field.requireAck', '要求员工必读签收')},
        summary: {type: 'string', title: t('content.field.summary', '摘要'), maxLength: 500},
        contentMarkdown: {type: 'string', title: t('content.field.contentMarkdown', '正文内容 (Markdown)')},
        workflowDefinitionKey: {
          type: 'string',
          title: t('content.field.workflowDefinitionKey', '关联审批流 Key（可选）'),
          maxLength: 128,
        },
        publishAt: {
          type: 'string',
          format: 'date-time',
          title: t('content.field.publishAt', '计划发布时间（可选，未来时间将定时发布）'),
        },
        expireAt: {
          type: 'string',
          format: 'date-time',
          title: t('content.field.expireAt', '到期自动下线时间（可选）'),
        },
      },
    }),
    [t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={
        editing
          ? t('content.announcements.editTitle', '编辑通知公告')
          : t('content.announcements.createTitle', '新建通知公告')
      }
      defaultWidth={980}
      locked={saving}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('common.cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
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
          key={editing?.id ?? 'new-announcement'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['content', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={ANNOUNCEMENT_UI_SCHEMA}
          formData={formData}
          onChange={(event) => onChange((event.formData ?? formData) as AnnouncementFormValues)}
          onSubmit={(event) => onSubmit(event.formData as AnnouncementFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}

export function AnnouncementDetailDrawer({
  open,
  record,
  acking,
  onAck,
  onClose,
}: {
  open: boolean;
  record: AnnouncementView | null;
  acking: boolean;
  onAck: (id: string, remark: string) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const [remark, setRemark] = useState('');

  if (!record) return null;
  const st = publishStatusMeta(record.status, t);
  const pri = priorityMeta(record.priority, t);
  const canAck = record.status === 'PUBLISHED' && !record.currentUserAcknowledged;

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={record.title}
      defaultWidth={760}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose},
            ...(canAck
              ? [
                  {
                    key: 'ack',
                    sort: 1,
                    type: 'primary' as const,
                    icon: 'CheckCircleOutlined',
                    text: t('content.button.acknowledge', '确认签收'),
                    loading: acking,
                    onClick: () => onAck(record.id, remark),
                  },
                ]
              : []),
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        <Space wrap size={8}>
          <Tag>{record.code}</Tag>
          <Tag color="blue">{announcementCategoryLabel(record.category, t)}</Tag>
          <StatusTag label={pri.label} tone={pri.tone} />
          <StatusTag label={st.label} tone={st.tone} />
          {record.pinned ? <Tag color="gold">{t('content.field.pinned', '置顶')}</Tag> : null}
          {record.requireAck ? (
            <StatusTag
              label={
                record.currentUserAcknowledged
                  ? t('content.portal.acked', '已签收')
                  : t('content.portal.pendingAck', '待签收')
              }
              tone={record.currentUserAcknowledged ? 'success' : 'warning'}
            />
          ) : null}
        </Space>
        <Descriptions size="small" column={2} bordered>
          <Descriptions.Item label={t('content.field.publishedByName', '发布人')}>
            {record.publishedByName || record.createdByName || '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.publishAt', '发布时间')}>
            {record.publishAt ? formatDateTime(record.publishAt, locale) : '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.audienceType', '受众范围')}>
            {audienceLabel(record.audienceType, t)}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.ackProgress', '阅读/签收进度')}>
            {record.ackProgressLabel}
          </Descriptions.Item>
          {record.expireAt ? (
            <Descriptions.Item label={t('content.field.expireAt', '到期下线时间')}>
              {formatDateTime(record.expireAt, locale)}
            </Descriptions.Item>
          ) : null}
          {record.workflowDefinitionKey ? (
            <Descriptions.Item label={t('content.field.workflowDefinitionKey', '关联审批流')}>
              <Tag color="geekblue">{record.workflowDefinitionKey}</Tag>
            </Descriptions.Item>
          ) : null}
        </Descriptions>
        {record.summary ? <Typography.Paragraph type="secondary">{record.summary}</Typography.Paragraph> : null}
        <Divider style={{margin: '6px 0'}} />
        <SafeMarkdown content={record.contentMarkdown} />
        {canAck ? (
          <>
            <Divider style={{margin: '6px 0'}} />
            <Input
              value={remark}
              onChange={(e) => setRemark(e.target.value)}
              maxLength={300}
              placeholder={t('content.announcements.ackRemarkPlaceholder', '可选：填写签收备注或已阅回执说明')}
            />
          </>
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}

export function AnnouncementReceiptsDrawer({
  open,
  record,
  summary,
  loading,
  reminding,
  onRemind,
  onClose,
}: {
  open: boolean;
  record: AnnouncementView | null;
  summary: ContentReceiptSummaryView | null;
  loading: boolean;
  reminding: boolean;
  onRemind: (id: string) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const columns = useMemo<ColumnsType<ContentReceiptView>>(
    () => [
      {title: t('content.receipts.user', '成员'), dataIndex: 'userName', key: 'userName', width: 140},
      {
        title: t('content.receipts.department', '部门'),
        dataIndex: 'departmentName',
        key: 'departmentName',
        width: 150,
        render: (v: string | null | undefined) => v || '—',
      },
      {
        title: t('content.receipts.readAt', '首次阅读'),
        dataIndex: 'readAt',
        key: 'readAt',
        width: 170,
        render: (v: string) => formatDateTime(v, locale),
      },
      {
        title: t('content.receipts.ackStatus', '签收状态'),
        dataIndex: 'acknowledged',
        key: 'acknowledged',
        width: 110,
        render: (acked: boolean) => (
          <StatusTag
            label={acked ? t('content.portal.acked', '已签收') : t('content.portal.pendingAck', '待签收')}
            tone={acked ? 'success' : 'warning'}
          />
        ),
      },
      {
        title: t('content.receipts.remark', '签收备注'),
        dataIndex: 'ackRemark',
        key: 'ackRemark',
        render: (v: string | null | undefined) => v || '—',
      },
    ],
    [locale, t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={
        record
          ? `${t('content.button.receipts', '签收统计')} · ${record.title}`
          : t('content.button.receipts', '签收统计')
      }
      defaultWidth={780}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose},
            ...(record?.requireAck && record.status === 'PUBLISHED'
              ? [
                  {
                    key: 'remind',
                    sort: 1,
                    type: 'primary' as const,
                    icon: 'BellOutlined',
                    text: t('content.button.remind', '催办未签收'),
                    loading: reminding,
                    onClick: () => onRemind(record.id),
                  },
                ]
              : []),
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        {summary ? (
          <Descriptions size="small" column={4} bordered>
            <Descriptions.Item label={t('content.receipts.target', '受众人数')}>
              {summary.targetUserCount}
            </Descriptions.Item>
            <Descriptions.Item label={t('content.receipts.read', '已阅人数')}>{summary.readCount}</Descriptions.Item>
            <Descriptions.Item label={t('content.receipts.acked', '已签收')}>{summary.ackCount}</Descriptions.Item>
            <Descriptions.Item label={t('content.receipts.unacked', '未签收')}>
              {summary.unackedCount}
            </Descriptions.Item>
          </Descriptions>
        ) : null}
        <div style={{height: 420}}>
          <DataTable<ContentReceiptView>
            rowKey="id"
            loading={loading}
            columns={columns}
            dataSource={summary?.items ?? []}
            defaultOrder="provided"
            selectable={false}
            query={{
              mode: 'local',
              scope: 'complete',
              fields: {
                userName: {type: 'string', label: t('content.receipts.user', '成员')},
                departmentName: {type: 'string', label: t('content.receipts.department', '部门')},
                readAt: {type: 'date-time', label: t('content.receipts.readAt', '首次阅读')},
                acknowledged: {type: 'boolean', label: t('content.receipts.ackStatus', '签收状态')},
                ackRemark: {type: 'string', label: t('content.receipts.remark', '签收备注')},
              },
            }}
            pagination={{pageSize: 50, showSizeChanger: true}}
            fitContainer
          />
        </div>
      </Space>
    </ResourceDrawer>
  );
}
