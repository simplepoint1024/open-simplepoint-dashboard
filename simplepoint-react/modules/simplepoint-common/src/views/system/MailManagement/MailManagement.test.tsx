import '@testing-library/jest-dom/vitest';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import MailManagementPage from './index';
import {
  buildPreviewRequest,
  buildSendRequest,
  defaultComposeFormValues,
  defaultTemplateFormValues,
  defaultTemplateVariablesJson,
  formatByteSize,
  mailScopeColor,
  mailStatusTone,
  parseJsonObject,
  parseRecipientList,
  parseStringHeadersJson,
  toTemplateFormValues,
  toTemplateUpsertPayload,
  type MailAccountOption,
  type MailMessagePageView,
  type MailMessageView,
  type MailStatisticsView,
  type MailTemplateView,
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

const sampleStats: MailStatisticsView = {
  totalCount: 42,
  sentCount: 38,
  failedCount: 3,
  pendingCount: 1,
  systemCount: 30,
  manualCount: 12,
  enabledAccountCount: 1,
  defaultAccountCode: 'primary-smtp',
  mailConfigured: true,
};

const sampleAccountOptions: MailAccountOption[] = [
  {
    id: 'acc-1',
    code: 'primary-smtp',
    name: 'Primary SMTP',
    fromAddress: 'noreply@example.com',
    fromName: 'SimplePoint',
    defaultAccount: true,
    enabled: true,
  },
];

const sampleMessages: MailMessageView[] = [
  {
    id: 'msg-1',
    scopeType: 'SYSTEM',
    accountCode: 'primary-smtp',
    sendSource: 'SYSTEM',
    triggerKey: 'auth.email_verify',
    templateCode: 'auth.verify',
    fromAddress: 'noreply@example.com',
    fromName: 'SimplePoint',
    to: ['alice@example.com'],
    cc: [],
    bcc: [],
    subject: 'Verify your email',
    htmlBody: '<h1>Welcome Alice</h1><p>Code: 123456</p>',
    textBody: 'Welcome Alice, Code: 123456',
    contentType: 'MULTIPART',
    attachments: [{storageObjectId: 'obj-1', fileName: 'guide.pdf', contentType: 'application/pdf', sizeBytes: 2048}],
    priority: 'HIGH',
    status: 'SENT',
    retryCount: 0,
    operatorName: 'System',
    sentAt: '2026-12-16T09:00:00Z',
    createdAt: '2026-12-16T08:59:58Z',
  },
  {
    id: 'msg-2',
    scopeType: 'TENANT',
    accountCode: 'primary-smtp',
    sendSource: 'MANUAL',
    fromAddress: 'noreply@example.com',
    to: ['bob@example.com'],
    cc: ['cc@example.com'],
    bcc: [],
    subject: 'Quarterly Report',
    htmlBody: '<p>Attached report</p>',
    textBody: 'Attached report',
    contentType: 'HTML',
    attachments: [],
    priority: 'NORMAL',
    status: 'FAILED',
    retryCount: 1,
    errorCode: 'SMTP_550',
    errorMessage: 'Mailbox unavailable',
    operatorName: 'Admin User',
    createdAt: '2026-12-16T09:10:00Z',
  },
];

const sampleTemplates: MailTemplateView[] = [
  {
    id: 'tpl-1',
    scopeType: 'SYSTEM',
    code: 'auth.verify',
    name: 'Email Verification',
    category: 'AUTH',
    description: 'Built-in verification code template',
    subjectTemplate: 'Your code is {{code}}',
    htmlBodyTemplate: '<p>Hello {{userName}}, code: <b>{{code}}</b></p>',
    textBodyTemplate: 'Hello {{userName}}, code: {{code}}',
    contentType: 'MULTIPART',
    preferredAccountCode: 'primary-smtp',
    variables: [
      {name: 'userName', label: 'User', required: true, exampleValue: 'Alice'},
      {name: 'code', label: 'Code', required: true, exampleValue: '654321'},
    ],
    builtIn: true,
    enabled: true,
    editable: false,
    deletable: false,
    updatedAt: '2026-12-15T10:00:00Z',
  },
  {
    id: 'tpl-2',
    scopeType: 'TENANT',
    code: 'custom.notice',
    name: 'Custom Notice',
    category: 'CUSTOM',
    description: 'Editable custom template',
    subjectTemplate: 'Notice: {{title}}',
    htmlBodyTemplate: '<p>{{body}}</p>',
    textBodyTemplate: '{{body}}',
    contentType: 'HTML',
    preferredAccountCode: null,
    variables: [{name: 'title', required: false, defaultValue: 'Update'}],
    builtIn: false,
    enabled: true,
    editable: true,
    deletable: true,
    updatedAt: '2026-12-16T07:00:00Z',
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

describe('MailManagement model', () => {
  it('parses recipients, JSON maps, sizes, tones, and payloads', () => {
    expect(parseRecipientList('a@b.com, b@b.com;\n a@b.com；c@b.com')).toEqual([
      'a@b.com',
      'b@b.com',
      'c@b.com',
    ]);
    expect(parseRecipientList('')).toEqual([]);

    expect(parseJsonObject('')).toEqual({ok: true, value: {}});
    expect(parseJsonObject('{"code": 123}')).toEqual({ok: true, value: {code: 123}});
    expect(parseJsonObject('[1,2]')).toEqual({ok: false});
    expect(parseJsonObject('{bad')).toEqual({ok: false});

    expect(parseStringHeadersJson('{"X-Test": 42}')).toEqual({ok: true, value: {'X-Test': '42'}});
    expect(parseStringHeadersJson('not-json')).toEqual({ok: false});

    expect(mailStatusTone('SENT')).toBe('success');
    expect(mailStatusTone('FAILED')).toBe('error');
    expect(mailStatusTone('SENDING')).toBe('processing');
    expect(mailStatusTone('PENDING')).toBe('warning');
    expect(mailStatusTone('CANCELLED')).toBe('neutral');

    expect(mailScopeColor('SYSTEM')).toBe('volcano');
    expect(mailScopeColor('PLATFORM')).toBe('geekblue');
    expect(mailScopeColor('TENANT')).toBe('cyan');

    expect(formatByteSize(512)).toBe('512 B');
    expect(formatByteSize(2048)).toBe('2.0 KB');
    expect(formatByteSize(2 * 1024 * 1024)).toBe('2.00 MB');
    expect(formatByteSize(null)).toBe('—');

    expect(defaultTemplateVariablesJson(sampleTemplates[0])).toContain('"userName": "Alice"');
    expect(defaultTemplateVariablesJson(null)).toBe('{}');

    const badPreview = buildPreviewRequest({...defaultComposeFormValues(), templateVariables: '{'});
    expect(badPreview).toEqual({ok: false, reason: 'invalidVariables'});

    const missingTo = buildSendRequest({...defaultComposeFormValues(), to: '  '}, []);
    expect(missingTo).toEqual({ok: false, reason: 'missingTo'});

    const validSend = buildSendRequest(
      {
        ...defaultComposeFormValues(),
        to: 'a@example.com, b@example.com',
        cc: 'c@example.com',
        subject: 'Hello',
        htmlBody: '<p>Hi</p>',
        customHeaders: '{"X-Env":"prod"}',
      },
      [{storageObjectId: 'obj-1', fileName: 'doc.txt', contentType: 'text/plain', sizeBytes: 10}],
    );
    expect(validSend.ok).toBe(true);
    if (validSend.ok) {
      expect(validSend.payload.to).toEqual(['a@example.com', 'b@example.com']);
      expect(validSend.payload.attachments).toHaveLength(1);
      expect(validSend.payload.customHeaders).toEqual({'X-Env': 'prod'});
    }

    const tplPayload = toTemplateUpsertPayload(toTemplateFormValues(sampleTemplates[1]));
    expect(tplPayload.code).toBe('custom.notice');
    expect(tplPayload.enabled).toBe(true);
    expect(defaultTemplateFormValues().category).toBe('CUSTOM');
  });
});

describe('MailManagementPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url, params) => {
      if (url === '/common/mail/messages/stats') return sampleStats;
      if (url === '/common/system/mail/accounts/options') return sampleAccountOptions;
      if (url === '/common/mail/templates') return sampleTemplates;
      if (url === '/common/mail/messages') {
        const query = params as Record<string, unknown> | undefined;
        const filtered = sampleMessages.filter(item => {
          if (query?.sendSource && item.sendSource !== query.sendSource) return false;
          if (query?.status && item.status !== query.status) return false;
          return true;
        });
        const pageView: MailMessagePageView = {
          content: filtered,
          page: 0,
          size: 50,
          totalElements: filtered.length,
          totalPages: 1,
        };
        return pageView;
      }
      if (url === '/common/mail/messages/msg-2') return sampleMessages[1];
      if (url === '/common/mail/messages/msg-1') return sampleMessages[0];
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleMessages[1]);
    mockedPut.mockResolvedValue(sampleTemplates[1]);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders stats summary, unconfigured warning when mailConfigured is false, and filters messages', async () => {
    const user = userEvent.setup();
    mockedGet.mockImplementationOnce(async url => {
      if (url === '/common/mail/messages/stats') {
        return {...sampleStats, mailConfigured: false, defaultAccountCode: null};
      }
      return undefined;
    });

    renderView(<MailManagementPage />);

    expect(await screen.findByText('Verify your email')).toBeInTheDocument();
    expect(screen.getByText('Quarterly Report')).toBeInTheDocument();
    expect(
      screen.getByText('系统尚未配置启用的 SMTP 发信账号，请联系系统管理员在“邮箱配置”中添加。'),
    ).toBeInTheDocument();

    // Filter by SYSTEM sendSource using Segmented
    await user.click(screen.getByText('系统发送', {selector: '.ant-segmented-item-label'}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/mail/messages',
        expect.objectContaining({sendSource: 'SYSTEM', page: 0}),
        expect.anything(),
      );
    });

    // Filter by status using Segmented, keyword search, and refresh
    await user.click(screen.getByText('发送失败', {selector: '.ant-segmented-item-label'}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/mail/messages',
        expect.objectContaining({status: 'FAILED', page: 0}),
        expect.anything(),
      );
    });

    const searchInput = screen.getByPlaceholderText('搜索主题、收件人、账号编码或业务标识');
    fireEvent.change(searchInput, {target: {value: 'Quarterly'}});
    fireEvent.keyDown(searchInput, {key: 'Enter', code: 'Enter'});
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/mail/messages',
        expect.objectContaining({keyword: 'Quarterly'}),
        expect.anything(),
      );
    });
    fireEvent.change(searchInput, {target: {value: ''}});

    await user.click(screen.getByRole('button', {name: /刷\s*新/}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith('/common/mail/messages/stats', undefined, expect.anything());
    });
  });

  it('inspects delivery detail in sandboxed iframe drawer and triggers resend', async () => {
    const user = userEvent.setup();
    renderView(<MailManagementPage />);

    await screen.findByText('Quarterly Report');
    const failedRow = screen.getByText('Quarterly Report').closest('tr');
    expect(failedRow).not.toBeNull();

    await user.click(within(failedRow as HTMLElement).getByRole('button', {name: /查看详情/}));

    const drawer = await screen.findByRole('dialog');
    expect(await within(drawer).findByText(/Mailbox unavailable/)).toBeInTheDocument();
    const iframe = drawer.querySelector('iframe');
    expect(iframe).not.toBeNull();
    expect(iframe).toHaveAttribute('sandbox', '');
    expect(iframe).toHaveAttribute('srcdoc', '<p>Attached report</p>');

    await user.click(within(drawer).getByRole('button', {name: /重新发送/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/mail/messages/msg-2/resend', {});
    });
  });

  it('composes email with live preview, attachment upload, and manual send', async () => {
    const user = userEvent.setup();
    mockedRequest.mockResolvedValueOnce({
      id: 'att-obj-1',
      originalFileName: 'invoice.pdf',
      contentType: 'application/pdf',
      contentLength: 4096,
    });
    mockedPost.mockImplementation(async url => {
      if (url === '/common/mail/messages/preview') {
        return {
          subject: 'Hello Preview',
          htmlBody: '<p>Rendered body</p>',
          textBody: 'Rendered plain text',
          contentType: 'HTML',
          resolvedAccountCode: 'primary-smtp',
          resolvedAccountName: 'Primary SMTP',
          resolvedFromAddress: 'noreply@example.com',
          resolvedFromName: 'SimplePoint',
          unresolvedVariables: ['orderId'],
          warnings: [],
        };
      }
      if (url === '/common/mail/messages/send') {
        return sampleMessages[1];
      }
      return undefined;
    });

    renderView(<MailManagementPage />);
    await screen.findByText('Verify your email');

    await user.click(screen.getByRole('button', {name: /写邮件/}));
    const dialog = await screen.findByRole('dialog');

    const toInput = await within(dialog).findByLabelText(/收件人/);
    const subjectInput = within(dialog).getByLabelText(/邮件主题/);
    const htmlInput = within(dialog).getByLabelText(/HTML 正文/);

    fireEvent.change(toInput, {target: {value: 'client@example.com'}});
    fireEvent.change(subjectInput, {target: {value: 'Hello Preview'}});
    fireEvent.change(htmlInput, {target: {value: '<p>Rendered body</p>'}});

    // Upload attachment
    const fileInput = dialog.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).not.toBeNull();
    const attachmentFile = new File(['%PDF-1.4'], 'invoice.pdf', {type: 'application/pdf'});
    await user.upload(fileInput, attachmentFile);

    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/object-storage/upload',
        expect.objectContaining({method: 'POST'}),
      );
    });
    expect(await within(dialog).findByText(/invoice\.pdf/)).toBeInTheDocument();

    // Live preview with invalid JSON first, then valid
    const varsInput = within(dialog).getByLabelText(/模板变量/);
    fireEvent.change(varsInput, {target: {value: '{bad-json'}});
    await user.click(within(dialog).getByRole('button', {name: /预览内容/}));
    expect(await within(dialog).findByText('JSON格式不正确')).toBeInTheDocument();

    fireEvent.change(varsInput, {target: {value: '{"user":"Bob"}'}});
    await user.click(within(dialog).getByRole('button', {name: /预览内容/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/messages/preview',
        expect.objectContaining({subject: 'Hello Preview', templateVariables: {user: 'Bob'}}),
      );
    });
    expect(await within(dialog).findByText(/orderId/)).toBeInTheDocument();
    const previewIframe = dialog.querySelector('iframe');
    expect(previewIframe).not.toBeNull();
    expect(previewIframe).toHaveAttribute('sandbox', '');
    expect(previewIframe).toHaveAttribute('srcdoc', '<p>Rendered body</p>');

    // Send email
    await user.click(within(dialog).getByRole('button', {name: /立即发送/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/messages/send',
        expect.objectContaining({
          to: ['client@example.com'],
          subject: 'Hello Preview',
          attachments: [
            expect.objectContaining({
              storageObjectId: 'att-obj-1',
              fileName: 'invoice.pdf',
            }),
          ],
        }),
      );
    });

    // Open compose again, test upload error, send error, and cancel
    mockedRequest.mockRejectedValueOnce(new Error('Storage full'));
    await user.click(screen.getByRole('button', {name: /写邮件/}));
    const secondDialog = await findDialogByTitle('撰稿并发送邮件');
    const secondFileInput = secondDialog.querySelector('input[type="file"]') as HTMLInputElement;
    await user.upload(secondFileInput, attachmentFile);
    expect(await within(secondDialog).findByText('Storage full')).toBeInTheDocument();
    await user.click(within(secondDialog).getByRole('button', {name: /取\s*消/}));
  }, 15_000);

  it('switches to templates tab, previews built-in template, creates and deletes custom template', async () => {
    const user = userEvent.setup();
    mockedPost.mockImplementation(async url => {
      if (url === '/common/mail/templates/preview') {
        return {
          subject: 'Your code is 654321',
          htmlBody: '<p>Hello Alice, code: <b>654321</b></p>',
          textBody: 'Hello Alice, code: 654321',
          contentType: 'MULTIPART',
          resolvedAccountCode: 'primary-smtp',
          resolvedFromAddress: 'noreply@example.com',
          unresolvedVariables: [],
          warnings: [],
        };
      }
      return sampleTemplates[1];
    });

    renderView(<MailManagementPage />);
    await screen.findByText('Verify your email');

    await user.click(screen.getByRole('tab', {name: '邮件模板'}));
    expect(await screen.findByText('auth.verify')).toBeInTheDocument();
    expect(screen.getByText('custom.notice')).toBeInTheDocument();

    // Built-in template delete is disabled, preview works
    const builtInRow = screen.getByText('auth.verify').closest('tr') as HTMLElement;
    expect(within(builtInRow).getByRole('button', {name: /删除/})).toBeDisabled();
    await user.click(within(builtInRow).getByRole('button', {name: /预览模板/}));

    const previewModal = await screen.findByRole('dialog');
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/templates/preview',
        expect.objectContaining({templateId: 'tpl-1', templateCode: 'auth.verify'}),
      );
    });
    expect(await within(previewModal).findByText('Your code is 654321')).toBeInTheDocument();
    // Test invalid JSON in template preview and re-run preview
    const previewVarsInput = within(previewModal).getByLabelText(/模板变量/);
    fireEvent.change(previewVarsInput, {target: {value: '{bad'}});
    await user.click(within(previewModal).getByRole('button', {name: /预览内容/}));
    expect(await within(previewModal).findByText('JSON格式不正确')).toBeInTheDocument();
    await user.click(within(previewModal).getByRole('button', {name: /关\s*闭/}));

    // Edit custom template
    const customRow = screen.getByText('custom.notice').closest('tr') as HTMLElement;
    await user.click(within(customRow).getByRole('button', {name: /编辑模板/}));
    const editDialog = await findDialogByTitle('编辑模板');
    fireEvent.change(await within(editDialog).findByLabelText(/账号名称/), {target: {value: 'Custom Notice V2'}});
    await user.click(within(editDialog).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/mail/templates/tpl-2',
        expect.objectContaining({name: 'Custom Notice V2'}),
      );
    });

    // Search and refresh templates
    const tplSearch = screen.getByPlaceholderText('搜索模板编码、名称或分类');
    fireEvent.change(tplSearch, {target: {value: 'auth'}});
    fireEvent.keyDown(tplSearch, {key: 'Enter', code: 'Enter'});
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith('/common/mail/templates', {keyword: 'auth'}, expect.anything());
    });
    fireEvent.change(tplSearch, {target: {value: ''}});
    await user.click(screen.getByRole('button', {name: /刷\s*新/}));

    // Delete custom template
    const latestCustomRow = (await screen.findByText('custom.notice')).closest('tr') as HTMLElement;
    await user.click(within(latestCustomRow).getByRole('button', {name: /删除/}));
    const deleteDialog = await findDialogByTitle('确认删除');
    await user.click(within(deleteDialog).getByRole('button', {name: /删除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith('/common/mail/templates/tpl-2', {method: 'DELETE'});
    });

    // Create new custom template
    await user.click(screen.getByRole('button', {name: /新建模板/}));
    const createDialog = await findDialogByTitle('新建模板');
    const codeInput = await within(createDialog).findByLabelText(/^账号编码/);
    const nameInput = within(createDialog).getByLabelText(/账号名称/);
    fireEvent.change(codeInput, {target: {value: 'welcome.v2'}});
    fireEvent.change(nameInput, {target: {value: 'Welcome V2'}});
    await user.click(within(createDialog).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/templates',
        expect.objectContaining({code: 'welcome.v2', name: 'Welcome V2'}),
      );
    });
  }, 15_000);
});
