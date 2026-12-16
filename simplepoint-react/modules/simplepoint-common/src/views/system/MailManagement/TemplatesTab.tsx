import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App, Descriptions, Input, Modal, Space, Tag, Typography} from 'antd';
import {useCallback, useMemo, useRef, useState} from 'react';
import {
  buildTemplateSchema,
  defaultTemplateFormValues,
  defaultTemplateVariablesJson,
  mailScopeColor,
  parseJsonObject,
  toTemplateFormValues,
  toTemplateUpsertPayload,
  type MailAccountOption,
  type MailPreviewResponse,
  type MailScopeType,
  type MailTemplatePreviewRequest,
  type MailTemplateView,
  type TemplateFormValues,
} from './model';

type TemplatesTabProps = {
  active: boolean;
  templatesBaseUrl: string;
  accountOptions: readonly MailAccountOption[];
  onTemplatesChanged: () => void;
};

const TEMPLATE_UI_SCHEMA = {
  description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  preferredAccountCode: {'ui:widget': 'SelectWidget'},
  contentType: {'ui:widget': 'SelectWidget'},
  htmlBodyTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 5}},
  textBodyTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
  enabled: {'ui:widget': 'Switch'},
};

export default function TemplatesTab({
  active,
  templatesBaseUrl,
  accountOptions,
  onTemplatesChanged,
}: TemplatesTabProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  const [keyword, setKeyword] = useState('');
  const [searchInput, setSearchInput] = useState('');

  const templatesQuery = useData(
    [templatesBaseUrl, 'list', keyword],
    ({signal}) =>
      get<MailTemplateView[]>(
        templatesBaseUrl,
        keyword ? {keyword} : undefined,
        {signal},
      ),
    {enabled: active, retry: false},
  );

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MailTemplateView | null>(null);
  const [formData, setFormData] = useState<TemplateFormValues>(defaultTemplateFormValues);
  const [saving, setSaving] = useState(false);
  const formRef = useRef<SFormHandle>(null);

  const [previewTarget, setPreviewTarget] = useState<MailTemplateView | null>(null);
  const [previewVarsText, setPreviewVarsText] = useState('{}');
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [previewResult, setPreviewResult] = useState<MailPreviewResponse | null>(null);

  const [deleting, setDeleting] = useState<MailTemplateView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);

  const scopeLabel = useCallback(
    (scope: MailScopeType) => {
      switch (scope) {
        case 'SYSTEM':
          return t('mail.scope.SYSTEM', '系统级');
        case 'PLATFORM':
          return t('mail.scope.PLATFORM', '平台级');
        case 'TENANT':
          return t('mail.scope.TENANT', '租户级');
      }
    },
    [t],
  );

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultTemplateFormValues());
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: MailTemplateView) => {
    setEditing(row);
    setFormData(toTemplateFormValues(row));
    setEditorOpen(true);
  }, []);

  const closeEditor = useCallback(() => {
    if (saving) return;
    setEditorOpen(false);
    setEditing(null);
  }, [saving]);

  const handleSave = useCallback(
    async (values: TemplateFormValues) => {
      if (saving) return;
      setSaving(true);
      try {
        const payload = toTemplateUpsertPayload(values);
        if (editing) {
          await put<MailTemplateView>(`${templatesBaseUrl}/${encodeURIComponent(editing.id)}`, payload);
        } else {
          await post<MailTemplateView>(templatesBaseUrl, payload);
        }
        message.success(t('mail.template.saved', '邮件模板已保存'));
        setEditorOpen(false);
        setEditing(null);
        void templatesQuery.refetch();
        onTemplatesChanged();
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      } finally {
        setSaving(false);
      }
    },
    [editing, message, onTemplatesChanged, saving, t, templatesBaseUrl, templatesQuery],
  );

  const runPreview = useCallback(
    async (target: MailTemplateView, rawVars: string) => {
      const parsed = parseJsonObject(rawVars);
      if (!parsed.ok) {
        setPreviewError(t('form.jsonInvalid', 'JSON格式不正确'));
        return;
      }
      setPreviewLoading(true);
      setPreviewError(null);
      try {
        const payload: MailTemplatePreviewRequest = {
          templateId: target.id,
          templateCode: target.code,
          variables: parsed.value,
        };
        const response = await post<MailPreviewResponse>(`${templatesBaseUrl}/preview`, payload);
        setPreviewResult(response);
      } catch (reason) {
        setPreviewError(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      } finally {
        setPreviewLoading(false);
      }
    },
    [t, templatesBaseUrl],
  );

  const openPreview = useCallback(
    (row: MailTemplateView) => {
      const initialVars = defaultTemplateVariablesJson(row);
      setPreviewTarget(row);
      setPreviewVarsText(initialVars);
      setPreviewError(null);
      setPreviewResult(null);
      void runPreview(row, initialVars);
    },
    [runPreview],
  );

  const handleDelete = useCallback(async () => {
    if (!deleting || deletingBusy) return;
    setDeletingBusy(true);
    try {
      await request<void>(`${templatesBaseUrl}/${encodeURIComponent(deleting.id)}`, {method: 'DELETE'});
      message.success(t('mail.template.deleted', '邮件模板已删除'));
      setDeleting(null);
      void templatesQuery.refetch();
      onTemplatesChanged();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
    } finally {
      setDeletingBusy(false);
    }
  }, [deleting, deletingBusy, message, onTemplatesChanged, t, templatesBaseUrl, templatesQuery]);

  const templateSchema = useMemo(
    () =>
      buildTemplateSchema({
        accountOptions,
        labels: {
          code: t('mail.accounts.code', '账号编码'),
          name: t('mail.accounts.name', '账号名称'),
          category: t('mail.field.category', '模板分类'),
          description: t('mail.accounts.description', '账号说明'),
          preferredAccount: t('mail.field.preferredAccount', '默认发信账号编码'),
          accountAuto: t('mail.field.accountAuto', '自动（模板优先或默认账号）'),
          contentType: t('mail.field.contentType', '正文格式'),
          contentTypeHtml: t('mail.contentType.HTML', 'HTML 富文本'),
          contentTypeText: t('mail.contentType.TEXT', '纯文本'),
          contentTypeMultipart: t('mail.contentType.MULTIPART', 'HTML + 纯文本双格式'),
          subject: t('mail.field.subject', '邮件主题'),
          htmlBody: t('mail.field.htmlBody', 'HTML 正文'),
          textBody: t('mail.field.textBody', '纯文本正文'),
          enabled: t('mail.accounts.enabled', '启用状态'),
        },
      }),
    [accountOptions, t],
  );

  const columns = useMemo<ColumnsType<MailTemplateView>>(
    () => [
      {
        title: t('mail.field.templateCode', '引用邮件模板'),
        dataIndex: 'code',
        key: 'code',
        width: 210,
        render: (code: string) => <Typography.Text code>{code}</Typography.Text>,
      },
      {
        title: t('mail.accounts.name', '账号名称'),
        dataIndex: 'name',
        key: 'name',
        width: 200,
        render: (name: string, row: MailTemplateView) => (
          <div>
            <Typography.Text strong>{name}</Typography.Text>
            {row.description ? (
              <div>
                <Typography.Text type="secondary" ellipsis={{tooltip: row.description}} style={{maxWidth: 180}}>
                  {row.description}
                </Typography.Text>
              </div>
            ) : null}
          </div>
        ),
      },
      {
        title: t('mail.field.category', '模板分类'),
        dataIndex: 'category',
        key: 'category',
        width: 120,
        render: (category?: string | null) => <Tag>{category || 'CUSTOM'}</Tag>,
      },
      {
        title: t('mail.field.scope', '归属作用域'),
        dataIndex: 'scopeType',
        key: 'scopeType',
        width: 110,
        render: (scope: MailScopeType) => <Tag color={mailScopeColor(scope)}>{scopeLabel(scope)}</Tag>,
      },
      {
        title: t('mail.field.builtIn', '内置模板'),
        dataIndex: 'builtIn',
        key: 'builtIn',
        width: 110,
        render: (builtIn: boolean) => (
          <Tag color={builtIn ? 'purple' : 'blue'}>
            {builtIn ? t('mail.field.builtIn', '内置模板') : t('mail.field.custom', '自定义模板')}
          </Tag>
        ),
      },
      {
        title: t('mail.field.preferredAccount', '默认发信账号编码'),
        dataIndex: 'preferredAccountCode',
        key: 'preferredAccountCode',
        width: 160,
        render: (value?: string | null) => value || <Typography.Text type="secondary">—</Typography.Text>,
      },
      {
        title: t('mail.accounts.enabled', '启用状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 100,
        render: (enabled: boolean) => (
          <StatusTag
            label={enabled ? t('common.enabled', '启用') : t('common.disabled', '停用')}
            tone={enabled ? 'success' : 'neutral'}
          />
        ),
      },
      {
        title: t('mail.field.createdAt', '创建时间'),
        dataIndex: 'updatedAt',
        key: 'updatedAt',
        width: 170,
        render: (value?: string | null) => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 260,
        fixed: 'right',
        render: (_value: unknown, row: MailTemplateView) => (
          <TableActions<MailTemplateView>
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonVisible={button => {
              if (button.key === 'edit') return row.editable;
              return true;
            }}
            isButtonDisabled={button => {
              if (button.key === 'delete') return !row.deletable;
              return false;
            }}
            buttons={[
              {
                key: 'preview',
                sort: 1,
                icon: 'EyeOutlined',
                text: t('mail.action.previewTemplate', '预览模板'),
              },
              {
                key: 'edit',
                sort: 2,
                icon: 'EditOutlined',
                text: t('mail.action.editTemplate', '编辑模板'),
              },
              {
                key: 'delete',
                sort: 3,
                icon: 'DeleteOutlined',
                text: t('common.delete', '删除'),
                danger: true,
              },
            ]}
            onButtonEvents={{
              preview: () => openPreview(row),
              edit: () => openEdit(row),
              delete: () => setDeleting(row),
            }}
          />
        ),
      },
    ],
    [locale, openEdit, openPreview, scopeLabel, t],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
        <Input.Search
          allowClear
          value={searchInput}
          placeholder={t('mail.template.searchPlaceholder', '搜索模板编码、名称或分类')}
          style={{width: 320}}
          onChange={event => {
            const next = event.target.value;
            setSearchInput(next);
            if (!next) setKeyword('');
          }}
          onSearch={value => setKeyword(value.trim())}
        />
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'newTemplate',
              sort: 1,
              type: 'primary',
              icon: 'PlusOutlined',
              text: t('mail.action.newTemplate', '新建模板'),
              onClick: openCreate,
            },
            {
              key: 'refresh',
              sort: 2,
              icon: 'ReloadOutlined',
              text: t('common.refresh', '刷新'),
              loading: templatesQuery.isFetching,
              onClick: () => {
                void templatesQuery.refetch();
              },
            },
          ]}
        />
      </Space>

      {templatesQuery.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(templatesQuery.error, t('table.loadFail', '加载失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<MailTemplateView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="mail.templates"
          columns={columns}
          dataSource={templatesQuery.data ?? []}
          loading={templatesQuery.isFetching}
          scroll={{x: 1380}}
        />
      </div>

      <Modal
        open={editorOpen}
        title={
          editing
            ? t('mail.action.editTemplate', '编辑模板')
            : t('mail.action.newTemplate', '新建模板')
        }
        width={720}
        destroyOnHidden
        mask={{closable: false}}
        closable={!saving}
        keyboard={!saving}
        onCancel={closeEditor}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('cancel', '取消'), disabled: saving, onClick: closeEditor},
              {
                key: 'save',
                sort: 2,
                type: 'primary',
                icon: 'SaveOutlined',
                text: t('ok', '确定'),
                loading: saving,
                onClick: () => {
                  formRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {editorOpen ? (
          <SForm
            key={editing?.id ?? 'new-mail-template'}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['mail', 'common']}
            schema={templateSchema}
            uiSchema={TEMPLATE_UI_SCHEMA}
            formData={formData}
            disabled={saving}
            onChange={event => {
              setFormData((event.formData ?? defaultTemplateFormValues()) as TemplateFormValues);
            }}
            onSubmit={event => {
              void handleSave(event.formData as TemplateFormValues);
            }}
          />
        ) : null}
      </Modal>

      <Modal
        open={Boolean(previewTarget)}
        title={
          previewTarget
            ? `${t('mail.action.previewTemplate', '预览模板')} · ${previewTarget.name} (${previewTarget.code})`
            : t('mail.action.previewTemplate', '预览模板')
        }
        width={780}
        destroyOnHidden
        onCancel={() => {
          setPreviewTarget(null);
          setPreviewResult(null);
          setPreviewError(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 1,
                text: t('close', '关闭'),
                onClick: () => {
                  setPreviewTarget(null);
                  setPreviewResult(null);
                  setPreviewError(null);
                },
              },
              {
                key: 'runPreview',
                sort: 2,
                type: 'primary',
                icon: 'EyeOutlined',
                text: t('mail.action.preview', '预览内容'),
                loading: previewLoading,
                onClick: () => {
                  if (previewTarget) {
                    void runPreview(previewTarget, previewVarsText);
                  }
                },
              },
            ]}
          />
        }
      >
        {previewTarget ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <div>
              <Typography.Text strong style={{display: 'block', marginBottom: 4}}>
                {t('mail.field.templateVariables', '模板变量（JSON）')}
              </Typography.Text>
              <Input.TextArea
                rows={3}
                value={previewVarsText}
                onChange={event => setPreviewVarsText(event.target.value)}
                aria-label={t('mail.field.templateVariables', '模板变量（JSON）')}
              />
            </div>

            {previewError ? <Alert type="error" showIcon title={previewError} /> : null}

            {previewResult ? (
              <Space orientation="vertical" size={10} style={{width: '100%'}}>
                <Descriptions size="small" column={2} bordered>
                  <Descriptions.Item label={t('mail.field.subject', '邮件主题')} span={2}>
                    {previewResult.subject || '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('mail.accounts.fromAddress', '发件人邮箱')}>
                    {previewResult.resolvedFromAddress || '—'}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('mail.accounts.code', '账号编码')}>
                    {previewResult.resolvedAccountCode || '—'}
                  </Descriptions.Item>
                </Descriptions>

                {previewResult.unresolvedVariables.length > 0 ? (
                  <Alert
                    type="warning"
                    showIcon
                    title={t('mail.compose.unresolvedVars', '以下模板变量尚未提供值：{vars}', {
                      vars: previewResult.unresolvedVariables.join(', '),
                    })}
                  />
                ) : null}

                {previewResult.htmlBody ? (
                  <iframe
                    sandbox=""
                    title={t('mail.detail.htmlPreview', 'HTML 正文预览')}
                    srcDoc={previewResult.htmlBody}
                    style={{
                      width: '100%',
                      height: 260,
                      border: '1px solid #d9d9d9',
                      borderRadius: 6,
                      background: '#ffffff',
                    }}
                  />
                ) : null}

                {previewResult.textBody ? (
                  <Typography.Paragraph
                    style={{
                      whiteSpace: 'pre-wrap',
                      marginBottom: 0,
                      padding: 10,
                      borderRadius: 6,
                      border: '1px solid #f0f0f0',
                    }}
                  >
                    {previewResult.textBody}
                  </Typography.Paragraph>
                ) : null}
              </Space>
            ) : null}
          </Space>
        ) : null}
      </Modal>

      <Modal
        open={Boolean(deleting)}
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
                text: t('common.delete', '删除'),
                loading: deletingBusy,
                onClick: () => {
                  void handleDelete();
                },
              },
            ]}
          />
        }
      >
        {deleting ? (
          <Typography.Paragraph style={{marginBottom: 0}}>
            {t('mail.template.confirmDelete', '确认删除邮件模板“{name}”({code}) 吗？', {
              name: deleting.name,
              code: deleting.code,
            })}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}
