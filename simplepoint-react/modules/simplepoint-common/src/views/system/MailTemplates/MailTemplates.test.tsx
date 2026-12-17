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
import MailTemplatesPage from './index';
import {
  buildTemplatePreviewSchema,
  defaultTemplateFormValues,
  defaultTemplateVariablesJson,
  enrichMailTemplateTableSchema,
  type MailAccountOption,
  type MailTemplateView,
  mailScopeColor,
  parseJsonObject,
  toTemplateFormValues,
  toTemplateUpsertPayload,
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

const templatePageSchema = {
  schema: {
    type: 'object',
    properties: {
      code: {type: 'string', title: '引用邮件模板', 'x-order': 1, 'x-ui': {'x-list-visible': true}},
      name: {type: 'string', title: '名称', 'x-order': 2, 'x-ui': {'x-list-visible': true}},
      category: {type: 'string', title: '模板分类', 'x-order': 3, 'x-ui': {'x-list-visible': true}},
      scopeType: {
        type: 'string',
        title: '归属作用域',
        enum: ['SYSTEM', 'PLATFORM', 'TENANT'],
        'x-order': 4,
        'x-ui': {'x-list-visible': true},
      },
      builtIn: {type: 'boolean', title: '内置模板', 'x-order': 5, 'x-ui': {'x-list-visible': true}},
      preferredAccountCode: {type: 'string', title: '默认发信账号编码', 'x-order': 6, 'x-ui': {'x-list-visible': true}},
      enabled: {type: 'boolean', title: '启用状态', 'x-order': 7, 'x-ui': {'x-list-visible': true}},
      description: {type: 'string', title: '说明', 'x-order': 8, 'x-ui': {'x-list-visible': true}},
      updatedAt: {
        type: 'string',
        format: 'date-time',
        title: '更新时间',
        'x-order': 9,
        'x-ui': {'x-list-visible': true},
      },
    },
    'x-query': {
      version: 1,
      fields: {
        code: {operators: ['like', 'equals'], sortable: true, javaType: 'String'},
        scopeType: {operators: ['equals', 'in'], sortable: true, javaType: 'MailScopeType'},
        builtIn: {operators: ['equals'], sortable: true, javaType: 'boolean'},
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
      title: '新建模板',
      icon: 'PlusCircleOutlined',
      sort: 0,
      argumentMinSize: 0,
      argumentMaxSize: 0,
      type: 'primary',
    },
    {key: 'edit', title: '编辑模板', icon: 'EditOutlined', sort: 1, argumentMinSize: 1, argumentMaxSize: 1},
    {key: 'preview', title: '预览内容', icon: 'EyeOutlined', sort: 2, argumentMinSize: 1, argumentMaxSize: 1},
    {
      key: 'delete',
      title: '删除',
      icon: 'MinusCircleOutlined',
      sort: 3,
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

describe('MailTemplates model', () => {
  it('handles template defaults, payload conversion, preview schema, and scope options', () => {
    expect(parseJsonObject('{"x": 1}')).toEqual({ok: true, value: {x: 1}});
    expect(parseJsonObject('{bad')).toEqual({ok: false});
    expect(mailScopeColor('SYSTEM')).toBe('volcano');
    expect(defaultTemplateFormValues().category).toBe('CUSTOM');
    expect(defaultTemplateVariablesJson(sampleTemplates[0])).toContain('"code": "654321"');

    const payload = toTemplateUpsertPayload(toTemplateFormValues(sampleTemplates[1]));
    expect(payload.code).toBe('custom.notice');
    expect(payload.enabled).toBe(true);

    const previewSchema = buildTemplatePreviewSchema({templateVariables: '模板变量（JSON）'});
    expect((previewSchema.properties?.variables as {title?: string})?.title).toBe('模板变量（JSON）');

    const enriched = enrichMailTemplateTableSchema(
      {type: 'object', properties: {scopeType: {type: 'string', enum: ['SYSTEM', 'PLATFORM', 'TENANT']}}},
      {scopeSystem: '系统级', scopePlatform: '平台级', scopeTenant: '租户级'},
    );
    expect(enriched.properties?.scopeType?.oneOf).toHaveLength(3);
  });
});

describe('MailTemplatesPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/mail/templates/page/schema') return templatePageSchema;
      if (url === '/common/mail/templates/page') {
        return {
          content: sampleTemplates,
          page: {size: 50, totalElements: sampleTemplates.length, totalPages: 1, number: 0},
        };
      }
      if (url === '/common/system/mail/accounts/options') return sampleAccountOptions;
      return undefined;
    });
    mockedPost.mockImplementation(async (url) => {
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
    mockedPut.mockResolvedValue(sampleTemplates[1]);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders pure SimpleTable, respects editable/deletable flags, and previews in ResourceDrawer + SForm', async () => {
    const user = userEvent.setup();
    renderView(<MailTemplatesPage />);

    expect(await screen.findByText('auth.verify')).toBeInTheDocument();
    expect(screen.getByText('custom.notice')).toBeInTheDocument();
    expect(screen.queryByText('账号编码')).not.toBeInTheDocument();
    expect(mockedGet.mock.calls.map((c) => c[0])).not.toContain('/common/system/mail/accounts/options');

    const builtInRow = screen.getByText('auth.verify').closest('tr') as HTMLElement;
    expect(within(builtInRow).getByRole('button', {name: /编辑模板/})).toBeDisabled();
    expect(within(builtInRow).getByRole('button', {name: /删除/})).toBeDisabled();

    // Preview built-in template via ResourceDrawer + SForm
    await user.click(within(builtInRow).getByRole('button', {name: /预览内容/}));
    const previewDrawer = await screen.findByRole('dialog');
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/templates/preview',
        expect.objectContaining({templateId: 'tpl-1', templateCode: 'auth.verify'}),
        expect.objectContaining({notifyOnError: false}),
      );
    });
    expect(await within(previewDrawer).findByText('Your code is 654321')).toBeInTheDocument();

    const varsInput = within(previewDrawer).getByLabelText(/模板变量/);
    fireEvent.change(varsInput, {target: {value: '{bad'}});
    await user.click(within(previewDrawer).getByRole('button', {name: /预览内容/}));
    expect(await within(previewDrawer).findByText('JSON格式不正确')).toBeInTheDocument();
    await user.click(within(previewDrawer).getByRole('button', {name: /关\s*闭/}));
  });

  it('creates a template through ResourceDrawer + SForm with lazy account options', async () => {
    const user = userEvent.setup();
    renderView(<MailTemplatesPage />);

    expect(await screen.findByText('custom.notice')).toBeInTheDocument();

    await user.click(screen.getByRole('button', {name: /新建模板/}));
    const createDrawer = await screen.findByRole('dialog');
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/mail/accounts/options',
        undefined,
        expect.objectContaining({notifyOnError: false}),
      );
    });
    fireEvent.change(await within(createDrawer).findByLabelText(/引用邮件模板/), {
      target: {value: 'welcome.v2'},
    });
    fireEvent.change(within(createDrawer).getByLabelText(/名称/), {target: {value: 'Welcome V2'}});
    await user.click(within(createDrawer).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/mail/templates',
        expect.objectContaining({code: 'welcome.v2', name: 'Welcome V2'}),
        expect.objectContaining({notifyOnError: false}),
      );
    });
  }, 15_000);

  it('edits a custom template through ResourceDrawer + SForm', async () => {
    const user = userEvent.setup();
    renderView(<MailTemplatesPage />);

    expect(await screen.findByText('custom.notice')).toBeInTheDocument();

    const customRow = screen.getByText('custom.notice').closest('tr') as HTMLElement;
    await user.click(within(customRow).getByRole('button', {name: /编辑模板/}));
    const editDrawer = await screen.findByRole('dialog');
    fireEvent.change(await within(editDrawer).findByLabelText(/名称/), {
      target: {value: 'Custom Notice V2'},
    });
    await user.click(within(editDrawer).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/mail/templates/tpl-2',
        expect.objectContaining({name: 'Custom Notice V2'}),
        expect.objectContaining({notifyOnError: false}),
      );
    });
  }, 15_000);

  it('deletes custom template via confirmation Modal', async () => {
    const user = userEvent.setup();
    renderView(<MailTemplatesPage />);

    expect(await screen.findByText('custom.notice')).toBeInTheDocument();
    const customRow = screen.getByText('custom.notice').closest('tr') as HTMLElement;
    await user.click(within(customRow).getByRole('button', {name: /删除/}));
    const deleteDialog = await screen.findByRole('dialog');
    await user.click(within(deleteDialog).getByRole('button', {name: /删除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/mail/templates/tpl-2',
        expect.objectContaining({method: 'DELETE'}),
      );
    });
  });
});
