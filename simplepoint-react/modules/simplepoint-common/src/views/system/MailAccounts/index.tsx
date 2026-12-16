import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {MailOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App, Modal, Space, Tag, Tooltip, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import api from '../../../api';
import {
  buildMailAccountSchema,
  buildMailAccountTestSchema,
  defaultMailAccountFormValues,
  mailTestStatusTone,
  toMailAccountFormValues,
  toMailAccountTestPayload,
  toMailAccountUpsertPayload,
  type MailAccountFormValues,
  type MailAccountTestFormValues,
  type MailAccountTestResult,
  type MailAccountView,
} from './model';

const baseConfig = api['system.mail-accounts'];

function MailAccountsView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const accountsQuery = useData(
    [baseConfig.baseUrl, 'list'],
    ({signal}) => get<MailAccountView[]>(baseConfig.baseUrl, undefined, {signal}),
    {retry: false},
  );

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MailAccountView | null>(null);
  const [formData, setFormData] = useState<MailAccountFormValues>(defaultMailAccountFormValues);
  const [saving, setSaving] = useState(false);
  const editorFormRef = useRef<SFormHandle>(null);

  const [testing, setTesting] = useState<MailAccountView | null>(null);
  const [testFormData, setTestFormData] = useState<MailAccountTestFormValues>({sendTestMail: false, testRecipient: ''});
  const [testingBusy, setTestingBusy] = useState(false);
  const [testResult, setTestResult] = useState<MailAccountTestResult | null>(null);
  const [testError, setTestError] = useState<string | null>(null);
  const testFormRef = useRef<SFormHandle>(null);

  const [deleting, setDeleting] = useState<MailAccountView | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultMailAccountFormValues());
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: MailAccountView) => {
    setEditing(row);
    setFormData(toMailAccountFormValues(row));
    setEditorOpen(true);
  }, []);

  const closeEditor = useCallback(() => {
    if (saving) return;
    setEditorOpen(false);
    setEditing(null);
  }, [saving]);

  const openTest = useCallback((row: MailAccountView) => {
    setTesting(row);
    setTestFormData({sendTestMail: false, testRecipient: row.fromAddress || ''});
    setTestResult(null);
    setTestError(null);
  }, []);

  const closeTest = useCallback(() => {
    if (testingBusy) return;
    setTesting(null);
    setTestResult(null);
    setTestError(null);
  }, [testingBusy]);

  const handleSave = useCallback(async (values: MailAccountFormValues) => {
    if (saving) return;
    setSaving(true);
    try {
      const payload = toMailAccountUpsertPayload(values, Boolean(editing));
      if (editing) {
        await put<MailAccountView>(`${baseConfig.baseUrl}/${encodeURIComponent(editing.id)}`, payload);
      } else {
        await post<MailAccountView>(baseConfig.baseUrl, payload);
      }
      message.success(t('mail.accounts.saved', '发信账号已保存'));
      setEditorOpen(false);
      setEditing(null);
      void accountsQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
    } finally {
      setSaving(false);
    }
  }, [accountsQuery, editing, message, saving, t]);

  const handleSetDefault = useCallback(async (row: MailAccountView) => {
    if (busyId || row.defaultAccount || !row.enabled) return;
    setBusyId(row.id);
    try {
      await post<MailAccountView>(`${baseConfig.baseUrl}/${encodeURIComponent(row.id)}/default`, {});
      message.success(t('mail.accounts.defaultUpdated', '默认发信账号已更新'));
      void accountsQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
    } finally {
      setBusyId(null);
    }
  }, [accountsQuery, busyId, message, t]);

  const handleDelete = useCallback(async () => {
    if (!deleting || busyId) return;
    setBusyId(deleting.id);
    try {
      await request<void>(`${baseConfig.baseUrl}/${encodeURIComponent(deleting.id)}`, {method: 'DELETE'});
      message.success(t('mail.accounts.deleted', '发信账号已删除'));
      setDeleting(null);
      void accountsQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
    } finally {
      setBusyId(null);
    }
  }, [accountsQuery, busyId, deleting, message, t]);

  const handleRunTest = useCallback(async (values: MailAccountTestFormValues) => {
    if (!testing || testingBusy) return;
    setTestingBusy(true);
    setTestResult(null);
    setTestError(null);
    try {
      const payload = toMailAccountTestPayload(values);
      const result = await post<MailAccountTestResult>(
        `${baseConfig.baseUrl}/${encodeURIComponent(testing.id)}/test`,
        payload,
        {notifyOnError: false},
      );
      setTestResult(result);
      if (result.success) {
        message.success(t('mail.accounts.testSuccess', '发信账号测试通过'));
      } else {
        message.error(result.message || t('mail.accounts.testFailed', '发信账号测试失败'));
      }
      void accountsQuery.refetch();
    } catch (reason) {
      const msg = resolveApiErrorMessage(reason, t('mail.accounts.testFailed', '发信账号测试失败'));
      setTestError(msg);
      message.error(msg);
    } finally {
      setTestingBusy(false);
    }
  }, [accountsQuery, message, t, testing, testingBusy]);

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

  const columns = useMemo<ColumnsType<MailAccountView>>(
    () => [
      {
        title: t('mail.accounts.code', '账号编码'),
        dataIndex: 'code',
        key: 'code',
        width: 190,
        render: (code: string, row: MailAccountView) => (
          <Space size={6} wrap>
            <Typography.Text code>{code}</Typography.Text>
            {row.defaultAccount ? (
              <Tag color="gold">{t('mail.accounts.defaultBadge', '默认账号')}</Tag>
            ) : null}
          </Space>
        ),
      },
      {
        title: t('mail.accounts.name', '账号名称'),
        dataIndex: 'name',
        key: 'name',
        width: 190,
        render: (name: string, row: MailAccountView) => (
          <div>
            <Typography.Text strong>{name}</Typography.Text>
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
      {
        title: `${t('mail.accounts.host', 'SMTP 主机')} / ${t('mail.accounts.port', 'SMTP 端口')}`,
        key: 'endpoint',
        dataIndex: 'host',
        width: 240,
        render: (_value: string, row: MailAccountView) => (
          <Space size={6} wrap>
            <Typography.Text>{`${row.host}:${row.port}`}</Typography.Text>
            <Tag color={row.securityMode === 'NONE' ? 'default' : 'blue'}>{row.securityMode}</Tag>
          </Space>
        ),
      },
      {
        title: t('mail.accounts.fromAddress', '发件人邮箱'),
        dataIndex: 'fromAddress',
        key: 'fromAddress',
        width: 230,
        render: (fromAddress: string, row: MailAccountView) => (
          <div>
            <div>{fromAddress}</div>
            {row.fromName ? <Typography.Text type="secondary">{row.fromName}</Typography.Text> : null}
          </div>
        ),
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
        title: t('mail.accounts.dailyLimit', '单日发信上限（0 为不限）'),
        dataIndex: 'dailyLimit',
        key: 'dailyLimit',
        width: 120,
        render: (limit: number) => limit ?? 0,
      },
      {
        title: t('mail.accounts.lastTest', '最近测试结果'),
        dataIndex: 'lastTestStatus',
        key: 'lastTestStatus',
        width: 200,
        render: (status: string | null | undefined, row: MailAccountView) => {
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
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 310,
        fixed: 'right',
        render: (_value: unknown, row: MailAccountView) => (
          <TableActions<MailAccountView>
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonDisabled={button => {
              if (busyId === row.id) return true;
              if (button.key === 'setDefault') return row.defaultAccount || !row.enabled;
              return false;
            }}
            buttons={[
              {key: 'edit', sort: 1, icon: 'EditOutlined', text: t('mail.accounts.edit', '编辑发信账号')},
              {key: 'setDefault', sort: 2, icon: 'StarOutlined', text: t('mail.accounts.setDefault', '设为默认')},
              {key: 'test', sort: 3, icon: 'ExperimentOutlined', text: t('mail.accounts.test', '连接测试')},
              {key: 'delete', sort: 4, icon: 'DeleteOutlined', text: t('mail.accounts.delete', '删除'), danger: true},
            ]}
            onButtonEvents={{
              edit: () => openEdit(row),
              setDefault: () => {
                void handleSetDefault(row);
              },
              test: () => openTest(row),
              delete: () => setDeleting(row),
            }}
          />
        ),
      },
    ],
    [busyId, handleSetDefault, locale, openEdit, openTest, t],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <Space wrap style={{justifyContent: 'space-between', alignItems: 'flex-start', width: '100%'}}>
        <div>
          <Typography.Title level={4} style={{margin: 0}}>
            <Space size={8}>
              <MailOutlined />
              <span>{t('mail.accounts.title', '邮箱配置')}</span>
            </Space>
          </Typography.Title>
          <Typography.Text type="secondary">
            {t(
              'mail.accounts.subtitle',
              '维护平台级 SMTP 发信账号，指定唯一默认发信账号，支持按编码路由调用与连通性测试。',
            )}
          </Typography.Text>
        </div>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'add',
              sort: 1,
              type: 'primary',
              icon: 'PlusOutlined',
              text: t('mail.accounts.add', '新增发信账号'),
              onClick: openCreate,
            },
            {
              key: 'refresh',
              sort: 2,
              icon: 'ReloadOutlined',
              text: t('common.refresh', '刷新'),
              loading: accountsQuery.isFetching,
              onClick: () => {
                void accountsQuery.refetch();
              },
            },
          ]}
        />
      </Space>

      {accountsQuery.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(accountsQuery.error, t('table.loadFail', '加载失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<MailAccountView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="system.mail-accounts"
          columns={columns}
          dataSource={accountsQuery.data ?? []}
          loading={accountsQuery.isFetching}
          scroll={{x: 1360}}
        />
      </div>

      <Modal
        open={editorOpen}
        title={
          editing
            ? t('mail.accounts.edit', '编辑发信账号')
            : t('mail.accounts.add', '新增发信账号')
        }
        width={680}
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
            onChange={event => {
              setFormData((event.formData ?? defaultMailAccountFormValues()) as MailAccountFormValues);
            }}
            onSubmit={event => {
              void handleSave(event.formData as MailAccountFormValues);
            }}
          />
        ) : null}
      </Modal>

      <Modal
        open={Boolean(testing)}
        title={
          testing
            ? `${t('mail.accounts.testModalTitle', '测试发信账号')} · ${testing.name} (${testing.code})`
            : t('mail.accounts.testModalTitle', '测试发信账号')
        }
        width={560}
        destroyOnHidden
        mask={{closable: false}}
        closable={!testingBusy}
        keyboard={!testingBusy}
        onCancel={closeTest}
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
                icon: 'ExperimentOutlined',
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
              onChange={event => {
                setTestFormData((event.formData ?? {sendTestMail: false}) as MailAccountTestFormValues);
              }}
              onSubmit={event => {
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
      </Modal>

      <Modal
        open={Boolean(deleting)}
        title={t('table.confirmDeleteTitle', '确认删除')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!busyId}
        keyboard={!busyId}
        onCancel={() => {
          if (!busyId) setDeleting(null);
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
                disabled: Boolean(busyId),
                onClick: () => setDeleting(null),
              },
              {
                key: 'confirmDelete',
                sort: 2,
                type: 'primary',
                danger: true,
                icon: 'DeleteOutlined',
                text: t('mail.accounts.delete', '删除'),
                loading: Boolean(busyId),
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
