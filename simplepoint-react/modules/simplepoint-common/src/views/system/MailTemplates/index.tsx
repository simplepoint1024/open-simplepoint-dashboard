import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Descriptions, Modal, Space, Tag, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useRef, useState} from 'react';
import api from '../../../api';
import {
  buildTemplatePreviewSchema,
  buildTemplateSchema,
  defaultTemplateFormValues,
  defaultTemplateVariablesJson,
  enrichMailTemplateTableSchema,
  type MailAccountOption,
  type MailPreviewResponse,
  type MailScopeType,
  type MailTemplatePreviewRequest,
  type MailTemplateView,
  mailScopeColor,
  parseJsonObject,
  type TemplateFormValues,
  type TemplatePreviewFormValues,
  toTemplateFormValues,
  toTemplateUpsertPayload,
} from './model';

const templatesConfig = api['mail.templates'];
const accountsConfig = api['system.mail-accounts'];
const pageBaseUrl = `${templatesConfig.baseUrl}/page`;

const PREVIEW_UI_SCHEMA = {
  variables: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 3},
    'ui:placeholder': '{"userName": "Alice"}',
  },
};

function MailTemplatesView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const operation = useOperationScope(pageBaseUrl);
  const selected = usePageSelected();

  useEffect(() => {
    void ensure([...templatesConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MailTemplateView | null>(null);
  const [formData, setFormData] = useState<TemplateFormValues>(defaultTemplateFormValues);
  const [saving, setSaving] = useState(false);
  const editorFormRef = useRef<SFormHandle>(null);

  const [previewTarget, setPreviewTarget] = useState<MailTemplateView | null>(null);
  const [previewFormData, setPreviewFormData] = useState<TemplatePreviewFormValues>({variables: '{}'});
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [previewResult, setPreviewResult] = useState<MailPreviewResponse | null>(null);
  const previewFormRef = useRef<SFormHandle>(null);
  const previewAbortRef = useRef<AbortController | undefined>(undefined);

  const [deleting, setDeleting] = useState<MailTemplateView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);

  const accountOptionsQuery = useOwnedData<MailAccountOption[]>(
    [accountsConfig.baseUrl, 'options'],
    async ({signal}) => {
      try {
        const result = await get<MailAccountOption[]>(`${accountsConfig.baseUrl}/options`, undefined, {
          signal,
          notifyOnError: false,
        });
        return Array.isArray(result) ? result : [];
      } catch {
        return [];
      }
    },
    {enabled: editorOpen, retry: false},
  );

  const accountOptions = accountOptionsQuery.data ?? [];

  const hasActiveOverlay = editorOpen || Boolean(previewTarget) || Boolean(deleting);
  const busy = saving || previewLoading || deletingBusy || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  useEffect(() => {
    if (!selected) {
      previewAbortRef.current?.abort();
      previewAbortRef.current = undefined;
    }
  }, [selected]);

  useEffect(() => {
    return () => {
      previewAbortRef.current?.abort();
      previewAbortRef.current = undefined;
    };
  }, []);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [pageBaseUrl, templatesConfig.name]),
    });
  }, [queryClient, queryScope]);

  const closeAllOverlays = useCallback(() => {
    previewAbortRef.current?.abort();
    previewAbortRef.current = undefined;
    setEditorOpen(false);
    setEditing(null);
    setPreviewTarget(null);
    setPreviewResult(null);
    setPreviewError(null);
    setPreviewLoading(false);
    setDeleting(null);
  }, []);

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
    if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
      return;
    }
    setEditing(null);
    setFormData(defaultTemplateFormValues());
    setEditorOpen(true);
  }, [hasActiveOverlay, operation]);

  const openEdit = useCallback(
    (row: MailTemplateView) => {
      if (!row.editable || !operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      setEditing(structuredClone(row));
      setFormData(toTemplateFormValues(row));
      setEditorOpen(true);
    },
    [hasActiveOverlay, operation],
  );

  const closeEditor = useCallback(() => {
    if (saving || !operation.current() || !operation.isSelected()) return;
    setEditorOpen(false);
    setEditing(null);
  }, [operation, saving]);

  const handleSave = useCallback(
    async (values: TemplateFormValues) => {
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = toTemplateUpsertPayload(values);
        if (editing) {
          await put<MailTemplateView>(`${templatesConfig.baseUrl}/${encodeURIComponent(editing.id)}`, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        } else {
          await post<MailTemplateView>(templatesConfig.baseUrl, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('mail.template.saved', '邮件模板已保存'));
        }
        setEditorOpen(false);
        setEditing(null);
        await refreshTable();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) {
          setSaving(false);
        }
      }
    },
    [editing, message, operation, refreshTable, t],
  );

  const runPreview = useCallback(
    async (target: MailTemplateView, rawVars?: string) => {
      const parsed = parseJsonObject(rawVars);
      if (!parsed.ok) {
        setPreviewError(t('form.jsonInvalid', 'JSON格式不正确'));
        return;
      }
      previewAbortRef.current?.abort();
      const controller = new AbortController();
      previewAbortRef.current = controller;
      setPreviewLoading(true);
      setPreviewError(null);
      try {
        const payload: MailTemplatePreviewRequest = {
          templateId: target.id,
          templateCode: target.code,
          variables: parsed.value,
        };
        const response = await post<MailPreviewResponse>(`${templatesConfig.baseUrl}/preview`, payload, {
          signal: controller.signal,
          notifyOnError: false,
        });
        if (controller.signal.aborted || !operation.current(controller.signal)) return;
        setPreviewResult(response);
      } catch (reason) {
        if (!controller.signal.aborted && operation.current(controller.signal)) {
          setPreviewError(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
        }
      } finally {
        if (previewAbortRef.current === controller) {
          previewAbortRef.current = undefined;
          if (operation.current()) {
            setPreviewLoading(false);
          }
        }
      }
    },
    [operation, t],
  );

  const openPreview = useCallback(
    (row: MailTemplateView) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      const initialVars = defaultTemplateVariablesJson(row);
      const snapshot = structuredClone(row);
      setPreviewTarget(snapshot);
      setPreviewFormData({variables: initialVars});
      setPreviewError(null);
      setPreviewResult(null);
      void runPreview(snapshot, initialVars);
    },
    [hasActiveOverlay, operation, runPreview],
  );

  const closePreview = useCallback(() => {
    if (!operation.current() || !operation.isSelected()) return;
    previewAbortRef.current?.abort();
    previewAbortRef.current = undefined;
    setPreviewTarget(null);
    setPreviewResult(null);
    setPreviewError(null);
    setPreviewLoading(false);
  }, [operation]);

  const handleDelete = useCallback(async () => {
    if (!deleting) return;
    const target = deleting;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    try {
      await request<void>(`${templatesConfig.baseUrl}/${encodeURIComponent(target.id)}`, {
        method: 'DELETE',
        signal: req.signal,
        notifyOnError: false,
      });
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('mail.template.deleted', '邮件模板已删除'));
      }
      setDeleting(null);
      await refreshTable();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) {
        setDeletingBusy(false);
      }
    }
  }, [deleting, message, operation, refreshTable, t]);

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichMailTemplateTableSchema(schema, {
        scopeSystem: t('mail.scope.SYSTEM', '系统级'),
        scopePlatform: t('mail.scope.PLATFORM', '平台级'),
        scopeTenant: t('mail.scope.TENANT', '租户级'),
      }),
    [t],
  );

  const templateSchema = useMemo(
    () =>
      buildTemplateSchema({
        accountOptions,
        labels: {
          code: t('mail.field.templateCode', '引用邮件模板'),
          name: t('form.localized.value', '名称'),
          category: t('mail.field.category', '模板分类'),
          description: t('tenant.resources.description', '说明'),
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

  const templateUiSchema = useMemo(
    () => ({
      code: {'ui:disabled': Boolean(editing?.builtIn)},
      description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
      preferredAccountCode: {'ui:widget': 'SelectWidget'},
      contentType: {'ui:widget': 'SelectWidget'},
      htmlBodyTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 5}},
      textBodyTemplate: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
      enabled: {'ui:widget': 'Switch'},
    }),
    [editing?.builtIn],
  );

  const previewSchema = useMemo(
    () =>
      buildTemplatePreviewSchema({
        templateVariables: t('mail.field.templateVariables', '模板变量（JSON）'),
      }),
    [t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<MailTemplateView>>>(
    () => ({
      code: {
        width: 210,
        render: (value: unknown) =>
          typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
      },
      name: {
        width: 190,
        render: (value: unknown) => (
          <Typography.Text strong>{typeof value === 'string' && value ? value : '—'}</Typography.Text>
        ),
      },
      category: {
        width: 120,
        render: (value: unknown) => <Tag>{typeof value === 'string' && value ? value : 'CUSTOM'}</Tag>,
      },
      scopeType: {
        width: 110,
        render: (value: unknown) => {
          const scope = value as MailScopeType;
          return scope ? <Tag color={mailScopeColor(scope)}>{scopeLabel(scope)}</Tag> : '—';
        },
      },
      builtIn: {
        width: 110,
        render: (value: unknown) => (
          <Tag color={value === true ? 'purple' : 'blue'}>
            {value === true ? t('mail.field.builtIn', '内置模板') : t('mail.field.custom', '自定义模板')}
          </Tag>
        ),
      },
      preferredAccountCode: {
        width: 160,
        render: (value: unknown) =>
          typeof value === 'string' && value ? (
            <Typography.Text code>{value}</Typography.Text>
          ) : (
            <Typography.Text type="secondary">—</Typography.Text>
          ),
      },
      enabled: {
        width: 100,
        render: (value: unknown) => (
          <StatusTag
            label={value === true ? t('common.enabled', '启用') : t('common.disabled', '停用')}
            tone={value === true ? 'success' : 'neutral'}
          />
        ),
      },
      description: {
        width: 220,
        ellipsis: true,
        render: (value: unknown) =>
          typeof value === 'string' && value ? (
            <Typography.Text type="secondary" ellipsis={{tooltip: value}}>
              {value}
            </Typography.Text>
          ) : (
            '—'
          ),
      },
      updatedAt: {
        width: 170,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
      createdAt: {
        width: 170,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
    }),
    [locale, scopeLabel, t],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => openCreate(),
      edit: (_keys: Key[], rows: MailTemplateView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0]) && rows[0].editable) {
          openEdit(rows[0]);
        }
      },
      preview: (_keys: Key[], rows: MailTemplateView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          openPreview(rows[0]);
        }
      },
      delete: (_keys: Key[], rows: MailTemplateView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          rows[0].deletable
        ) {
          setDeleting(structuredClone(rows[0]));
        }
      },
    }),
    [hasActiveOverlay, openCreate, openEdit, openPreview, operation],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: MailTemplateView[]) => {
      if (hasActiveOverlay || busy || !operation.selected) {
        return true;
      }
      if (button.key === 'edit') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]) || !rows[0].editable;
      }
      if (button.key === 'delete') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]) || !rows[0].deletable;
      }
      if (button.key === 'preview') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]);
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<MailTemplateView>
        baseUrl={pageBaseUrl}
        name={templatesConfig.name}
        storageKey="mail.templates"
        i18nNamespaces={templatesConfig.i18nNamespaces}
        schemaStaleTime={30_000}
        rowActions
        allowTabEviction={!hasActiveOverlay && !busy}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
        onReadAccessDenied={closeAllOverlays}
      />

      <ResourceDrawer
        rootClassName="mail-template-editor-drawer"
        placement="right"
        defaultWidth={720}
        open={editorOpen}
        locked={saving}
        title={editing ? t('mail.action.editTemplate', '编辑模板') : t('mail.action.newTemplate', '新建模板')}
        onClose={closeEditor}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: saving,
                onClick: closeEditor,
              },
              {
                key: 'save',
                sort: 2,
                type: 'primary',
                icon: 'SaveOutlined',
                text: t('ok', '确定'),
                loading: saving,
                onClick: () => {
                  editorFormRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {editorOpen ? (
          <SForm
            key={editing?.id ?? 'new-mail-template'}
            ref={editorFormRef}
            hideSubmit
            i18nNamespaces={['mail', 'common']}
            schema={templateSchema}
            uiSchema={templateUiSchema}
            formData={formData}
            disabled={saving}
            onChange={(event) => {
              setFormData((event.formData ?? defaultTemplateFormValues()) as TemplateFormValues);
            }}
            onSubmit={(event) => {
              void handleSave(event.formData as TemplateFormValues);
            }}
          />
        ) : null}
      </ResourceDrawer>

      <ResourceDrawer
        rootClassName="mail-template-preview-drawer"
        placement="right"
        defaultWidth={760}
        open={Boolean(previewTarget)}
        locked={false}
        title={
          previewTarget
            ? `${t('mail.action.previewTemplate', '预览模板')} · ${previewTarget.name} (${previewTarget.code})`
            : t('mail.action.previewTemplate', '预览模板')
        }
        onClose={closePreview}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 1,
                text: t('close', '关闭'),
                onClick: closePreview,
              },
              {
                key: 'runPreview',
                sort: 2,
                type: 'primary',
                icon: 'EyeOutlined',
                text: t('mail.action.preview', '预览内容'),
                loading: previewLoading,
                onClick: () => {
                  previewFormRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {previewTarget ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <SForm
              key={previewTarget.id}
              ref={previewFormRef}
              hideSubmit
              i18nNamespaces={['mail', 'common']}
              schema={previewSchema}
              uiSchema={PREVIEW_UI_SCHEMA}
              formData={previewFormData}
              disabled={previewLoading}
              onChange={(event) => {
                setPreviewFormData((event.formData ?? {variables: '{}'}) as TemplatePreviewFormValues);
              }}
              onSubmit={(event) => {
                const submitted = (event.formData ?? {}) as TemplatePreviewFormValues;
                void runPreview(previewTarget, submitted.variables);
              }}
            />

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

                {previewResult.warnings.length > 0 ? (
                  <Alert type="warning" showIcon title={previewResult.warnings.join('；')} />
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
      </ResourceDrawer>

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

export default function MailTemplatesPage() {
  return <MailTemplatesView key={JSON.stringify(useQueryScope())} />;
}
