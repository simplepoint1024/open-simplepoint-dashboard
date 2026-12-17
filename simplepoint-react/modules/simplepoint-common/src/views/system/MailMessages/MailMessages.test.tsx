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
import MailManagementWrapper from '../MailManagement';
import MailMessagesPage from './index';
import {
  buildPreviewRequest,
  buildSendRequest,
  defaultComposeFormValues,
  defaultTemplateVariablesJson,
  enrichMailMessageTableSchema,
  formatByteSize,
  type MailAccountOption,
  type MailMessageView,
  type MailTemplateOption,
  mailScopeColor,
  mailStatusTone,
  parseJsonObject,
  parseRecipientList,
  parseStringHeadersJson,
} from './model';

vi.mock('@simplepoint/components/SForm/Lazy', async () => import('@simplepoint/components/SForm'));

vi.mock('@simplepoint/shared/api/methods', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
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
const mockedRequest = vi.mocked(apiClient.request);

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

const sampleTemplateOptions: MailTemplateOption[] = [
  {
    id: 'tpl-1',
    code: 'auth.verify',
    name: 'Email Verification',
    enabled: true,
    variables: [{name: 'userName', label: 'User', required: true, exampleValue: 'Alice'}],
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
    htmlBody: '<h1>Welcome Alice</h1>',
    textBody: 'Welcome Alice',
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

const messagePageSchema = {
  schema: {
    type: 'object',
    properties: {
      subject: {type: 'string', title: '邮件主题', 'x-order': 1, 'x-ui': {'x-list-visible': true}},
      to: {type: 'array', title: '收件人', 'x-order': 2, 'x-ui': {'x-list-visible': true}},
      accountCode: {type: 'string', title: '账号编码', 'x-order': 3, 'x-ui': {'x-list-visible': true}},
      sendSource: {
        type: 'string',
        title: '发送方式',
        enum: ['SYSTEM', 'MANUAL'],
        'x-order': 4,
        'x-ui': {'x-list-visible': true},
      },
      scopeType: {
        type: 'string',
        title: '归属作用域',
        enum: ['SYSTEM', 'PLATFORM', 'TENANT'],
        'x-order': 5,
        'x-ui': {'x-list-visible': true},
      },
      status: {
        type: 'string',
        title: '发送状态',
        enum: ['PENDING', 'SENDING', 'SENT', 'FAILED', 'CANCELLED'],
        'x-order': 6,
        'x-ui': {'x-list-visible': true},
      },
      operatorName: {type: 'string', title: '操作人', 'x-order': 7, 'x-ui': {'x-list-visible': true}},
      sentAt: {type: 'string', format: 'date-time', title: '发送时间', 'x-order': 8, 'x-ui': {'x-list-visible': true}},
    },
    'x-query': {
      version: 1,
      fields: {
        subject: {operators: ['like', 'equals'], sortable: true, javaType: 'String'},
        sendSource: {operators: ['equals', 'in'], sortable: true, javaType: 'MailSendSource'},
        status: {operators: ['equals', 'in'], sortable: true, javaType: 'MailMessageStatus'},
        scopeType: {operators: ['equals', 'in'], sortable: true, javaType: 'MailScopeType'},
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
      key: 'compose',
      title: '写邮件',
      icon: 'SendOutlined',
      sort: 0,
      argumentMinSize: 0,
      argumentMaxSize: 1,
      type: 'primary',
    },
    {key: 'detail', title: '查看详情', icon: 'EyeOutlined', sort: 1, argumentMinSize: 1, argumentMaxSize: 1},
    {key: 'resend', title: '重新发送', icon: 'ReloadOutlined', sort: 2, argumentMinSize: 1, argumentMaxSize: 1},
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

describe('MailMessages model', () => {
  it('parses recipients, JSON headers, sizes, tones, and schema enrichment', () => {
    expect(parseRecipientList('a@b.com, b@b.com;\n a@b.com；c@b.com')).toEqual(['a@b.com', 'b@b.com', 'c@b.com']);
    expect(parseJsonObject('{"code": 123}')).toEqual({ok: true, value: {code: 123}});
    expect(parseJsonObject('[1,2]')).toEqual({ok: false});
    expect(parseStringHeadersJson('{"X-Test": 42}')).toEqual({ok: true, value: {'X-Test': '42'}});
    expect(mailStatusTone('SENT')).toBe('success');
    expect(mailStatusTone('FAILED')).toBe('error');
    expect(mailStatusTone('SENDING')).toBe('processing');
    expect(mailStatusTone('PENDING')).toBe('warning');
    expect(mailStatusTone('CANCELLED')).toBe('neutral');
    expect(mailScopeColor('SYSTEM')).toBe('volcano');
    expect(mailScopeColor('PLATFORM')).toBe('geekblue');
    expect(mailScopeColor('TENANT')).toBe('cyan');
    expect(formatByteSize(2048)).toBe('2.0 KB');
    expect(defaultTemplateVariablesJson(sampleTemplateOptions[0])).toContain('"userName": "Alice"');

    const badPreview = buildPreviewRequest({...defaultComposeFormValues(), templateVariables: '{'});
    expect(badPreview).toEqual({ok: false, reason: 'invalidVariables'});
    const missingTo = buildSendRequest({...defaultComposeFormValues(), to: ' '}, []);
    expect(missingTo).toEqual({ok: false, reason: 'missingTo'});

    const enriched = enrichMailMessageTableSchema(
      {
        type: 'object',
        properties: {
          sendSource: {type: 'string', enum: ['SYSTEM', 'MANUAL']},
          status: {type: 'string', enum: ['SENT', 'FAILED']},
          scopeType: {type: 'string', enum: ['SYSTEM', 'PLATFORM', 'TENANT']},
        },
      },
      {
        sourceSystem: '系统发送',
        sourceManual: '手动发送',
        statusPending: '待发送',
        statusSending: '发送中',
        statusSent: '已发送',
        statusFailed: '发送失败',
        statusCancelled: '取消',
        scopeSystem: '系统级',
        scopePlatform: '平台级',
        scopeTenant: '租户级',
      },
    );
    expect(enriched.properties?.sendSource?.oneOf).toHaveLength(2);
    expect(enriched.properties?.status?.oneOf).toHaveLength(5);
    expect(enriched.properties?.scopeType?.oneOf).toHaveLength(3);
  });
});

describe('MailMessagesPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/mail/messages/page/schema') return messagePageSchema;
      if (url === '/common/mail/messages/page') {
        return {
          content: sampleMessages,
          page: {size: 50, totalElements: sampleMessages.length, totalPages: 1, number: 0},
        };
      }
      if (url === '/common/mail/messages/msg-2') return sampleMessages[1];
      if (url === '/common/system/mail/accounts/options') return sampleAccountOptions;
      if (url === '/common/mail/templates/options') return sampleTemplateOptions;
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleMessages[1]);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('mounts pure SimpleTable without eager stats/templates/accounts calls and keeps MailManagement wrapper compatible', async () => {
    expect(MailManagementWrapper).toBe(MailMessagesPage);

    renderView(<MailMessagesPage />);

    expect(await screen.findByText('Verify your email')).toBeInTheDocument();
    expect(screen.getByText('Quarterly Report')).toBeInTheDocument();
    expect(screen.queryByRole('heading')).not.toBeInTheDocument();
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument();

    const calledUrls = mockedGet.mock.calls.map((call) => call[0]);
    expect(calledUrls).not.toContain('/common/mail/messages/stats');
    expect(calledUrls).not.toContain('/common/mail/templates');
    expect(calledUrls).not.toContain('/common/mail/templates/options');
    expect(calledUrls).not.toContain('/common/system/mail/accounts/options');
  });

  it('inspects delivery detail in ResourceDrawer and confirms resend via Modal', async () => {
    const user = userEvent.setup();
    renderView(<MailMessagesPage />);

    await screen.findByText('Quarterly Report');
    const failedRow = screen.getByText('Quarterly Report').closest('tr') as HTMLElement;

    await user.click(within(failedRow).getByRole('button', {name: /查看详情/}));
    const drawer = await screen.findByRole('dialog');
    expect(await within(drawer).findByText(/Mailbox unavailable/)).toBeInTheDocument();
    const iframe = drawer.querySelector('iframe');
    expect(iframe).toHaveAttribute('sandbox', '');
    expect(iframe).toHaveAttribute('srcdoc', '<p>Attached report</p>');

    await user.click(within(drawer).getByRole('button', {name: /重新发送/}));
    const modals = await screen.findAllByRole('dialog');
    const confirmModal = modals[modals.length - 1];
    await user.click(within(confirmModal).getByRole('button', {name: /重新发送/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/messages/msg-2/resend',
        {},
        expect.objectContaining({notifyOnError: false}),
      );
    });
  });

  it('lazily loads compose options on open, previews, uploads attachment, and sends email', async () => {
    const user = userEvent.setup();
    mockedRequest.mockResolvedValueOnce({
      id: 'att-obj-1',
      originalFileName: 'invoice.pdf',
      contentType: 'application/pdf',
      contentLength: 4096,
    });
    mockedPost.mockImplementation(async (url) => {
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

    renderView(<MailMessagesPage />);
    await screen.findByText('Verify your email');

    await user.click(screen.getByRole('button', {name: /写邮件/}));
    const drawer = await screen.findByRole('dialog');

    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/mail/accounts/options',
        undefined,
        expect.objectContaining({notifyOnError: false}),
      );
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/mail/templates/options',
        undefined,
        expect.objectContaining({notifyOnError: false}),
      );
    });

    fireEvent.change(await within(drawer).findByLabelText(/收件人/), {target: {value: 'client@example.com'}});
    fireEvent.change(within(drawer).getByLabelText(/邮件主题/), {target: {value: 'Hello Preview'}});
    fireEvent.change(within(drawer).getByLabelText(/HTML 正文/), {target: {value: '<p>Rendered body</p>'}});

    const fileInput = drawer.querySelector('input[type="file"]') as HTMLInputElement;
    await user.upload(fileInput, new File(['%PDF-1.4'], 'invoice.pdf', {type: 'application/pdf'}));
    expect(await within(drawer).findByText(/invoice\.pdf/)).toBeInTheDocument();

    await user.click(within(drawer).getByRole('button', {name: /预览内容/}));
    expect(await within(drawer).findByText(/orderId/)).toBeInTheDocument();

    await user.click(within(drawer).getByRole('button', {name: /立即发送/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/messages/send',
        expect.objectContaining({
          to: ['client@example.com'],
          subject: 'Hello Preview',
          attachments: [expect.objectContaining({storageObjectId: 'att-obj-1', fileName: 'invoice.pdf'})],
        }),
        expect.objectContaining({notifyOnError: false}),
      );
    });
  }, 15_000);
});
