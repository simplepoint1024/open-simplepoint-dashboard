import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {type TableSchema, useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {PaperClipOutlined} from '@simplepoint/shared/types/icon';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Card, Descriptions, Modal, Space, Tag, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useState} from 'react';
import api from '../../../api';
import ComposeDrawer from './ComposeDrawer';
import {
  enrichMailMessageTableSchema,
  formatByteSize,
  type MailMessageStatus,
  type MailMessageView,
  type MailScopeType,
  type MailSendSource,
  mailScopeColor,
  mailStatusTone,
} from './model';

const messagesConfig = api['mail.messages'];
const templatesConfig = api['mail.templates'];
const accountsConfig = api['system.mail-accounts'];
const pageBaseUrl = `${messagesConfig.baseUrl}/page`;

function MailMessagesView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const operation = useOperationScope(pageBaseUrl);
  const selected = usePageSelected();
  const permissions = useSchema(pageBaseUrl, {staleTime: 30_000, retry: false});

  useEffect(() => {
    void ensure([...messagesConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [composeOpen, setComposeOpen] = useState(false);
  const [inspectRow, setInspectRow] = useState<MailMessageView | null>(null);
  const [resendTarget, setResendTarget] = useState<MailMessageView | null>(null);
  const [resendingBusy, setResendingBusy] = useState(false);

  const hasActiveOverlay = composeOpen || Boolean(inspectRow) || Boolean(resendTarget);
  const busy = resendingBusy || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const detailQuery = useOwnedData<MailMessageView>(
    [messagesConfig.baseUrl, 'detail', inspectRow?.id ?? ''],
    ({signal}) =>
      get<MailMessageView>(`${messagesConfig.baseUrl}/${encodeURIComponent(inspectRow?.id ?? '')}`, undefined, {
        signal,
      }),
    {enabled: Boolean(inspectRow?.id), retry: false},
  );

  const detail = detailQuery.data ?? inspectRow;

  const canResend = useMemo(
    () => !permissions.error && Boolean(permissions.data?.buttons.some((btn) => btn.key === 'resend')),
    [permissions.data, permissions.error],
  );

  const canDetail = useMemo(
    () => !permissions.error && Boolean(permissions.data?.buttons.some((btn) => btn.key === 'detail')),
    [permissions.data, permissions.error],
  );

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [pageBaseUrl, messagesConfig.name]),
    });
  }, [queryClient, queryScope]);

  const closeAllOverlays = useCallback(() => {
    setComposeOpen(false);
    setInspectRow(null);
    setResendTarget(null);
  }, []);

  const statusLabel = useCallback(
    (status: MailMessageStatus) => {
      switch (status) {
        case 'PENDING':
          return t('mail.status.PENDING', '待发送');
        case 'SENDING':
          return t('mail.status.SENDING', '发送中');
        case 'SENT':
          return t('mail.status.SENT', '已发送');
        case 'FAILED':
          return t('mail.status.FAILED', '发送失败');
        case 'CANCELLED':
          return t('cancel', '取消');
        default:
          return status;
      }
    },
    [t],
  );

  const sourceLabel = useCallback(
    (source: MailSendSource) =>
      source === 'SYSTEM' ? t('mail.source.SYSTEM', '系统发送') : t('mail.source.MANUAL', '手动发送'),
    [t],
  );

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

  const handleConfirmResend = useCallback(async () => {
    if (!resendTarget) return;
    const target = resendTarget;
    const req = operation.begin();
    if (!req) return;
    setResendingBusy(true);
    try {
      const updated = await post<MailMessageView>(
        `${messagesConfig.baseUrl}/${encodeURIComponent(target.id)}/resend`,
        {},
        {signal: req.signal, notifyOnError: false},
      );
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('mail.resend.success', '邮件已重新发送'));
      }
      setResendTarget(null);
      if (inspectRow?.id === target.id && updated) {
        setInspectRow(updated);
        void detailQuery.refetch();
      }
      await refreshTable();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) {
        setResendingBusy(false);
      }
    }
  }, [detailQuery, inspectRow?.id, message, operation, refreshTable, resendTarget, t]);

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichMailMessageTableSchema(schema, {
        sourceSystem: t('mail.source.SYSTEM', '系统发送'),
        sourceManual: t('mail.source.MANUAL', '手动发送'),
        statusPending: t('mail.status.PENDING', '待发送'),
        statusSending: t('mail.status.SENDING', '发送中'),
        statusSent: t('mail.status.SENT', '已发送'),
        statusFailed: t('mail.status.FAILED', '发送失败'),
        statusCancelled: t('cancel', '取消'),
        scopeSystem: t('mail.scope.SYSTEM', '系统级'),
        scopePlatform: t('mail.scope.PLATFORM', '平台级'),
        scopeTenant: t('mail.scope.TENANT', '租户级'),
      }),
    [t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<MailMessageView>>>(
    () => ({
      subject: {
        width: 240,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      to: {
        width: 220,
        ellipsis: true,
        render: (value: unknown) => {
          const recipients = Array.isArray(value) ? value.map(String) : [];
          const text = recipients.length > 0 ? recipients.join(', ') : '—';
          return <Typography.Text ellipsis={{tooltip: text}}>{text}</Typography.Text>;
        },
      },
      accountCode: {
        width: 145,
        render: (value: unknown) =>
          typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
      },
      fromAddress: {
        width: 200,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      templateCode: {
        width: 160,
        render: (value: unknown) =>
          typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
      },
      sendSource: {
        width: 115,
        render: (value: unknown) => {
          const source = value as MailSendSource;
          return source ? <Tag color={source === 'SYSTEM' ? 'purple' : 'blue'}>{sourceLabel(source)}</Tag> : '—';
        },
      },
      scopeType: {
        width: 105,
        render: (value: unknown) => {
          const scope = value as MailScopeType;
          return scope ? <Tag color={mailScopeColor(scope)}>{scopeLabel(scope)}</Tag> : '—';
        },
      },
      status: {
        width: 110,
        render: (value: unknown) => {
          const status = value as MailMessageStatus;
          return status ? <StatusTag label={statusLabel(status)} tone={mailStatusTone(status)} /> : '—';
        },
      },
      operatorName: {
        width: 130,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      sentAt: {
        width: 175,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
      createdAt: {
        width: 175,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
      triggerKey: {
        width: 170,
        render: (value: unknown) =>
          typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
      },
    }),
    [locale, scopeLabel, sourceLabel, statusLabel],
  );

  const openDetail = useCallback(
    (row: MailMessageView) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      setInspectRow(structuredClone(row));
    },
    [hasActiveOverlay, operation],
  );

  const closeDetail = useCallback(() => {
    if (resendingBusy || !operation.current() || !operation.isSelected()) return;
    setInspectRow(null);
  }, [operation, resendingBusy]);

  const customButtonEvents = useMemo(
    () => ({
      compose: () => {
        if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
          return;
        }
        setComposeOpen(true);
      },
      detail: (_keys: Key[], rows: MailMessageView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          openDetail(rows[0]);
        }
      },
      resend: (_keys: Key[], rows: MailMessageView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0])
        ) {
          setResendTarget(structuredClone(rows[0]));
        }
      },
    }),
    [hasActiveOverlay, openDetail, operation],
  );

  const isButtonDisabled = useCallback(
    (_button: TableButtonProps, _keys: Key[], _rows: MailMessageView[]) =>
      hasActiveOverlay || busy || !operation.selected,
    [busy, hasActiveOverlay, operation.selected],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<MailMessageView>
        baseUrl={pageBaseUrl}
        name={messagesConfig.name}
        storageKey="mail.messages"
        i18nNamespaces={messagesConfig.i18nNamespaces}
        schemaStaleTime={30_000}
        rowActions
        allowTabEviction={!hasActiveOverlay && !busy}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonDisabled={isButtonDisabled}
        onRowDoubleClick={(record) => {
          if (canDetail && hasRecordIdentity(record)) {
            openDetail(record);
          }
        }}
        rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
        onReadAccessDenied={closeAllOverlays}
      />

      <ComposeDrawer
        open={composeOpen}
        messagesBaseUrl={messagesConfig.baseUrl}
        accountsBaseUrl={accountsConfig.baseUrl}
        templatesBaseUrl={templatesConfig.baseUrl}
        onClose={() => setComposeOpen(false)}
        onSent={() => {
          void refreshTable();
        }}
      />

      <ResourceDrawer
        rootClassName="mail-message-detail-drawer"
        placement="right"
        defaultWidth={760}
        open={Boolean(inspectRow)}
        locked={resendingBusy}
        title={t('mail.detail.title', '邮件发送详情')}
        onClose={closeDetail}
        footer={
          detail && canResend ? (
            <TableActions<MailMessageView>
              selectedKeys={[detail.id]}
              selectedRows={[detail]}
              buttons={[
                {
                  key: 'close',
                  sort: 1,
                  text: t('close', '关闭'),
                  disabled: resendingBusy,
                  onClick: closeDetail,
                },
                {
                  key: 'resend',
                  sort: 2,
                  type: 'primary',
                  icon: 'ReloadOutlined',
                  text: t('mail.action.resend', '重新发送'),
                  disabled: resendingBusy,
                  onClick: () => setResendTarget(detail),
                },
              ]}
            />
          ) : (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'close',
                  sort: 1,
                  text: t('close', '关闭'),
                  onClick: closeDetail,
                },
              ]}
            />
          )
        }
      >
        {detail ? (
          <Space orientation="vertical" size={16} style={{width: '100%'}}>
            {detail.errorMessage ? (
              <Alert
                type="error"
                showIcon
                title={t('mail.field.errorMessage', '失败原因')}
                description={detail.errorCode ? `[${detail.errorCode}] ${detail.errorMessage}` : detail.errorMessage}
              />
            ) : null}

            <Descriptions size="small" column={2} bordered>
              <Descriptions.Item label={t('mail.field.subject', '邮件主题')} span={2}>
                {detail.subject || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.status', '发送状态')}>
                <StatusTag label={statusLabel(detail.status)} tone={mailStatusTone(detail.status)} />
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.sendSource', '发送方式')}>
                <Tag color={detail.sendSource === 'SYSTEM' ? 'purple' : 'blue'}>{sourceLabel(detail.sendSource)}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.scope', '归属作用域')}>
                <Tag color={mailScopeColor(detail.scopeType)}>{scopeLabel(detail.scopeType)}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.accounts.code', '账号编码')}>
                {detail.accountCode || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.accounts.fromAddress', '发件人邮箱')} span={2}>
                {detail.fromName ? `${detail.fromName} <${detail.fromAddress ?? ''}>` : detail.fromAddress || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.recipients', '收件人')} span={2}>
                {detail.to.length > 0 ? detail.to.join(', ') : '—'}
              </Descriptions.Item>
              {detail.cc.length > 0 ? (
                <Descriptions.Item label={t('mail.field.cc', '抄送（CC）')} span={2}>
                  {detail.cc.join(', ')}
                </Descriptions.Item>
              ) : null}
              {detail.bcc.length > 0 ? (
                <Descriptions.Item label={t('mail.field.bcc', '密送（BCC）')} span={2}>
                  {detail.bcc.join(', ')}
                </Descriptions.Item>
              ) : null}
              {detail.replyTo ? (
                <Descriptions.Item label={t('mail.field.replyTo', '回复地址（Reply-To）')} span={2}>
                  {detail.replyTo}
                </Descriptions.Item>
              ) : null}
              <Descriptions.Item label={t('mail.field.operator', '操作人')}>
                {detail.operatorName || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.triggerKey', '业务触发标识')}>
                {detail.triggerKey || '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.sentAt', '发送时间')}>
                {detail.sentAt ? formatDateTime(detail.sentAt, locale) : '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('mail.field.createdAt', '创建时间')}>
                {detail.createdAt ? formatDateTime(detail.createdAt, locale) : '—'}
              </Descriptions.Item>
            </Descriptions>

            {detail.attachments.length > 0 ? (
              <Card size="small" title={t('mail.field.attachments', '邮件附件')}>
                <Space wrap size={[6, 6]}>
                  {detail.attachments.map((item) => (
                    <Tag key={item.storageObjectId} icon={<PaperClipOutlined />}>
                      {`${item.fileName} (${formatByteSize(item.sizeBytes)})`}
                    </Tag>
                  ))}
                </Space>
              </Card>
            ) : null}

            {detail.htmlBody ? (
              <div>
                <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                  {t('mail.detail.htmlPreview', 'HTML 正文预览')}
                </Typography.Text>
                <iframe
                  sandbox=""
                  title={t('mail.detail.htmlPreview', 'HTML 正文预览')}
                  srcDoc={detail.htmlBody}
                  style={{
                    width: '100%',
                    height: 320,
                    border: '1px solid #d9d9d9',
                    borderRadius: 6,
                    background: '#ffffff',
                  }}
                />
              </div>
            ) : null}

            {detail.textBody ? (
              <div>
                <Typography.Text strong style={{display: 'block', marginBottom: 6}}>
                  {t('mail.detail.textPreview', '纯文本正文')}
                </Typography.Text>
                <Typography.Paragraph
                  style={{
                    whiteSpace: 'pre-wrap',
                    marginBottom: 0,
                    padding: 12,
                    borderRadius: 6,
                    border: '1px solid #f0f0f0',
                  }}
                >
                  {detail.textBody}
                </Typography.Paragraph>
              </div>
            ) : null}
          </Space>
        ) : null}
      </ResourceDrawer>

      <Modal
        open={Boolean(resendTarget) && selected}
        title={t('mail.action.resend', '重新发送')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!resendingBusy}
        keyboard={!resendingBusy}
        onCancel={() => {
          if (!resendingBusy) setResendTarget(null);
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
                disabled: resendingBusy,
                onClick: () => setResendTarget(null),
              },
              {
                key: 'confirmResend',
                sort: 2,
                type: 'primary',
                icon: 'ReloadOutlined',
                text: t('mail.action.resend', '重新发送'),
                loading: resendingBusy,
                onClick: () => {
                  void handleConfirmResend();
                },
              },
            ]}
          />
        }
      >
        {resendTarget ? (
          <Space orientation="vertical" size={6} style={{width: '100%'}}>
            <Typography.Text strong>{resendTarget.subject || '—'}</Typography.Text>
            <Typography.Text type="secondary">
              {`${t('mail.field.recipients', '收件人')}: ${resendTarget.to.length > 0 ? resendTarget.to.join(', ') : '—'}`}
            </Typography.Text>
          </Space>
        ) : null}
      </Modal>
    </div>
  );
}

export default function MailMessagesPage() {
  return <MailMessagesView key={JSON.stringify(useQueryScope())} />;
}
