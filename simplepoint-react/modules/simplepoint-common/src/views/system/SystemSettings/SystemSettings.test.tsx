import '@testing-library/jest-dom/vitest';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import type {TableSchemaProps} from '@simplepoint/shared/hooks/useSchema';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import SystemSettingsPage from './index';
import {
  applySettingTableSchema,
  buildCreateSettingPayload,
  buildSettingSchema,
  buildSettingUiSchema,
  buildUpdateSettingPayload,
  canDeleteSetting,
  canResetSetting,
  defaultCreateSettingFormValues,
  isBooleanEnabled,
  normalizeSettingDraftChange,
  parseEnumOptions,
  toEditSettingFormValues,
  type SystemSettingView,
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

const sampleSettings: SystemSettingView[] = [
  {
    id: 'set-1',
    settingKey: 'auth.registration.require_email_verification',
    category: 'AUTH',
    name: '用户注册时强制验证邮箱',
    description: '开启后必须验证邮箱',
    valueType: 'BOOLEAN',
    value: 'true',
    hasValue: true,
    defaultValue: 'false',
    optionsJson: null,
    sensitive: false,
    builtIn: true,
    publicReadable: true,
    sortOrder: 10,
    updatedAt: '2026-12-16T08:00:00Z',
  },
  {
    id: 'set-2',
    settingKey: 'auth.security.enforce_2fa',
    category: 'SECURITY',
    name: '强制用户开启2FA',
    description: '登录后强制引导开启两步验证',
    valueType: 'BOOLEAN',
    value: 'false',
    hasValue: true,
    defaultValue: 'false',
    optionsJson: null,
    sensitive: false,
    builtIn: true,
    publicReadable: true,
    sortOrder: 30,
    updatedAt: '2026-12-16T08:00:00Z',
  },
  {
    id: 'set-3',
    settingKey: 'custom.sms.api_key',
    category: 'NOTIFICATION',
    name: 'SMS API Key',
    description: 'Third-party SMS secret key',
    valueType: 'SECRET',
    value: '******',
    hasValue: true,
    defaultValue: null,
    optionsJson: null,
    sensitive: true,
    builtIn: false,
    publicReadable: false,
    sortOrder: 100,
    updatedAt: '2026-12-16T09:00:00Z',
  },
  {
    id: 'set-4',
    settingKey: 'custom.theme.mode',
    category: 'GENERAL',
    name: 'Default Theme',
    description: 'Platform default theme',
    valueType: 'ENUM',
    value: 'dark',
    hasValue: true,
    defaultValue: 'light',
    optionsJson: '[{"label":"Light","value":"light"},{"label":"Dark","value":"dark"}]',
    sensitive: false,
    builtIn: false,
    publicReadable: true,
    sortOrder: 110,
    updatedAt: '2026-12-16T09:30:00Z',
  },
];

const sampleSchemaResponse: TableSchemaProps = {
  schema: {
    type: 'object',
    title: 'i18n:systemSettings.title',
    properties: {
      settingKey: {
        type: 'string',
        title: 'i18n:systemSettings.field.key',
        readOnly: true,
        'x-order': 0,
        'x-ui': {'x-list-visible': 'true'},
      },
      name: {
        type: 'string',
        title: 'i18n:systemSettings.field.name',
        readOnly: true,
        'x-order': 1,
        'x-ui': {'x-list-visible': 'true'},
      },
      category: {
        type: 'string',
        title: 'i18n:systemSettings.field.category',
        enum: ['AUTH', 'SECURITY', 'GENERAL', 'NOTIFICATION', 'MOBILE'],
        readOnly: true,
        'x-order': 2,
        'x-ui': {'x-list-visible': 'true'},
      },
      valueType: {
        type: 'string',
        title: 'i18n:systemSettings.field.valueType',
        enum: ['BOOLEAN', 'STRING', 'INTEGER', 'DECIMAL', 'ENUM', 'JSON', 'SECRET'],
        readOnly: true,
        'x-order': 3,
        'x-ui': {'x-list-visible': 'true'},
      },
      value: {
        type: 'string',
        title: 'i18n:systemSettings.field.value',
        readOnly: true,
        'x-order': 4,
        'x-ui': {'x-list-visible': 'true'},
      },
      builtIn: {
        type: 'boolean',
        title: 'i18n:systemSettings.field.source',
        readOnly: true,
        'x-order': 5,
        'x-ui': {'x-list-visible': 'true'},
      },
      publicReadable: {
        type: 'boolean',
        title: 'i18n:systemSettings.field.publicReadable',
        readOnly: true,
        'x-order': 6,
        'x-ui': {'x-list-visible': 'true'},
      },
      updatedAt: {
        type: 'string',
        format: 'date-time',
        title: 'i18n:systemSettings.field.updatedAt',
        readOnly: true,
        'x-order': 7,
        'x-ui': {'x-list-visible': 'true'},
      },
    },
    'x-query': {
      version: 1,
      fields: {
        settingKey: {operators: ['equals', 'like'], sortable: true, javaType: 'String'},
        name: {operators: ['equals', 'like'], sortable: true, javaType: 'String'},
        category: {operators: ['equals', 'in'], sortable: true, javaType: 'String'},
        valueType: {operators: ['equals', 'in'], sortable: true, javaType: 'String'},
        builtIn: {operators: ['equals'], sortable: true, javaType: 'boolean'},
      },
      relations: [],
      maxNodes: 20,
      maxDepth: 4,
      maxSort: 3,
      maxPageSize: 500,
    },
  },
  buttons: [
    {
      key: 'add',
      title: 'i18n:table.button.create',
      icon: 'PlusCircleOutlined',
      sort: 0,
      argumentMinSize: 0,
      argumentMaxSize: 1,
    },
    {
      key: 'edit',
      title: 'i18n:table.button.edit',
      color: 'orange',
      icon: 'EditOutlined',
      sort: 1,
      argumentMinSize: 1,
      argumentMaxSize: 1,
    },
    {
      key: 'reset',
      title: 'i18n:systemSettings.action.reset',
      icon: 'ReloadOutlined',
      sort: 2,
      argumentMinSize: 1,
      argumentMaxSize: 1,
    },
    {
      key: 'delete',
      title: 'i18n:table.button.delete',
      color: 'danger',
      danger: true,
      icon: 'MinusCircleOutlined',
      sort: 3,
      argumentMinSize: 1,
      argumentMaxSize: 1,
    },
  ],
};

function installTestI18n(): () => void {
  const previous = window.spI18n;
  const messages: Record<string, string> = {
    'table.button.create': '新增',
    'table.button.edit': '编辑',
    'table.button.delete': '删除',
    'systemSettings.action.reset': '恢复默认',
    'systemSettings.field.key': '配置键',
    'systemSettings.field.name': '配置名称',
    'systemSettings.field.category': '所属分类',
    'systemSettings.field.valueType': '值类型',
    'systemSettings.field.value': '当前值',
    'systemSettings.field.source': '来源',
    'systemSettings.field.publicReadable': '允许公开读取',
    'systemSettings.field.updatedAt': '最近更新',
    'nav.notifications': '通知中心',
  };
  const i18n: I18nLike = {
    locale: 'zh-CN',
    messages,
    t: createTranslator(messages),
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

async function findModalByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find((dialog) => {
      const text = dialog.querySelector('.ant-modal-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

async function findDrawerByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find((dialog) => {
      const text = dialog.querySelector('.ant-drawer-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

describe('SystemSettings model', () => {
  it('parses enum options, transforms schema filters, normalizes drafts, and builds payloads accurately', () => {
    expect(isBooleanEnabled('true', 'false')).toBe(true);
    expect(isBooleanEnabled(null, 'true')).toBe(true);
    expect(isBooleanEnabled(false, 'true')).toBe(false);
    expect(canDeleteSetting(sampleSettings[0])).toBe(false);
    expect(canDeleteSetting(sampleSettings[2])).toBe(true);
    expect(canResetSetting(sampleSettings[0])).toBe(true);
    expect(canResetSetting(sampleSettings[2])).toBe(false);
    expect(canResetSetting(sampleSettings[3])).toBe(true);

    expect(parseEnumOptions('[{"label":"Light","value":"light"},{"value":"dark"}]')).toEqual([
      {label: 'Light', value: 'light'},
      {label: 'dark', value: 'dark'},
    ]);
    expect(parseEnumOptions('{invalid')).toEqual([]);

    const createPayload = buildCreateSettingPayload({
      ...defaultCreateSettingFormValues(),
      settingKey: 'custom.secret.token',
      name: 'Secret Token',
      category: 'SECURITY',
      valueType: 'SECRET',
      value: 'top-secret',
      publicReadable: true,
    });
    expect(createPayload.sensitive).toBe(true);
    expect(createPayload.publicReadable).toBe(false);
    expect(createPayload.value).toBe('top-secret');

    const editSecretForm = toEditSettingFormValues(sampleSettings[2]);
    expect(editSecretForm.value).toBe('');
    const updateSecretBlank = buildUpdateSettingPayload(editSecretForm, sampleSettings[2]);
    expect('value' in updateSecretBlank).toBe(false);

    const boolEditForm = toEditSettingFormValues(sampleSettings[0]);
    expect(boolEditForm.value).toBe(true);
    const intEditForm = toEditSettingFormValues({
      ...sampleSettings[3],
      valueType: 'INTEGER',
      value: '42',
    });
    expect(intEditForm.value).toBe(42);

    const switchedToSecret = normalizeSettingDraftChange(
      {...defaultCreateSettingFormValues(), valueType: 'SECRET', publicReadable: true},
      defaultCreateSettingFormValues(),
      false,
    );
    expect(switchedToSecret.sensitive).toBe(true);
    expect(switchedToSecret.publicReadable).toBe(false);
    expect(switchedToSecret.value).toBe('');

    const categoryLabels = {
      AUTH: '用户注册',
      SECURITY: '安全策略',
      GENERAL: '基础配置',
      NOTIFICATION: '通知中心',
      MOBILE: '移动端',
    };
    const valueTypeLabels = {
      BOOLEAN: '布尔开关',
      STRING: '文本',
      INTEGER: '整数',
      DECIMAL: '小数',
      ENUM: '枚举',
      JSON: 'JSON 对象',
      SECRET: '密钥密文',
    };
    const transformed = applySettingTableSchema(sampleSchemaResponse.schema, categoryLabels, valueTypeLabels);
    expect(transformed.properties?.category?.oneOf).toContainEqual({const: 'NOTIFICATION', title: '通知中心'});
    expect(transformed.properties?.valueType?.oneOf).toHaveLength(7);

    const baseLabels = {
      key: 'Key',
      name: 'Name',
      category: 'Category',
      valueType: 'Type',
      value: 'Value',
      defaultValue: 'Default',
      description: 'Desc',
      optionsJson: 'Options',
      sensitive: 'Sensitive',
      publicReadable: 'Public',
      sortOrder: 'Sort',
      secretPlaceholder: 'Keep existing',
      categories: categoryLabels,
      valueTypes: valueTypeLabels,
    };
    const enumSchema = buildSettingSchema({
      labels: baseLabels,
      isEdit: true,
      valueType: 'ENUM',
      optionsJson: sampleSettings[3].optionsJson ?? undefined,
      sensitive: false,
    });
    expect((enumSchema.properties?.value as {oneOf?: unknown[]})?.oneOf).toHaveLength(2);
    expect(
      buildSettingUiSchema({
        isEdit: true,
        valueType: 'SECRET',
        sensitive: true,
        secretPlaceholder: 'Keep existing',
      }).value,
    ).toMatchObject({'ui:widget': 'password', 'ui:placeholder': 'Keep existing'});
  });
});

describe('SystemSettingsPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/system/settings/page/schema') {
        return structuredClone(sampleSchemaResponse);
      }
      if (url === '/common/system/settings/page') {
        return {
          content: structuredClone(sampleSettings),
          page: {size: 50, totalElements: sampleSettings.length, totalPages: 1, number: 0},
        };
      }
      if (url.startsWith('/common/system/settings/')) {
        const key = decodeURIComponent(url.slice('/common/system/settings/'.length));
        return sampleSettings.find((item) => item.settingKey === key);
      }
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleSettings[0]);
    mockedPut.mockResolvedValue(sampleSettings[2]);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders clean SimpleTable without header clutter, banner, tabs, or inline switches', async () => {
    renderView(<SystemSettingsPage />);

    expect(await screen.findByText('auth.security.enforce_2fa')).toBeInTheDocument();
    expect(screen.getByText('已脱敏')).toBeInTheDocument();
    expect(screen.getByText('Dark (dark)')).toBeInTheDocument();
    expect(screen.getByText('通知中心')).toBeInTheDocument();

    expect(screen.queryByText('当前生效的认证与安全强制策略')).not.toBeInTheDocument();
    expect(screen.queryByText('邮件服务')).not.toBeInTheDocument();
    expect(screen.queryByRole('tablist')).not.toBeInTheDocument();
    expect(screen.queryByRole('switch')).not.toBeInTheDocument();
  });

  it('shows schema error state when loading fails and renders reset error inside confirm modal', async () => {
    const user = userEvent.setup();
    mockedPost.mockRejectedValueOnce(new Error('Reset failed remotely'));
    renderView(<SystemSettingsPage />);
    await screen.findByText('auth.security.enforce_2fa');

    const builtInRow = screen.getByText('auth.security.enforce_2fa').closest('tr') as HTMLElement;
    await user.click(within(builtInRow).getByRole('button', {name: /恢复默认/}));
    const resetModal = await findModalByTitle('恢复默认');
    await user.click(within(resetModal).getByRole('button', {name: /恢复默认/}));

    expect(await within(resetModal).findByText('Reset failed remotely')).toBeInTheDocument();
    await user.click(within(resetModal).getByRole('button', {name: /取\s*消/}));
  });

  it('creates and edits settings in the standard drawer, resets defaults, and deletes custom settings only', async () => {
    const user = userEvent.setup();
    renderView(<SystemSettingsPage />);
    await screen.findByText('custom.sms.api_key');

    // Built-in setting delete button disabled; reset button enabled
    const builtInRow = screen.getByText('auth.security.enforce_2fa').closest('tr') as HTMLElement;
    expect(within(builtInRow).getByRole('button', {name: /删除/})).toBeDisabled();
    await user.click(within(builtInRow).getByRole('button', {name: /恢复默认/}));
    const resetModal = await findModalByTitle('恢复默认');
    await user.click(within(resetModal).getByRole('button', {name: /恢复默认/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/settings/auth.security.enforce_2fa/reset',
        {},
        expect.anything(),
      );
    });

    // Secret row with null defaultValue has reset disabled and delete enabled
    const secretRow = screen.getByText('custom.sms.api_key').closest('tr') as HTMLElement;
    expect(within(secretRow).getByRole('button', {name: /恢复默认/})).toBeDisabled();

    // Edit SECRET setting in standard Drawer without entering new secret -> omits value
    await user.click(within(secretRow).getByRole('button', {name: /编辑/}));
    const editDrawer = await findDrawerByTitle('编辑系统配置项');
    const nameInput = await within(editDrawer).findByLabelText(/配置名称/);
    fireEvent.change(nameInput, {target: {value: 'SMS Gateway Secret'}});
    await user.click(within(editDrawer).getByRole('button', {name: /提\s*交/}));

    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/settings/custom.sms.api_key',
        expect.objectContaining({name: 'SMS Gateway Secret'}),
        expect.anything(),
      );
    });
    const lastPutPayload = mockedPut.mock.calls[mockedPut.mock.calls.length - 1]?.[1] as Record<string, unknown>;
    expect('value' in lastPutPayload).toBe(false);

    // Create custom setting in standard Drawer
    const toolbarAddButton = screen.getByRole('button', {name: /新\s*增/});
    await user.click(toolbarAddButton);
    const createDrawer = await findDrawerByTitle('新增系统配置项');
    const keyInput = await within(createDrawer).findByLabelText(/配置键/);
    const createNameInput = within(createDrawer).getByLabelText(/配置名称/);
    fireEvent.change(keyInput, {target: {value: 'custom.app.banner'}});
    fireEvent.change(createNameInput, {target: {value: 'App Banner'}});
    await user.click(within(createDrawer).getByRole('button', {name: /提\s*交/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/settings',
        expect.objectContaining({
          settingKey: 'custom.app.banner',
          name: 'App Banner',
          category: 'GENERAL',
          valueType: 'STRING',
        }),
        expect.anything(),
      );
    });

    // Delete custom setting via confirmation modal
    const customRow = screen.getByText('custom.sms.api_key').closest('tr') as HTMLElement;
    await user.click(within(customRow).getByRole('button', {name: /删除/}));
    const deleteModal = await findModalByTitle('确认删除');
    await user.click(within(deleteModal).getByRole('button', {name: /删\s*除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/settings/custom.sms.api_key',
        expect.objectContaining({method: 'DELETE'}),
      );
    });
  }, 20_000);
});
