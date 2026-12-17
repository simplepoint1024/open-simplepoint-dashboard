import '@testing-library/jest-dom/vitest';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import MailAccountsPage from './index';
import {
  buildMailAccountSchema,
  buildMailAccountTestSchema,
  defaultMailAccountFormValues,
  defaultPortForSecurityMode,
  enrichMailAccountTableSchema,
  type MailAccountView,
  mailTestStatusTone,
  toMailAccountFormValues,
  toMailAccountTestPayload,
  toMailAccountUpsertPayload,
} from './model';

vi.mock('@simplepoint/components/SForm/Lazy', async () => import('@simplepoint/components/SForm'));

vi.mock('@simplepoint/shared/api/methods', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  };
});

vi.mock('@simplepoint/shared/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/client')>();
  return {
    ...actual,
    request: vi.fn(),
  };
});

const mockedGet = vi.mocked(apiMethods.get);
const mockedPost = vi.mocked(apiMethods.post);
const mockedPut = vi.mocked(apiMethods.put);
const mockedRequest = vi.mocked(apiClient.request);

const sampleAccounts: MailAccountView[] = [
  {
    id: 'acc-1',
    code: 'primary-smtp',
    name: 'Primary SMTP',
    description: 'Platform default SMTP relay',
    protocol: 'SMTP',
    host: 'smtp.example.com',
    port: 587,
    username: 'noreply@example.com',
    hasPassword: true,
    fromAddress: 'noreply@example.com',
    fromName: 'SimplePoint',
    replyTo: 'support@example.com',
    securityMode: 'STARTTLS',
    authEnabled: true,
    enabled: true,
    defaultAccount: true,
    dailyLimit: 1000,
    lastTestStatus: 'SUCCESS',
    lastTestMessage: 'SMTP handshake OK',
    lastTestedAt: '2026-12-16T08:00:00Z',
    updatedAt: '2026-12-16T08:00:00Z',
  },
  {
    id: 'acc-2',
    code: 'backup-smtp',
    name: 'Backup Relay',
    description: 'Secondary failover',
    protocol: 'SMTP',
    host: 'backup.example.com',
    port: 465,
    username: 'backup@example.com',
    hasPassword: true,
    fromAddress: 'backup@example.com',
    fromName: 'Backup Mailer',
    replyTo: null,
    securityMode: 'SSL',
    authEnabled: true,
    enabled: true,
    defaultAccount: false,
    dailyLimit: 0,
    lastTestStatus: 'FAILED',
    lastTestMessage: 'Authentication failed',
    lastTestedAt: '2026-12-15T12:30:00Z',
    updatedAt: '2026-12-15T12:30:00Z',
  },
];

const accountPageSchema = {
  schema: {
    type: 'object',
    properties: {
      code: {type: 'string', title: '账号编码', 'x-order': 1, 'x-ui': {'x-list-visible': true}},
      name: {type: 'string', title: '账号名称', 'x-order': 2, 'x-ui': {'x-list-visible': true}},
      host: {type: 'string', title: 'SMTP 主机', 'x-order': 3, 'x-ui': {'x-list-visible': true}},
      port: {type: 'integer', title: 'SMTP 端口', 'x-order': 4, 'x-ui': {'x-list-visible': true}},
      securityMode: {
        type: 'string',
        title: '传输加密方式',
        enum: ['STARTTLS', 'SSL', 'NONE'],
        'x-order': 5,
        'x-ui': {'x-list-visible': true},
      },
      fromAddress: {type: 'string', title: '发件人邮箱', 'x-order': 6, 'x-ui': {'x-list-visible': true}},
      defaultAccount: {type: 'boolean', title: '默认账号', 'x-order': 7, 'x-ui': {'x-list-visible': true}},
      enabled: {type: 'boolean', title: '启用状态', 'x-order': 8, 'x-ui': {'x-list-visible': true}},
      dailyLimit: {type: 'integer', title: '单日发信上限', 'x-order': 9, 'x-ui': {'x-list-visible': true}},
      lastTestStatus: {
        type: 'string',
        title: '最近测试结果',
        enum: ['SUCCESS', 'FAILED'],
        'x-order': 10,
        'x-ui': {'x-list-visible': true},
      },
    },
    'x-query': {
      version: 1,
      fields: {
        code: {operators: ['like', 'equals'], sortable: true, javaType: 'String'},
        securityMode: {operators: ['equals', 'in'], sortable: true, javaType: 'MailSecurityMode'},
        lastTestStatus: {operators: ['equals', 'in'], sortable: true, javaType: 'String'},
      },
      relations: [],
      maxNodes: 32,
      maxDepth: 4,
      maxSort: 3,
      maxPageSize: 500,
    },
  },
  buttons: [
    {
      key: 'add',
      title: '新增发信账号',
      icon: 'PlusCircleOutlined',
      sort: 0,
      argumentMinSize: 0,
      argumentMaxSize: 0,
      type: 'primary',
    },
    {key: 'edit', title: '编辑发信账号', icon: 'EditOutlined', sort: 1, argumentMinSize: 1, argumentMaxSize: 1},
    {key: 'setDefault', title: '设为默认', icon: 'StarOutlined', sort: 2, argumentMinSize: 1, argumentMaxSize: 1},
    {key: 'test', title: '连接测试', icon: 'ApiOutlined', sort: 3, argumentMinSize: 1, argumentMaxSize: 1},
    {
      key: 'delete',
      title: '删除',
      icon: 'MinusCircleOutlined',
      sort: 4,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      danger: true,
    },
  ],
};

