import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {PaperClipOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Card, Descriptions, Divider, Space, Tag, Typography, Upload} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  buildComposeSchema,
  buildPreviewRequest,
  buildSendRequest,
  type ComposeMailFormValues,
  defaultComposeFormValues,
  defaultTemplateVariablesJson,
  formatByteSize,
  type MailAccountOption,
  type MailAttachmentSpec,
  type MailMessageView,
  type MailPreviewResponse,
  type MailTemplateOption,
  type UploadedStorageObject,
} from './model';

type ComposeDrawerProps = {
  open: boolean;
  messagesBaseUrl: string;
  accountsBaseUrl: string;
  templatesBaseUrl: string;
  onClose: () => void;
  onSent: () => void;
};

const COMPOSE_UI_SCHEMA = {
  accountCode: {'ui:widget': 'SelectWidget'},
  templateCode: {'ui:widget': 'SelectWidget'},
  contentType: {'ui:widget': 'SelectWidget'},
  priority: {'ui:widget': 'SelectWidget'},
  templateVariables: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 3},
    'ui:placeholder': '{"userName": "Alice"}',
  },
  to: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 2},
    'ui:placeholder': 'user1@example.com, user2@example.com',
  },
  htmlBody: {'ui:widget': 'textarea', 'ui:options': {rows: 5}},
  textBody: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
  customHeaders: {
    'ui:widget': 'textarea',
    'ui:options': {rows: 2},
    'ui:placeholder': '{"X-App-Source": "dashboard"}',
  },
};

