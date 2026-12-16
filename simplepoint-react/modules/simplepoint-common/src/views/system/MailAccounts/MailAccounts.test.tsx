import '@testing-library/jest-dom/vitest';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import MailAccountsPage from './index';
import {
  buildMailAccountSchema,
  buildMailAccountTestSchema,
  defaultMailAccountFormValues,
  defaultPortForSecurityMode,
  mailTestStatusTone,
  toMailAccountFormValues,
  toMailAccountTestPayload,
  toMailAccountUpsertPayload,
  type MailAccountView,
} from './model';

vi.mock('@simplepoint/components/SForm/Lazy', async () => import('@simplepoint/components/SForm'));

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  };
});

vi.mock('@simplepoint/shared/api/client', async importOriginal => {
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
  },
];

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

async function findDialogByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find(dialog => {
      const text = dialog.querySelector('.ant-modal-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

describe('MailAccounts model', () => {
  it('resolves default ports, status tones, and form payload transformations', () => {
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
    mockedGet.mockImplementation(async url => {
      if (url === '/common/system/mail/accounts') {
        return sampleAccounts;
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

  it('renders SMTP accounts list with default badge, endpoint info, and test statuses', async () => {
    renderView(<MailAccountsPage />);

    expect(await screen.findByText('primary-smtp')).toBeInTheDocument();
    expect(screen.getByText('Primary SMTP')).toBeInTheDocument();
    expect(screen.getByText('默认账号')).toBeInTheDocument();
    expect(screen.getByText('smtp.example.com:587')).toBeInTheDocument();
    expect(screen.getByText('STARTTLS')).toBeInTheDocument();
    expect(screen.getByText('backup.example.com:465')).toBeInTheDocument();
    expect(screen.getByText('SSL')).toBeInTheDocument();
    expect(screen.getByText('成功')).toBeInTheDocument();
    expect(screen.getByText('失败')).toBeInTheDocument();
  });

  it('shows error alert when loading accounts fails', async () => {
    mockedGet.mockImplementation(async url => {
      if (url === '/common/system/mail/accounts') {
        throw new Error('Backend unavailable');
      }
      return undefined;
    });

    renderView(<MailAccountsPage />);

    expect(await screen.findByText('Backend unavailable')).toBeInTheDocument();
  });

  it('sets default account and deletes account with confirmation modal', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);

    await screen.findByText('backup-smtp');
    const backupRow = screen.getByText('backup-smtp').closest('tr');
    expect(backupRow).not.toBeNull();

    const setDefaultBtn = within(backupRow as HTMLElement).getByRole('button', {name: /设为默认/});
    expect(setDefaultBtn).toBeEnabled();
    await user.click(setDefaultBtn);

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/system/mail/accounts/acc-2/default', {});
    });

    const deleteBtn = within(backupRow as HTMLElement).getByRole('button', {name: /删除/});
    await user.click(deleteBtn);

    const dialog = await screen.findByRole('dialog');
    expect(dialog).toHaveTextContent('Backup Relay');
    const confirmDelete = within(dialog).getByRole('button', {name: /删除/});
    await user.click(confirmDelete);

    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith('/common/system/mail/accounts/acc-2', {method: 'DELETE'});
    });
  });

  it('creates a new SMTP account and edits an existing account through SForm modal', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);
    await screen.findByText('primary-smtp');

    await user.click(screen.getByRole('button', {name: /新增发信账号/}));
    const dialog = await screen.findByRole('dialog');

    const codeInput = await within(dialog).findByLabelText(/账号编码/);
    const nameInput = within(dialog).getByLabelText(/账号名称/);
    const hostInput = within(dialog).getByLabelText(/SMTP 主机/);
    const fromInput = within(dialog).getByLabelText(/发件人邮箱/);

    fireEvent.change(codeInput, {target: {value: 'marketing-smtp'}});
    fireEvent.change(nameInput, {target: {value: 'Marketing Mailer'}});
    fireEvent.change(hostInput, {target: {value: 'mail.marketing.example'}});
    fireEvent.change(fromInput, {target: {value: 'news@marketing.example'}});

    const saveBtn = within(dialog).getByRole('button', {name: /确\s*定/});
    await user.click(saveBtn);

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mail/accounts',
        expect.objectContaining({
          code: 'marketing-smtp',
          name: 'Marketing Mailer',
          host: 'mail.marketing.example',
          fromAddress: 'news@marketing.example',
          port: 587,
          securityMode: 'STARTTLS',
        }),
      );
    });

    // Edit existing account and keep password blank
    const primaryRow = screen.getByText('primary-smtp').closest('tr');
    await user.click(within(primaryRow as HTMLElement).getByRole('button', {name: /编辑发信账号/}));
    const editDialog = await screen.findByRole('dialog');
    const editNameInput = await within(editDialog).findByLabelText(/账号名称/);
    fireEvent.change(editNameInput, {target: {value: 'Primary Updated'}});
    await user.click(within(editDialog).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-1',
        expect.objectContaining({
          code: 'primary-smtp',
          name: 'Primary Updated',
        }),
      );
    });
    const lastPutPayload = mockedPut.mock.calls[mockedPut.mock.calls.length - 1]?.[1] as Record<string, unknown>;
    expect('password' in lastPutPayload).toBe(false);
  });

  it('runs connectivity test and renders diagnostic success and failure alerts', async () => {
    const user = userEvent.setup();
    mockedPost.mockResolvedValueOnce({
      success: true,
      message: 'Connected to smtp.example.com:587 cleanly',
      messageId: null,
      testedAt: '2026-12-16T10:00:00Z',
    });

    renderView(<MailAccountsPage />);
    await screen.findByText('primary-smtp');

    const primaryRow = screen.getByText('primary-smtp').closest('tr');
    await user.click(within(primaryRow as HTMLElement).getByRole('button', {name: /连接测试/}));

    const dialog = await screen.findByRole('dialog');
    await within(dialog).findByLabelText(/同时发送真实测试邮件/);
    await user.click(within(dialog).getByRole('button', {name: /连接测试/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mail/accounts/acc-1/test',
        {sendTestMail: false},
        {notifyOnError: false},
      );
    });
    expect(await within(dialog).findByText('Connected to smtp.example.com:587 cleanly')).toBeInTheDocument();

    // Test failure feedback
    mockedPost.mockResolvedValueOnce({
      success: false,
      message: '535 Authentication credentials invalid',
      messageId: null,
      testedAt: '2026-12-16T10:01:00Z',
    });
    await user.click(within(dialog).getByRole('button', {name: /连接测试/}));
    expect(await within(dialog).findByText('535 Authentication credentials invalid')).toBeInTheDocument();

    // Test thrown error feedback and closing modal
    mockedPost.mockRejectedValueOnce(new Error('SMTP timeout'));
    await user.click(within(dialog).getByRole('button', {name: /连接测试/}));
    expect(await within(dialog).findByText('SMTP timeout')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', {name: /关\s*闭/}));
  });

  it('handles refresh, modal cancellations, and API errors gracefully', async () => {
    const user = userEvent.setup();
    renderView(<MailAccountsPage />);
    await screen.findByText('backup-smtp');

    // Refresh toolbar action
    await user.click(screen.getByRole('button', {name: /刷\s*新/}));
    await waitFor(() => {
      expect(mockedGet.mock.calls.filter(c => c[0] === '/common/system/mail/accounts').length).toBeGreaterThanOrEqual(2);
    });

    // Open create modal then cancel
    await user.click(screen.getByRole('button', {name: /新增发信账号/}));
    const createDialog = await findDialogByTitle('新增发信账号');
    await user.click(within(createDialog).getByRole('button', {name: /取\s*消/}));

    // Save error path
    mockedPost.mockRejectedValueOnce(new Error('Duplicate code'));
    await user.click(screen.getByRole('button', {name: /新增发信账号/}));
    const retryDialog = await findDialogByTitle('新增发信账号');
    fireEvent.change(await within(retryDialog).findByLabelText(/账号编码/), {target: {value: 'dup-code'}});
    fireEvent.change(within(retryDialog).getByLabelText(/账号名称/), {target: {value: 'Dup'}});
    fireEvent.change(within(retryDialog).getByLabelText(/SMTP 主机/), {target: {value: 'smtp.dup.com'}});
    fireEvent.change(within(retryDialog).getByLabelText(/发件人邮箱/), {target: {value: 'a@dup.com'}});
    await user.click(within(retryDialog).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/system/mail/accounts', expect.objectContaining({code: 'dup-code'}));
    });
    await user.click(within(retryDialog).getByRole('button', {name: /取\s*消/}));

    // Set default & delete error paths + cancel delete modal
    mockedPost.mockRejectedValueOnce(new Error('Cannot set default'));
    const backupRow = screen.getByText('backup-smtp').closest('tr') as HTMLElement;
    await user.click(within(backupRow).getByRole('button', {name: /设为默认/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/system/mail/accounts/acc-2/default', {});
    });

    mockedRequest.mockRejectedValueOnce(new Error('Delete rejected'));
    await user.click(within(backupRow).getByRole('button', {name: /删除/}));
    const delDialog = await findDialogByTitle('确认删除');
    await user.click(within(delDialog).getByRole('button', {name: /删除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith('/common/system/mail/accounts/acc-2', {method: 'DELETE'});
    });
    await user.click(within(delDialog).getByRole('button', {name: /取\s*消/}));
  }, 15_000);
});