function installTestI18n(): () => void {
  const previous = window.spI18n;
  const i18n: I18nLike = {
    locale: 'zh-CN',
    messages: {},
    t: createTranslator({}),
    setLocale: () => undefined,
    ensure: async () => undefined,
  };
  window.spI18n = i18n;
  window.dispatchEvent(new Event('sp-i18n-updated'));
  return () => {
    window.spI18n = previous;
    window.dispatchEvent(new Event('sp-i18n-updated'));
  };
}

function renderView(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {retry: false, gcTime: 0},
      mutations: {retry: false},
    },
  });
  function Wrapper({children}: {children: ReactNode}) {
    return (
      <ConfigProvider theme={{hashed: false}}>
        <AntApp>
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        </AntApp>
      </ConfigProvider>
    );
  }
  return render(ui, {wrapper: Wrapper});
}

describe('MailAccounts model', () => {
  it('resolves default ports, status tones, table schema options, and payload transformations', () => {
    expect(defaultPortForSecurityMode('STARTTLS')).toBe(587);
    expect(defaultPortForSecurityMode('SSL')).toBe(465);
    expect(defaultPortForSecurityMode('NONE')).toBe(25);

    expect(mailTestStatusTone('SUCCESS')).toBe('success');
    expect(mailTestStatusTone('FAILED')).toBe('error');
    expect(mailTestStatusTone(null)).toBe('neutral');

    const defaults = defaultMailAccountFormValues();
    expect(defaults.port).toBe(587);
    expect(defaults.securityMode).toBe('STARTTLS');
    expect(defaults.enabled).toBe(true);

    const editValues = toMailAccountFormValues(sampleAccounts[0]);
    expect(editValues.password).toBe('');
    const editPayload = toMailAccountUpsertPayload(editValues, true);
    expect(editPayload.code).toBe('primary-smtp');
    expect('password' in editPayload).toBe(false);

    const createPayload = toMailAccountUpsertPayload(
      {...editValues, code: ' new-code ', password: ' secret-123 ', dailyLimit: -5},
      false,
    );
    expect(createPayload.code).toBe('new-code');
    expect(createPayload.password).toBe('secret-123');
    expect(createPayload.dailyLimit).toBe(0);

    expect(toMailAccountTestPayload({sendTestMail: false, testRecipient: 'a@b.com'})).toEqual({
      sendTestMail: false,
    });
    expect(toMailAccountTestPayload({sendTestMail: true, testRecipient: ' qa@example.com '})).toEqual({
      sendTestMail: true,
      testRecipient: 'qa@example.com',
    });

    const enriched = enrichMailAccountTableSchema(
      {
        type: 'object',
        properties: {
          securityMode: {type: 'string', enum: ['STARTTLS', 'SSL', 'NONE']},
          lastTestStatus: {type: 'string', enum: ['SUCCESS', 'FAILED']},
        },
      },
      {success: '成功', failure: '失败'},
    );
    expect(enriched.properties?.securityMode?.oneOf).toHaveLength(3);
    expect(enriched.properties?.lastTestStatus?.oneOf).toEqual([
      {const: 'SUCCESS', title: '成功'},
      {const: 'FAILED', title: '失败'},
    ]);

    const schema = buildMailAccountSchema(
      {
        code: 'Code',
        name: 'Name',
        description: 'Desc',
        protocol: 'Protocol',
        host: 'Host',
        port: 'Port',
        securityMode: 'Security',
        authEnabled: 'Auth',
        username: 'User',
        password: 'Password',
        passwordKeepHint: 'Keep existing',
        fromAddress: 'From',
        fromName: 'From Name',
        replyTo: 'Reply',
        enabled: 'Enabled',
        defaultAccount: 'Default',
        dailyLimit: 'Limit',
      },
      true,
    );
    expect((schema.properties?.password as {description?: string})?.description).toBe('Keep existing');
    const testSchema = buildMailAccountTestSchema({sendTestMail: 'Send', testRecipient: 'Recipient'});
    expect(testSchema.allOf).toHaveLength(1);
  });
});