export default function ComposeDrawer({
  open,
  messagesBaseUrl,
  accountsBaseUrl,
  templatesBaseUrl,
  onClose,
  onSent,
}: ComposeDrawerProps) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope(`${messagesBaseUrl}:compose`);
  const formRef = useRef<SFormHandle>(null);

  const [formData, setFormData] = useState<ComposeMailFormValues>(defaultComposeFormValues);
  const [attachments, setAttachments] = useState<MailAttachmentSpec[]>([]);
  const [uploading, setUploading] = useState(false);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [sending, setSending] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [preview, setPreview] = useState<MailPreviewResponse | null>(null);

  const accountOptionsQuery = useOwnedData<MailAccountOption[]>(
    [accountsBaseUrl, 'options'],
    async ({signal}) => {
      try {
        const result = await get<MailAccountOption[]>(`${accountsBaseUrl}/options`, undefined, {
          signal,
          notifyOnError: false,
        });
        return Array.isArray(result) ? result : [];
      } catch {
        return [];
      }
    },
    {enabled: open, retry: false},
  );

  const templateOptionsQuery = useOwnedData<MailTemplateOption[]>(
    [templatesBaseUrl, 'options'],
    async ({signal}) => {
      try {
        const result = await get<MailTemplateOption[]>(`${templatesBaseUrl}/options`, undefined, {
          signal,
          notifyOnError: false,
        });
        return Array.isArray(result) ? result : [];
      } catch {
        return [];
      }
    },
    {enabled: open, retry: false},
  );

  const accountOptions = accountOptionsQuery.data ?? [];
  const templates = templateOptionsQuery.data ?? [];

  useEffect(() => {
    if (!open) {
      setFormData(defaultComposeFormValues());
      setAttachments([]);
      setFormError(null);
      setPreview(null);
    }
  }, [open]);

  const busy = uploading || previewLoading || sending || operation.busy;

  const resetAndClose = useCallback(() => {
    if (busy || !operation.current() || !operation.isSelected()) return;
    setFormData(defaultComposeFormValues());
    setAttachments([]);
    setFormError(null);
    setPreview(null);
    onClose();
  }, [busy, onClose, operation]);

  const schema = useMemo(
    () =>
      buildComposeSchema({
        accountOptions,
        templates,
        labels: {
          accountCode: t('mail.field.accountCode', '指定发信账号'),
          accountAuto: t('mail.field.accountAuto', '自动（模板优先或默认账号）'),
          templateCode: t('mail.field.templateCode', '引用邮件模板'),
          noTemplate: t('mail.field.noTemplate', '不使用模板（自由编写）'),
          templateVariables: t('mail.field.templateVariables', '模板变量（JSON）'),
          to: t('mail.field.to', '收件人（多个用逗号或换行分隔）'),
          cc: t('mail.field.cc', '抄送（CC）'),
          bcc: t('mail.field.bcc', '密送（BCC）'),
          replyTo: t('mail.field.replyTo', '回复地址（Reply-To）'),
          subject: t('mail.field.subject', '邮件主题'),
          contentType: t('mail.field.contentType', '正文格式'),
          contentTypeHtml: t('mail.contentType.HTML', 'HTML 富文本'),
          contentTypeText: t('mail.contentType.TEXT', '纯文本'),
          contentTypeMultipart: t('mail.contentType.MULTIPART', 'HTML + 纯文本双格式'),
          priority: t('mail.field.priority', '优先级'),
          priorityNormal: t('mail.priority.NORMAL', '普通'),
          priorityHigh: t('mail.priority.HIGH', '高优先级'),
          priorityLow: t('mail.priority.LOW', '低优先级'),
          htmlBody: t('mail.field.htmlBody', 'HTML 正文'),
          textBody: t('mail.field.textBody', '纯文本正文'),
          customHeaders: t('mail.field.customHeaders', '自定义邮件头（JSON）'),
        },
      }),
    [accountOptions, t, templates],
  );

  const handleFormChange = useCallback(
    (nextRaw: ComposeMailFormValues) => {
      const next = {...nextRaw};
      if (next.templateCode && next.templateCode !== formData.templateCode) {
        const chosen = templates.find((item) => item.code === next.templateCode);
        if (chosen && (!next.templateVariables || !next.templateVariables.trim())) {
          next.templateVariables = defaultTemplateVariablesJson(chosen);
        }
      }
      setFormError(null);
      setFormData(next);
    },
    [formData.templateCode, templates],
  );

  const handleUploadAttachment = useCallback(
    async (file: File) => {
      const req = operation.begin();
      if (!req) return;
      setUploading(true);
      setFormError(null);
      try {
        const payload = new FormData();
        payload.append('file', file);
        payload.append('directory', 'mail/attachments');
        payload.append('sourceServiceName', 'mail');
        const uploaded = await request<UploadedStorageObject>('/common/object-storage/upload', {
          method: 'POST',
          body: payload,
          signal: req.signal,
          notifyOnError: false,
        });
        if (!operation.current(req.signal)) return;
        if (!uploaded?.id) {
          throw new Error(t('form.file.uploadFailed', '文件上传或保存失败，请重试'));
        }
        setAttachments((prev) => [
          ...prev,
          {
            storageObjectId: uploaded.id,
            fileName: uploaded.originalFileName || file.name,
            contentType: uploaded.contentType || file.type || 'application/octet-stream',
            sizeBytes: uploaded.contentLength ?? file.size,
          },
        ]);
        if (operation.isSelected()) {
          message.success(t('mail.compose.attachmentUploaded', '附件上传成功'));
        }
      } catch (reason) {
        if (operation.current(req.signal)) {
          const msg = resolveApiErrorMessage(reason, t('form.file.uploadFailed', '文件上传或保存失败，请重试'));
          setFormError(msg);
          if (operation.isSelected()) {
            message.error(msg);
          }
        }
      } finally {
        operation.finish(req);
        if (operation.current()) {
          setUploading(false);
        }
      }
    },
    [message, operation, t],
  );

  const handlePreview = useCallback(async () => {
    const built = buildPreviewRequest(formData);
    if (!built.ok) {
      setFormError(t('form.jsonInvalid', 'JSON格式不正确'));
      return;
    }
    const req = operation.beginRead();
    if (!req) return;
    setPreviewLoading(true);
    setFormError(null);
    try {
      const result = await post<MailPreviewResponse>(`${messagesBaseUrl}/preview`, built.payload, {
        signal: req.signal,
        notifyOnError: false,
      });
      if (!operation.current(req.signal)) return;
      setPreview(result);
    } catch (reason) {
      if (operation.current(req.signal)) {
        const msg = resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试'));
        setFormError(msg);
        if (operation.isSelected()) {
          message.error(msg);
        }
      }
    } finally {
      operation.finish(req);
      if (operation.current()) {
        setPreviewLoading(false);
      }
    }
  }, [formData, message, messagesBaseUrl, operation, t]);

  const handleSend = useCallback(
    async (values: ComposeMailFormValues) => {
      const built = buildSendRequest(values, attachments);
      if (!built.ok) {
        setFormError(
          built.reason === 'missingTo' ? t('form.required', '这是必填项') : t('form.jsonInvalid', 'JSON格式不正确'),
        );
        return;
      }
      const req = operation.begin();
      if (!req) return;
      setSending(true);
      setFormError(null);
      try {
        await post<MailMessageView>(`${messagesBaseUrl}/send`, built.payload, {
          signal: req.signal,
          notifyOnError: false,
        });
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('mail.compose.sentSuccess', '邮件已提交发送'));
        }
        setFormData(defaultComposeFormValues());
        setAttachments([]);
        setPreview(null);
        onSent();
        onClose();
      } catch (reason) {
        if (operation.current(req.signal)) {
          const msg = resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试'));
          setFormError(msg);
          if (operation.isSelected()) {
            message.error(msg);
          }
        }
      } finally {
        operation.finish(req);
        if (operation.current()) {
          setSending(false);
        }
      }
    },
    [attachments, message, messagesBaseUrl, onClose, onSent, operation, t],
  );

  return (
    <ResourceDrawer
      rootClassName="mail-compose-drawer"
      placement="right"
      defaultWidth={840}
      open={open}
      locked={busy}
      title={t('mail.compose.title', '撰稿并发送邮件')}
      onClose={resetAndClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 1,
              text: t('cancel', '取消'),
              disabled: busy,
              onClick: resetAndClose,
            },
            {
              key: 'preview',
              sort: 2,
              icon: 'EyeOutlined',
              text: t('mail.action.preview', '预览内容'),
              loading: previewLoading,
              disabled: sending || uploading,
              onClick: () => {
                void handlePreview();
              },
            },
            {
              key: 'send',
              sort: 3,
              type: 'primary',
              icon: 'SendOutlined',
              text: t('mail.action.send', '立即发送'),
              loading: sending,
              disabled: previewLoading || uploading,
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      {open ? (
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          {formError ? <Alert type="error" showIcon title={formError} /> : null}
          <SForm
            ref={formRef}
            hideSubmit
            i18nNamespaces={['mail', 'common']}
            schema={schema}
            uiSchema={COMPOSE_UI_SCHEMA}
            formData={formData}
            disabled={busy}
            onChange={(event) => {
              handleFormChange((event.formData ?? defaultComposeFormValues()) as ComposeMailFormValues);
            }}
            onSubmit={(event) => {
              void handleSend(event.formData as ComposeMailFormValues);
            }}
          />

          <Card size="small" title={t('mail.field.attachments', '邮件附件')}>
            <Space orientation="vertical" size={8} style={{width: '100%'}}>
              <Upload
                showUploadList={false}
                disabled={busy}
                beforeUpload={(file) => {
                  void handleUploadAttachment(file as File);
                  return Upload.LIST_IGNORE;
                }}
              >
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'uploadAttachment',
                      sort: 1,
                      icon: 'PaperClipOutlined',
                      text: t('mail.compose.uploadAttachment', '上传附件'),
                      loading: uploading,
                      disabled: sending || previewLoading,
                      onClick: () => undefined,
                    },
                  ]}
                />
              </Upload>
              {attachments.length > 0 ? (
                <Space wrap size={[6, 6]}>
                  {attachments.map((item) => (
                    <Tag
                      key={item.storageObjectId}
                      icon={<PaperClipOutlined />}
                      closable={!busy}
                      onClose={() => {
                        setAttachments((prev) => prev.filter((att) => att.storageObjectId !== item.storageObjectId));
                      }}
                    >
                      {`${item.fileName} (${formatByteSize(item.sizeBytes)})`}
                    </Tag>
                  ))}
                </Space>
              ) : null}
            </Space>
          </Card>

          {preview ? (
            <>
              <Divider style={{margin: '8px 0'}} />
              <Card size="small" title={t('mail.compose.previewTitle', '邮件内容实时预览')}>
                <Space orientation="vertical" size={10} style={{width: '100%'}}>
                  <Descriptions size="small" column={2} bordered>
                    <Descriptions.Item label={t('mail.accounts.fromAddress', '发件人邮箱')}>
                      {preview.resolvedFromName
                        ? `${preview.resolvedFromName} <${preview.resolvedFromAddress ?? ''}>`
                        : preview.resolvedFromAddress || '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label={t('mail.accounts.code', '账号编码')}>
                      {preview.resolvedAccountCode || '—'}
                    </Descriptions.Item>
                    <Descriptions.Item label={t('mail.field.subject', '邮件主题')} span={2}>
                      {preview.subject || '—'}
                    </Descriptions.Item>
                  </Descriptions>

                  {preview.unresolvedVariables.length > 0 ? (
                    <Alert
                      type="warning"
                      showIcon
                      title={t('mail.compose.unresolvedVars', '以下模板变量尚未提供值：{vars}', {
                        vars: preview.unresolvedVariables.join(', '),
                      })}
                    />
                  ) : null}

                  {preview.warnings.length > 0 ? (
                    <Alert type="warning" showIcon title={preview.warnings.join('；')} />
                  ) : null}

                  {preview.htmlBody ? (
                    <div>
                      <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                        {t('mail.detail.htmlPreview', 'HTML 正文预览')}
                      </Typography.Text>
                      <iframe
                        sandbox=""
                        title={t('mail.detail.htmlPreview', 'HTML 正文预览')}
                        srcDoc={preview.htmlBody}
                        style={{
                          width: '100%',
                          height: 240,
                          border: '1px solid #d9d9d9',
                          borderRadius: 6,
                          background: '#ffffff',
                        }}
                      />
                    </div>
                  ) : null}

                  {preview.textBody ? (
                    <div>
                      <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                        {t('mail.detail.textPreview', '纯文本正文')}
                      </Typography.Text>
                      <Typography.Paragraph
                        style={{
                          whiteSpace: 'pre-wrap',
                          marginBottom: 0,
                          padding: 10,
                          borderRadius: 6,
                          border: '1px solid #f0f0f0',
                        }}
                      >
                        {preview.textBody}
                      </Typography.Paragraph>
                    </div>
                  ) : null}
                </Space>
              </Card>
            </>
          ) : null}
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
