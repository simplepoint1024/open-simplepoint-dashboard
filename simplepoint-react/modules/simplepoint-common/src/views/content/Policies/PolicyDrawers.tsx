import type {RJSFSchema} from '@rjsf/utils';
import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Descriptions, Divider, Input, Space, Spin, Tag, Timeline, Typography} from 'antd';
import {useMemo, useRef, useState} from 'react';
import type {ContentCapabilitiesView, PolicyRevisionView, PolicyView} from '@/api/content';
import {
  AUDIENCE_OPTIONS,
  POLICY_CATEGORIES,
  audienceLabel,
  isSubmittableStatus,
  knowledgeSyncMeta,
  openGlobalAiCopilot,
  policyCategoryLabel,
  policyStatusMeta,
} from '../contentLabels';

export interface PolicyFormValues {
  documentNumber: string;
  title: string;
  category: string;
  issuingDepartmentName: string;
  versionLabel: string;
  effectiveDate?: string;
  reviewDate?: string;
  audienceType: string;
  requireAck: boolean;
  aiKnowledgeSyncEnabled: boolean;
  summary: string;
  changeNotes: string;
  contentMarkdown: string;
  workflowDefinitionKey: string;
}

export function defaultPolicyForm(): PolicyFormValues {
  return {
    documentNumber: '',
    title: '',
    category: 'HR',
    issuingDepartmentName: '',
    versionLabel: 'v1.0',
    effectiveDate: undefined,
    reviewDate: undefined,
    audienceType: 'ALL',
    requireAck: false,
    aiKnowledgeSyncEnabled: true,
    summary: '',
    changeNotes: '',
    contentMarkdown: '',
    workflowDefinitionKey: '',
  };
}

export function toPolicyForm(row: PolicyView): PolicyFormValues {
  return {
    documentNumber: row.documentNumber ?? '',
    title: row.title ?? '',
    category: row.category ?? 'HR',
    issuingDepartmentName: row.issuingDepartmentName ?? '',
    versionLabel: row.versionLabel ?? 'v1.0',
    effectiveDate: row.effectiveDate ?? undefined,
    reviewDate: row.reviewDate ?? undefined,
    audienceType: row.audienceType ?? 'ALL',
    requireAck: Boolean(row.requireAck),
    aiKnowledgeSyncEnabled: row.aiKnowledgeSyncEnabled !== false,
    summary: row.summary ?? '',
    changeNotes: row.changeNotes ?? '',
    contentMarkdown: row.contentMarkdown ?? '',
    workflowDefinitionKey: row.workflowDefinitionKey ?? '',
  };
}

const POLICY_UI_SCHEMA = {
  requireAck: {'ui:widget': 'Switch'},
  aiKnowledgeSyncEnabled: {'ui:widget': 'Switch'},
  summary: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  changeNotes: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  contentMarkdown: {
    'ui:widget': 'MarkdownEditor',
    'ui:options': {minHeight: 380, maxHeight: 560, defaultMode: 'split'},
  },
  workflowDefinitionKey: {'ui:placeholder': '例如：policy-approval'},
};