describe('MailAccountsPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/system/mail/accounts/page/schema') {
        return accountPageSchema;
      }
      if (url === '/common/system/mail/accounts/page') {
        return {
          content: sampleAccounts,
          page: {size: 50, totalElements: sampleAccounts.length, totalPages: 1, number: 0},
        };
      }
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleAccounts[1]);
    mockedPut.mockResolvedValue(sampleAccounts[0]);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders pure SimpleTable from /page and /page/schema without page heading chrome', async () => {
    renderView(<MailAccountsPage />);

    expect(await screen.findByText('primary-smtp')).toBeInTheDocument();
    expect(screen.getByText('Primary SMTP')).toBeInTheDocument();
    expect(screen.getByText('smtp.example.com')).toBeInTheDocument();
    expect(screen.getByText('STARTTLS')).toBeInTheDocument();
    expect(screen.getByText('backup.example.com')).toBeInTheDocument();
    expect(screen.getByText('SSL')).toBeInTheDocument();
    expect(screen.getByText('成功')).toBeInTheDocument();
    expect(screen.getByText('失败')).toBeInTheDocument();
    expect(screen.queryByRole('heading')).not.toBeInTheDocument();
  });

  it('sets default account and deletes account with confirmation modal', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);

    await screen.findByText('backup-smtp');
    const backupRow = screen.getByText('backup-smtp').closest('tr') as HTMLElement;
    const primaryRow = screen.getByText('primary-smtp').closest('tr') as HTMLElement;

    expect(within(primaryRow).getByRole('button', {name: /设为默认/})).toBeDisabled();
    await user.click(within(backupRow).getByRole('button', {name: /设为默认/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-2/default',
        {},
        expect.objectContaining({notifyOnError: false}),
      );
    });

    await user.click(within(backupRow).getByRole('button', {name: /删除/}));
    const dialog = await screen.findByRole('dialog');
    expect(dialog).toHaveTextContent('Backup Relay');
    await user.click(within(dialog).getByRole('button', {name: /删除/}));

    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-2',
        expect.objectContaining({method: 'DELETE'}),
      );
    });
  });

  it('creates an account through ResourceDrawer + SForm', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);
    await screen.findByText('primary-smtp');

    await user.click(screen.getByRole('button', {name: /新增发信账号/}));
    const drawer = await screen.findByRole('dialog');

    fireEvent.change(await within(drawer).findByLabelText(/账号编码/), {target: {value: 'marketing-smtp'}});
    fireEvent.change(within(drawer).getByLabelText(/账号名称/), {target: {value: 'Marketing Mailer'}});
    fireEvent.change(within(drawer).getByLabelText(/SMTP 主机/), {target: {value: 'mail.marketing.example'}});
    fireEvent.change(within(drawer).getByLabelText(/发件人邮箱/), {target: {value: 'news@marketing.example'}});
    await user.click(within(drawer).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mail/accounts',
        expect.objectContaining({
          code: 'marketing-smtp',
          name: 'Marketing Mailer',
          host: 'mail.marketing.example',
          fromAddress: 'news@marketing.example',
        }),
        expect.objectContaining({notifyOnError: false}),
      );
    });
  }, 15_000);

  it('edits an account through ResourceDrawer + SForm without resending password', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);
    await screen.findByText('primary-smtp');

    const primaryRow = screen.getByText('primary-smtp').closest('tr') as HTMLElement;
    await user.click(within(primaryRow).getByRole('button', {name: /编辑发信账号/}));
    const editDrawer = await screen.findByRole('dialog');
    fireEvent.change(await within(editDrawer).findByLabelText(/账号名称/), {
      target: {value: 'Primary Updated'},
    });
    await user.click(within(editDrawer).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-1',
        expect.objectContaining({code: 'primary-smtp', name: 'Primary Updated'}),
        expect.objectContaining({notifyOnError: false}),
      );
    });
    const lastPutPayload = mockedPut.mock.calls[mockedPut.mock.calls.length - 1]?.[1] as Record<string, unknown>;
    expect('password' in lastPutPayload).toBe(false);
  }, 15_000);

  it('runs connectivity test inside ResourceDrawer + SForm and shows diagnostics', async () => {
    const user = userEvent.setup();
    mockedPost.mockResolvedValueOnce({
      success: true,
      message: 'Connected to smtp.example.com:587 cleanly',
      messageId: null,
      testedAt: '2026-12-16T10:00:00Z',
    });

    renderView(<MailAccountsPage />);
    await screen.findByText('primary-smtp');

    const primaryRow = screen.getByText('primary-smtp').closest('tr') as HTMLElement;
    await user.click(within(primaryRow).getByRole('button', {name: /连接测试/}));

    const drawer = await screen.findByRole('dialog');
    await within(drawer).findByLabelText(/同时发送真实测试邮件/);
    await user.click(within(drawer).getByRole('button', {name: /连接测试/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-1/test',
        {sendTestMail: false},
        expect.objectContaining({notifyOnError: false}),
      );
    });
    expect(await within(drawer).findByText('Connected to smtp.example.com:587 cleanly')).toBeInTheDocument();

    mockedPost.mockRejectedValueOnce(new Error('SMTP timeout'));
    await user.click(within(drawer).getByRole('button', {name: /连接测试/}));
    expect(await within(drawer).findByText('SMTP timeout')).toBeInTheDocument();
  }, 15_000);
});
