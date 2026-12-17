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
import {post, put} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Modal, Space, Tag, Tooltip, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useRef, useState} from 'react';
import api from '../../../api';
import {
  buildMailAccountSchema,
  buildMailAccountTestSchema,
  defaultMailAccountFormValues,
  enrichMailAccountTableSchema,
  type MailAccountFormValues,
  type MailAccountTestFormValues,
  type MailAccountTestResult,
  type MailAccountView,
  mailTestStatusTone,
  toMailAccountFormValues,
  toMailAccountTestPayload,
  toMailAccountUpsertPayload,
} from './model';

const baseConfig = api['system.mail-accounts'];
const pageBaseUrl = `${baseConfig.baseUrl}/page`;

function MailAccountsView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const operation = useOperationScope(pageBaseUrl);
  const selected = usePageSelected();

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MailAccountView | null>(null);
  const [formData, setFormData] = useState<MailAccountFormValues>(defaultMailAccountFormValues);
  const [saving, setSaving] = useState(false);
  const editorFormRef = useRef<SFormHandle>(null);

  const [testing, setTesting] = useState<MailAccountView | null>(null);
  const [testFormData, setTestFormData] = useState<MailAccountTestFormValues>({
    sendTestMail: false,
    testRecipient: '',
  });
  const [testingBusy, setTestingBusy] = useState(false);
  const [testResult, setTestResult] = useState<MailAccountTestResult | null>(null);
  const [testError, setTestError] = useState<string | null>(null);
  const testFormRef = useRef<SFormHandle>(null);

  const [deleting, setDeleting] = useState<MailAccountView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);

  const hasActiveOverlay = editorOpen || Boolean(testing) || Boolean(deleting);
  const busy = saving || testingBusy || deletingBusy || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [pageBaseUrl, baseConfig.name]),
    });
  }, [queryClient, queryScope]);

  const closeAllOverlays = useCallback(() => {
    setEditorOpen(false);
    setEditing(null);
    setTesting(null);
    setTestResult(null);
    setTestError(null);
    setDeleting(null);
  }, []);

  const openCreate = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
      return;
    }
    setEditing(null);
    setFormData(defaultMailAccountFormValues());
    setEditorOpen(true);
  }, [hasActiveOverlay, operation]);

  const openEdit = useCallback(
    (row: MailAccountView) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      setEditing(structuredClone(row));
      setFormData(toMailAccountFormValues(row));
      setEditorOpen(true);
    },
    [hasActiveOverlay, operation],
  );

  const closeEditor = useCallback(() => {
    if (saving || !operation.current() || !operation.isSelected()) return;
    setEditorOpen(false);
    setEditing(null);
  }, [operation, saving]);

  const openTest = useCallback(
    (row: MailAccountView) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      setTesting(structuredClone(row));
      setTestFormData({sendTestMail: false, testRecipient: row.fromAddress || ''});
      setTestResult(null);
      setTestError(null);
    },
    [hasActiveOverlay, operation],
  );

  const closeTest = useCallback(() => {
    if (testingBusy || !operation.current() || !operation.isSelected()) return;
    setTesting(null);
    setTestResult(null);
    setTestError(null);
  }, [operation, testingBusy]);

  const handleSave = useCallback(
    async (values: MailAccountFormValues) => {
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = toMailAccountUpsertPayload(values, Boolean(editing));
        if (editing) {
          await put<MailAccountView>(`${baseConfig.baseUrl}/${encodeURIComponent(editing.id)}`, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        } else {
          await post<MailAccountView>(baseConfig.baseUrl, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('mail.accounts.saved', '发信账号已保存'));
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

  const handleSetDefault = useCallback(
    async (row: MailAccountView) => {
      if (row.defaultAccount || !row.enabled) return;
      const req = operation.begin();
      if (!req) return;
      try {
        await post<MailAccountView>(
          `${baseConfig.baseUrl}/${encodeURIComponent(row.id)}/default`,
          {},
          {signal: req.signal, notifyOnError: false},
        );
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('mail.accounts.defaultUpdated', '默认发信账号已更新'));
        }
        await refreshTable();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, operation, refreshTable, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleting) return;
    const target = deleting;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    try {
      await request<void>(`${baseConfig.baseUrl}/${encodeURIComponent(target.id)}`, {
        method: 'DELETE',
        signal: req.signal,
        notifyOnError: false,
      });
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('mail.accounts.deleted', '发信账号已删除'));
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

  const handleRunTest = useCallback(
    async (values: MailAccountTestFormValues) => {
      if (!testing) return;
      const target = testing;
      const req = operation.begin();
      if (!req) return;
      setTestingBusy(true);
      setTestResult(null);
      setTestError(null);
      try {
        const payload = toMailAccountTestPayload(values);
        const result = await post<MailAccountTestResult>(
          `${baseConfig.baseUrl}/${encodeURIComponent(target.id)}/test`,
          payload,
          {signal: req.signal, notifyOnError: false},
        );
        if (!operation.current(req.signal)) return;
        setTestResult(result);
        if (operation.isSelected()) {
          if (result.success) {
            message.success(t('mail.accounts.testSuccess', '发信账号测试通过'));
          } else {
            message.error(result.message || t('mail.accounts.testFailed', '发信账号测试失败'));
          }
        }
        await refreshTable();
      } catch (reason) {
        if (operation.current(req.signal)) {
          const msg = resolveApiErrorMessage(reason, t('mail.accounts.testFailed', '发信账号测试失败'));
          setTestError(msg);
          if (operation.isSelected()) {
            message.error(msg);
          }
        }
      } finally {
        operation.finish(req);
        if (operation.current()) {
          setTestingBusy(false);
        }
      }
    },
    [message, operation, refreshTable, t, testing],
  );

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichMailAccountTableSchema(schema, {
        success: t('status.success', '成功'),
        failure: t('status.failure', '失败'),
      }),
    [t],
  );

  const accountSchema = useMemo(
    () =>
      buildMailAccountSchema(
        {
          code: t('mail.accounts.code', '账号编码'),
          name: t('mail.accounts.name', '账号名称'),
          description: t('mail.accounts.description', '账号说明'),
          protocol: t('mail.accounts.protocol', '传输协议'),
          host: t('mail.accounts.host', 'SMTP 主机'),
          port: t('mail.accounts.port', 'SMTP 端口'),
          securityMode: t('mail.accounts.securityMode', '传输加密方式'),
          authEnabled: t('mail.accounts.authEnabled', '启用 SMTP 身份认证'),
          username: t('mail.accounts.username', '认证用户名'),
          password: t('mail.accounts.password', '密码 / 授权码'),
          passwordKeepHint: t('mail.accounts.passwordKeepHint', '编辑时留空则保留现有加密密码'),
          fromAddress: t('mail.accounts.fromAddress', '发件人邮箱'),
          fromName: t('mail.accounts.fromName', '发件人显示名称'),
          replyTo: t('mail.accounts.replyTo', '默认回复邮箱'),
          enabled: t('mail.accounts.enabled', '启用状态'),
          defaultAccount: t('mail.accounts.defaultAccount', '设为唯一默认账号'),
          dailyLimit: t('mail.accounts.dailyLimit', '单日发信上限（0 为不限）'),
        },
        Boolean(editing),
      ),
    [editing, t],
  );

  const accountUiSchema = useMemo(
    () => ({
      description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
      securityMode: {'ui:widget': 'SelectWidget'},
      authEnabled: {'ui:widget': 'Switch'},
      enabled: {'ui:widget': 'Switch'},
      defaultAccount: {'ui:widget': 'Switch'},
      password: {
        'ui:widget': 'password',
        'ui:placeholder': editing ? t('mail.accounts.passwordKeepHint', '编辑时留空则保留现有加密密码') : undefined,
        'ui:options': {autoComplete: 'new-password'},
      },
    }),
    [editing, t],
  );

  const testSchema = useMemo(
    () =>
      buildMailAccountTestSchema({
        sendTestMail: t('mail.accounts.sendTestMail', '同时发送真实测试邮件'),
        testRecipient: t('mail.accounts.testRecipient', '测试收件人邮箱'),
      }),
    [t],
  );

  const testUiSchema = useMemo(
    () => ({
      sendTestMail: {'ui:widget': 'Switch'},
      testRecipient: {
        'ui:disabled': !testFormData.sendTestMail,
      },
    }),
    [testFormData.sendTestMail],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<MailAccountView>>>(
    () => ({
      code: {
        width: 170,
        render: (value: unknown) =>
          typeof value === 'string' && value ? <Typography.Text code>{value}</Typography.Text> : '—',
      },
      name: {
        width: 190,
        render: (value: unknown, row: MailAccountView) => (
          <div>
            <Typography.Text strong>{typeof value === 'string' ? value : '—'}</Typography.Text>
            {row.description ? (
              <div>
                <Typography.Text type="secondary" ellipsis={{tooltip: row.description}} style={{maxWidth: 170}}>
                  {row.description}
                </Typography.Text>
              </div>
            ) : null}
          </div>
        ),
      },
      host: {
        width: 180,
      },
      port: {
        width: 100,
      },
      securityMode: {
        width: 120,
        render: (value: unknown) => {
          const mode = typeof value === 'string' ? value : '';
          return mode ? <Tag color={mode === 'NONE' ? 'default' : 'blue'}>{mode}</Tag> : '—';
        },
      },
      fromAddress: {
        width: 220,
        render: (value: unknown, row: MailAccountView) => (
          <div>
            <div>{typeof value === 'string' && value ? value : '—'}</div>
            {row.fromName ? <Typography.Text type="secondary">{row.fromName}</Typography.Text> : null}
          </div>
        ),
      },
      defaultAccount: {
        width: 110,
        render: (value: unknown) =>
          value === true ? (
            <Tag color="gold">{t('mail.accounts.defaultBadge', '默认账号')}</Tag>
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
      dailyLimit: {
        width: 130,
        render: (value: unknown) => (typeof value === 'number' ? value : 0),
      },
      lastTestStatus: {
        width: 180,
        render: (value: unknown, row: MailAccountView) => {
          const status = typeof value === 'string' ? value : null;
          if (!status && !row.lastTestedAt) {
            return <Typography.Text type="secondary">—</Typography.Text>;
          }
          const tone = mailTestStatusTone(status);
          const statusLabel =
            tone === 'success'
              ? t('status.success', '成功')
              : tone === 'error'
                ? t('status.failure', '失败')
                : status || '—';
          return (
            <Tooltip title={row.lastTestMessage || undefined}>
              <Space orientation="vertical" size={2}>
                <StatusTag label={statusLabel} tone={tone} />
                {row.lastTestedAt ? (
                  <Typography.Text type="secondary" style={{fontSize: 12}}>
                    {formatDateTime(row.lastTestedAt, locale)}
                  </Typography.Text>
                ) : null}
              </Space>
            </Tooltip>
          );
        },
      },
      lastTestedAt: {
        width: 170,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
      createdAt: {
        width: 170,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
      updatedAt: {
        width: 170,
        render: (value: unknown) => (typeof value === 'string' && value ? formatDateTime(value, locale) : '—'),
      },
    }),
    [locale, t],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => openCreate(),
      edit: (_keys: Key[], rows: MailAccountView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          openEdit(rows[0]);
        }
      },
      setDefault: (_keys: Key[], rows: MailAccountView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          void handleSetDefault(rows[0]);
        }
      },
      test: (_keys: Key[], rows: MailAccountView[]) => {
        if (rows.length === 1 && hasRecordIdentity(rows[0])) {
          openTest(rows[0]);
        }
      },
      delete: (_keys: Key[], rows: MailAccountView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0])
        ) {
          setDeleting(structuredClone(rows[0]));
        }
      },
    }),
    [handleSetDefault, hasActiveOverlay, openCreate, openEdit, openTest, operation],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: MailAccountView[]) => {
      if (hasActiveOverlay || busy || !operation.selected) {
        return true;
      }
      if (button.key === 'setDefault') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]) || rows[0].defaultAccount || !rows[0].enabled;
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<MailAccountView>
        baseUrl={pageBaseUrl}
        name={baseConfig.name}
        storageKey="system.mail-accounts"
        i18nNamespaces={baseConfig.i18nNamespaces}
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
        rootClassName="mail-account-editor-drawer"
        placement="right"
        defaultWidth={640}
        open={editorOpen}
        locked={saving}
        title={editing ? t('mail.accounts.edit', '编辑发信账号') : t('mail.accounts.add', '新增发信账号')}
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
            key={editing?.id ?? 'new-mail-account'}
            ref={editorFormRef}
            hideSubmit
            i18nNamespaces={['mail', 'common']}
            schema={accountSchema}
            uiSchema={accountUiSchema}
            formData={formData}
            disabled={saving}
            onChange={(event) => {
              setFormData((event.formData ?? defaultMailAccountFormValues()) as MailAccountFormValues);
            }}
            onSubmit={(event) => {
              void handleSave(event.formData as MailAccountFormValues);
            }}
          />
        ) : null}
      </ResourceDrawer>

      <ResourceDrawer
        rootClassName="mail-account-test-drawer"
        placement="right"
        defaultWidth={560}
        open={Boolean(testing)}
        locked={testingBusy}
        title={
          testing
            ? `${t('mail.accounts.testModalTitle', '测试发信账号')} · ${testing.name} (${testing.code})`
            : t('mail.accounts.testModalTitle', '测试发信账号')
        }
        onClose={closeTest}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'close',
                sort: 1,
                text: t('close', '关闭'),
                disabled: testingBusy,
                onClick: closeTest,
              },
              {
                key: 'runTest',
                sort: 2,
                type: 'primary',
                icon: 'ApiOutlined',
                text: t('mail.accounts.test', '连接测试'),
                loading: testingBusy,
                onClick: () => {
                  testFormRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {testing ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Typography.Text type="secondary">
              {`${testing.host}:${testing.port} · ${testing.securityMode} · ${testing.fromAddress}`}
            </Typography.Text>
            <SForm
              key={testing.id}
              ref={testFormRef}
              hideSubmit
              i18nNamespaces={['mail', 'common']}
              schema={testSchema}
              uiSchema={testUiSchema}
              formData={testFormData}
              disabled={testingBusy}
              onChange={(event) => {
                setTestFormData((event.formData ?? {sendTestMail: false}) as MailAccountTestFormValues);
              }}
              onSubmit={(event) => {
                void handleRunTest(event.formData as MailAccountTestFormValues);
              }}
            />
            {testResult ? (
              <Alert
                type={testResult.success ? 'success' : 'error'}
                showIcon
                title={
                  testResult.success
                    ? t('mail.accounts.testSuccess', '发信账号测试通过')
                    : t('mail.accounts.testFailed', '发信账号测试失败')
                }
                description={
                  <div>
                    <div>{testResult.message}</div>
                    {testResult.testedAt ? (
                      <Typography.Text type="secondary" style={{fontSize: 12}}>
                        {formatDateTime(testResult.testedAt, locale)}
                      </Typography.Text>
                    ) : null}
                  </div>
                }
              />
            ) : null}
            {testError ? <Alert type="error" showIcon title={testError} /> : null}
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
                text: t('mail.accounts.delete', '删除'),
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
            {t('mail.accounts.confirmDelete', '确认删除发信账号“{name}”({code}) 吗？', {
              name: deleting.name,
              code: deleting.code,
            })}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function MailAccountsPage() {
  return <MailAccountsView key={JSON.stringify(useQueryScope())} />;
}