export function buildPolicyRowButtons({
  row,
  caps,
  busy,
  t,
  onRead,
  onEdit,
  onSubmitApproval,
  onPublish,
  onRevise,
  onRevisions,
  onRemindUnread,
  onSyncKnowledge,
  onRepeal,
  onDelete,
}: {
  row: PolicyView;
  caps: ContentCapabilitiesView | null;
  busy: boolean;
  t: (key: string, fallback?: string) => string;
  onRead: (row: PolicyView) => void;
  onEdit: (row: PolicyView) => void;
  onSubmitApproval: (row: PolicyView) => void;
  onPublish: (row: PolicyView) => void;
  onRevise: (row: PolicyView) => void;
  onRevisions: (row: PolicyView) => void;
  onRemindUnread: (row: PolicyView) => void;
  onSyncKnowledge: (row: PolicyView) => void;
  onRepeal: (row: PolicyView) => void;
  onDelete: (row: PolicyView) => void;
}): TableButtonProps[] {
  const submittable = isSubmittableStatus(row.status);
  const hasWorkflow = Boolean(row.workflowDefinitionKey?.trim());

  return [
    {key: 'read', sort: 0, icon: 'EyeOutlined', text: t('content.button.read', '阅读'), onClick: () => onRead(row)},
    ...(caps?.canEdit && row.status !== 'SUPERSEDED' && row.status !== 'REPEALED'
      ? [{key: 'edit', sort: 1, icon: 'EditOutlined', text: t('table.button.edit', '编辑'), onClick: () => onEdit(row)}]
      : []),
    ...(submittable && (caps?.canPublish || caps?.canEdit)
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
    ...(caps?.canPublish && submittable && !hasWorkflow
      ? [
          {
            key: 'publish',
            sort: 3,
            icon: 'CheckCircleOutlined',
            text: t('content.button.publish', '生效'),
            disabled: busy,
            onClick: () => onPublish(row),
          },
        ]
      : []),
    ...(caps?.canEdit && row.status === 'EFFECTIVE'
      ? [
          {
            key: 'revise',
            sort: 4,
            icon: 'BranchesOutlined',
            text: t('content.button.revise', '修订'),
            onClick: () => onRevise(row),
          },
        ]
      : []),
    {
      key: 'revisions',
      sort: 5,
      icon: 'HistoryOutlined',
      text: t('content.button.revisions', '版本'),
      onClick: () => onRevisions(row),
    },
    ...(caps?.canManage && row.status === 'EFFECTIVE' && row.requireAck
      ? [
          {
            key: 'remindUnread',
            sort: 6,
            icon: 'BellOutlined',
            text: t('content.button.remind', '未签收催办'),
            disabled: busy,
            onClick: () => onRemindUnread(row),
          },
        ]
      : []),
    ...(caps?.canManage && row.status === 'EFFECTIVE'
      ? [
          {
            key: 'syncKnowledge',
            sort: 7,
            icon: 'RobotOutlined',
            text: t('content.button.syncKnowledge', '入库'),
            onClick: () => onSyncKnowledge(row),
          },
          {
            key: 'repeal',
            sort: 8,
            icon: 'StopOutlined',
            text: t('content.button.repeal', '废止'),
            onClick: () => onRepeal(row),
          },
        ]
      : []),
    ...(caps?.canDelete
      ? [
          {
            key: 'delete',
            sort: 9,
            icon: 'DeleteOutlined',
            text: t('table.button.delete', '删除'),
            danger: true,
            onClick: () => onDelete(row),
          },
        ]
      : []),
  ];
}

export function PolicyEditorDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: PolicyView | null;
  formData: PolicyFormValues;
  saving: boolean;
  onChange: (next: PolicyFormValues) => void;
  onSubmit: (values: PolicyFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['title', 'category', 'contentMarkdown'],
      properties: {
        documentNumber: {type: 'string', title: t('content.field.documentNumber', '制度编号'), maxLength: 80},
        title: {type: 'string', title: t('content.field.title', '制度名称'), maxLength: 240},
        category: {
          type: 'string',
          title: t('content.field.category', '制度分类'),
          oneOf: POLICY_CATEGORIES.map((c) => ({const: c, title: policyCategoryLabel(c, t)})),
        },
        issuingDepartmentName: {
          type: 'string',
          title: t('content.field.issuingDepartmentName', '发布部门'),
          maxLength: 160,
        },
        versionLabel: {type: 'string', title: t('content.field.versionLabel', '版本号'), maxLength: 32},
        effectiveDate: {type: 'string', format: 'date', title: t('content.field.effectiveDate', '生效日期')},
        reviewDate: {type: 'string', format: 'date', title: t('content.field.reviewDate', '复审日期')},
        audienceType: {
          type: 'string',
          title: t('content.field.audienceType', '受众范围'),
          oneOf: AUDIENCE_OPTIONS.map((a) => ({const: a, title: audienceLabel(a, t)})),
        },
        requireAck: {type: 'boolean', title: t('content.field.requireAck', '要求员工签收')},
        aiKnowledgeSyncEnabled: {
          type: 'boolean',
          title: t('content.field.aiKnowledgeSyncEnabled', '生效自动同步至 AI 知识库'),
        },
        summary: {type: 'string', title: t('content.field.summary', '制度摘要'), maxLength: 500},
        changeNotes: {type: 'string', title: t('content.field.changeNotes', '修订说明'), maxLength: 1000},
        contentMarkdown: {type: 'string', title: t('content.field.contentMarkdown', '制度正文 (Markdown)')},
        workflowDefinitionKey: {
          type: 'string',
          title: t('content.field.workflowDefinitionKey', '关联审批流 Key（可选）'),
          maxLength: 128,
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
        editing ? t('content.policies.editTitle', '编辑规章制度') : t('content.policies.createTitle', '新建规章制度')
      }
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
          key={editing?.id ?? 'new-policy'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['content', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={POLICY_UI_SCHEMA}
          formData={formData}
          onChange={(event) => onChange((event.formData ?? formData) as PolicyFormValues)}
          onSubmit={(event) => onSubmit(event.formData as PolicyFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}

export function PolicyDetailDrawer({
  open,
  record,
  acking,
  onAck,
  onClose,
}: {
  open: boolean;
  record: PolicyView | null;
  acking: boolean;
  onAck: (id: string, remark: string) => void;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const [remark, setRemark] = useState('');

  if (!record) return null;
  const st = policyStatusMeta(record.status, t);
  const kb = knowledgeSyncMeta(record.aiKnowledgeSyncStatus, t);
  const canAck = record.status === 'EFFECTIVE' && !record.currentUserAcknowledged;

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={`${record.title} (${record.versionLabel})`}
      defaultWidth={780}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose},
            {
              key: 'askAi',
              sort: 1,
              icon: 'RobotOutlined',
              text: t('content.button.askAi', '向 AI 提问该制度'),
              onClick: () =>
                openGlobalAiCopilot(
                  `请帮我解读《${record.title}》（编号 ${record.documentNumber}，版本 ${record.versionLabel}）的核心条款与执行注意事项。`,
                  record.title,
                ),
            },
            ...(canAck
              ? [
                  {
                    key: 'ack',
                    sort: 2,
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
          <Tag>{record.documentNumber}</Tag>
          <Tag color="purple">{record.versionLabel}</Tag>
          <Tag color="blue">{policyCategoryLabel(record.category, t)}</Tag>
          <StatusTag label={st.label} tone={st.tone} />
          <StatusTag label={`AI: ${kb.label}`} tone={kb.tone} />
        </Space>
        <Descriptions size="small" column={2} bordered>
          <Descriptions.Item label={t('content.field.issuingDepartmentName', '发布部门')}>
            {record.issuingDepartmentName || '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.effectiveDate', '生效日期')}>
            {record.effectiveDate || '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.publishedByName', '发布人')}>
            {record.publishedByName || record.createdByName || '—'}
          </Descriptions.Item>
          <Descriptions.Item label={t('content.field.publishAt', '发布时间')}>
            {record.publishedAt ? formatDateTime(record.publishedAt, locale) : '—'}
          </Descriptions.Item>
          {record.workflowDefinitionKey ? (
            <Descriptions.Item label={t('content.field.workflowDefinitionKey', '关联审批流')}>
              <Tag color="geekblue">{record.workflowDefinitionKey}</Tag>
            </Descriptions.Item>
          ) : null}
          {record.requireAck ? (
            <Descriptions.Item label={t('content.field.requireAck', '员工签收')}>
              <StatusTag
                label={
                  record.currentUserAcknowledged
                    ? t('content.portal.acked', '已签收')
                    : t('content.portal.pendingAck', '待签收')
                }
                tone={record.currentUserAcknowledged ? 'success' : 'warning'}
              />
            </Descriptions.Item>
          ) : null}
        </Descriptions>
        {record.changeNotes ? (
          <Typography.Text type="secondary">
            {t('content.field.changeNotes', '修订说明')}: {record.changeNotes}
          </Typography.Text>
        ) : null}
        <Divider style={{margin: '6px 0'}} />
        <SafeMarkdown content={record.contentMarkdown} />
        {canAck ? (
          <>
            <Divider style={{margin: '6px 0'}} />
            <Input
              value={remark}
              onChange={(e) => setRemark(e.target.value)}
              maxLength={300}
              placeholder={t('content.policies.ackRemarkPlaceholder', '可选：填写已学习/合规签收说明')}
            />
          </>
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}

export function PolicyRevisionsDrawer({
  open,
  record,
  revisions,
  loading,
  onClose,
}: {
  open: boolean;
  record: PolicyView | null;
  revisions: PolicyRevisionView[];
  loading: boolean;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const active = revisions.find((r) => r.id === selectedId) ?? revisions[0] ?? null;

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      title={
        record
          ? `${t('content.button.revisions', '版本历史')} · ${record.documentNumber}`
          : t('content.button.revisions', '版本历史')
      }
      defaultWidth={820}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[{key: 'close', sort: 0, text: t('common.close', '关闭'), onClick: onClose}]}
        />
      }
    >
      <Spin spinning={loading}>
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          <Timeline
            items={revisions.map((rev) => {
              const st = policyStatusMeta(rev.status, t);
              return {
                color: rev.status === 'EFFECTIVE' ? 'green' : rev.status === 'REPEALED' ? 'red' : 'gray',
                content: (
                  <Space orientation="vertical" size={2}>
                    <Space size={8} wrap>
                      <Typography.Link strong onClick={() => setSelectedId(rev.id)}>
                        {rev.versionLabel} · {rev.title}
                      </Typography.Link>
                      <StatusTag label={st.label} tone={st.tone} />
                      <Typography.Text type="secondary" style={{fontSize: 12}}>
                        {formatDateTime(rev.createdAt, locale)}
                      </Typography.Text>
                    </Space>
                    {rev.changeNotes ? <Typography.Text type="secondary">{rev.changeNotes}</Typography.Text> : null}
                  </Space>
                ),
              };
            })}
          />
          {active ? (
            <>
              <Divider style={{margin: '4px 0'}} />
              <Typography.Text strong>
                {active.versionLabel} · {active.title}
              </Typography.Text>
              <SafeMarkdown content={active.contentMarkdown} />
            </>
          ) : null}
        </Space>
      </Spin>
    </ResourceDrawer>
  );
}
