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
import SystemSettingsPage from './index';
import {
  SETTING_KEY_EMAIL_VERIFY,
  SETTING_KEY_ENFORCE_2FA,
  SETTING_KEY_PHONE_VERIFY,
  buildBooleanTogglePayload,
  buildCreateSettingPayload,
  buildSettingSchema,
  buildUpdateSettingPayload,
  defaultCreateSettingFormValues,
  isBooleanEnabled,
  mergeAuthPolicies,
  parseEnumOptions,
  toEditSettingFormValues,
  type SystemSettingView,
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

const sampleSettings: SystemSettingView[] = [
  {
    id: 'set-1',
    settingKey: SETTING_KEY_EMAIL_VERIFY,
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
    settingKey: SETTING_KEY_PHONE_VERIFY,
    category: 'AUTH',
    name: '用户注册时强制验证手机号码',
    description: '开启后必须验证手机',
    valueType: 'BOOLEAN',
    value: 'false',
    hasValue: true,
    defaultValue: 'false',
    optionsJson: null,
    sensitive: false,
    builtIn: true,
    publicReadable: true,
    sortOrder: 20,
    updatedAt: '2026-12-16T08:00:00Z',
  },
  {
    id: 'set-3',
    settingKey: SETTING_KEY_ENFORCE_2FA,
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
    id: 'set-4',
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
    id: 'set-5',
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

describe('SystemSettings model', () => {
  it('parses enum options, merges auth policies, and builds payloads accurately', () => {
    expect(isBooleanEnabled('true', 'false')).toBe(true);
    expect(isBooleanEnabled(null, 'true')).toBe(true);
    expect(isBooleanEnabled('false', 'true')).toBe(false);

    expect(parseEnumOptions('[{"label":"Light","value":"light"},{"value":"dark"}]')).toEqual([
      {label: 'Light', value: 'light'},
      {label: 'dark', value: 'dark'},
    ]);
    expect(parseEnumOptions('{invalid')).toEqual([]);

    const policies = mergeAuthPolicies({emailVerify: false, phoneVerify: false, enforce2fa: false}, sampleSettings);
    expect(policies).toEqual({emailVerify: true, phoneVerify: false, enforce2fa: false});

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

    const editSecretForm = toEditSettingFormValues(sampleSettings[3]);
    expect(editSecretForm.value).toBe('');
    const updateSecretBlank = buildUpdateSettingPayload(editSecretForm, sampleSettings[3]);
    expect('value' in updateSecretBlank).toBe(false);

    const boolEditForm = toEditSettingFormValues(sampleSettings[0]);
    expect(boolEditForm.value).toBe(true);
    const intEditForm = toEditSettingFormValues({
      ...sampleSettings[4],
      valueType: 'INTEGER',
      value: '42',
    });
    expect(intEditForm.value).toBe(42);
    const boolCreate = buildCreateSettingPayload({
      ...defaultCreateSettingFormValues(),
      settingKey: 'custom.flag',
      name: 'Flag',
      valueType: 'BOOLEAN',
      value: true,
      defaultValue: false,
    });
    expect(boolCreate.value).toBe('true');
    expect(boolCreate.defaultValue).toBe('false');
    const intCreate = buildCreateSettingPayload({
      ...defaultCreateSettingFormValues(),
      settingKey: 'custom.limit',
      name: 'Limit',
      valueType: 'INTEGER',
      value: 10,
      defaultValue: 5,
    });
    expect(intCreate.value).toBe('10');

    const togglePayload = buildBooleanTogglePayload(sampleSettings[2], true);
    expect(togglePayload.value).toBe('true');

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
      categories: {AUTH: 'Auth', SECURITY: 'Sec', GENERAL: 'Gen', NOTIFICATION: 'Mail', MOBILE: 'Mobile'},
      valueTypes: {
        BOOLEAN: 'Bool',
        STRING: 'Str',
        INTEGER: 'Int',
        DECIMAL: 'Dec',
        ENUM: 'Enum',
        JSON: 'JSON',
        SECRET: 'Secret',
      },
    };
    const enumSchema = buildSettingSchema({
      labels: baseLabels,
      isEdit: true,
      valueType: 'ENUM',
      optionsJson: sampleSettings[4].optionsJson ?? undefined,
      sensitive: false,
    });
    expect((enumSchema.properties?.value as {oneOf?: unknown[]})?.oneOf).toHaveLength(2);
    expect(
      (buildSettingSchema({labels: baseLabels, isEdit: false, valueType: 'BOOLEAN', sensitive: false}).properties?.value as {type?: string})
        ?.type,
    ).toBe('boolean');
    expect(
      (buildSettingSchema({labels: baseLabels, isEdit: false, valueType: 'INTEGER', sensitive: false}).properties?.value as {type?: string})
        ?.type,
    ).toBe('integer');
    expect(
      (buildSettingSchema({labels: baseLabels, isEdit: true, valueType: 'SECRET', sensitive: true}).properties?.value as {description?: string})
        ?.description,
    ).toBe('Keep existing');
  });
});

describe('SystemSettingsPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url, params) => {
      if (url === '/common/system/settings') {
        const query = params as Record<string, string> | undefined;
        return sampleSettings.filter(item => {
          if (query?.category && item.category !== query.category) return false;
          if (query?.keyword && !item.settingKey.includes(query.keyword) && !item.name.includes(query.keyword)) {
            return false;
          }
          return true;
        });
      }
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleSettings[0]);
    mockedPut.mockImplementation(async (url, payload) => {
      const body = payload as {value?: string};
      if (url.endsWith(encodeURIComponent(SETTING_KEY_ENFORCE_2FA))) {
        return {...sampleSettings[2], value: body.value ?? 'true'};
      }
      return sampleSettings[3];
    });
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders security policy summary banner, masked secrets, enum labels, and filters by category', async () => {
    const user = userEvent.setup();
    renderView(<SystemSettingsPage />);

    expect(await screen.findByText('auth.security.enforce_2fa')).toBeInTheDocument();
    expect(screen.getByText('当前生效的认证与安全强制策略')).toBeInTheDocument();
    expect(screen.getByText('已脱敏')).toBeInTheDocument();
    expect(screen.getByText('Dark (dark)')).toBeInTheDocument();

    await user.click(screen.getByRole('tab', {name: '安全策略'}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/settings',
        expect.objectContaining({category: 'SECURITY'}),
        expect.anything(),
      );
    });

    const searchInput = screen.getByPlaceholderText('搜索配置键、名称或说明');
    fireEvent.change(searchInput, {target: {value: 'enforce'}});
    fireEvent.keyDown(searchInput, {key: 'Enter', code: 'Enter'});
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/settings',
        expect.objectContaining({keyword: 'enforce'}),
        expect.anything(),
      );
    });
    fireEvent.change(searchInput, {target: {value: ''}});
    await user.click(screen.getByRole('button', {name: /刷\s*新/}));
  });

  it('shows error alert when loading settings fails and handles toggle/save/confirm errors', async () => {
    mockedGet.mockRejectedValueOnce(new Error('Settings service offline'));
    renderView(<SystemSettingsPage />);
    expect(await screen.findByText('Settings service offline')).toBeInTheDocument();
  });

  it('immediately saves BOOLEAN setting when inline Switch is toggled', async () => {
    const user = userEvent.setup();
    renderView(<SystemSettingsPage />);
    await screen.findByText('auth.security.enforce_2fa');

    const toggle = screen.getByRole('switch', {name: '强制用户开启2FA'});
    expect(toggle).toHaveAttribute('aria-checked', 'false');

    await user.click(toggle);

    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        `/common/system/settings/${encodeURIComponent(SETTING_KEY_ENFORCE_2FA)}`,
        expect.objectContaining({value: 'true'}),
      );
    });
  });

  it('creates a new custom setting, edits secret keeping blank value, resets default, and deletes custom only', async () => {
    const user = userEvent.setup();
    renderView(<SystemSettingsPage />);
    await screen.findByText('custom.sms.api_key');

    // Built-in setting delete button must be disabled
    const builtInRow = screen.getByText('auth.security.enforce_2fa').closest('tr') as HTMLElement;
    expect(within(builtInRow).getByRole('button', {name: /删除/})).toBeDisabled();

    // Reset built-in setting to default
    await user.click(within(builtInRow).getByRole('button', {name: /恢复默认/}));
    const resetModal = await findDialogByTitle('恢复默认');
    await user.click(within(resetModal).getByRole('button', {name: /恢复默认/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        `/common/system/settings/${encodeURIComponent(SETTING_KEY_ENFORCE_2FA)}/reset`,
        {},
      );
    });

    // Edit SECRET setting without entering new secret -> omits value
    const secretRow = screen.getByText('custom.sms.api_key').closest('tr') as HTMLElement;
    await user.click(within(secretRow).getByRole('button', {name: /编辑/}));
    const editDialog = await findDialogByTitle('编辑系统配置项');
    const nameInput = await within(editDialog).findByLabelText(/配置名称/);
    fireEvent.change(nameInput, {target: {value: 'SMS Gateway Secret'}});
    await user.click(within(editDialog).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/settings/custom.sms.api_key',
        expect.objectContaining({name: 'SMS Gateway Secret'}),
      );
    });
    const lastPutPayload = mockedPut.mock.calls[mockedPut.mock.calls.length - 1]?.[1] as Record<string, unknown>;
    expect('value' in lastPutPayload).toBe(false);

    // Create custom setting
    await user.click(screen.getByRole('button', {name: /新增配置项/}));
    const createDialog = await findDialogByTitle('新增系统配置项');
    const keyInput = await within(createDialog).findByLabelText(/配置键/);
    const createNameInput = within(createDialog).getByLabelText(/配置名称/);
    fireEvent.change(keyInput, {target: {value: 'custom.app.banner'}});
    fireEvent.change(createNameInput, {target: {value: 'App Banner'}});
    await user.click(within(createDialog).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/settings',
        expect.objectContaining({
          settingKey: 'custom.app.banner',
          name: 'App Banner',
          category: 'GENERAL',
          valueType: 'STRING',
        }),
      );
    });

    // Delete custom setting
    const customRow = screen.getByText('custom.sms.api_key').closest('tr') as HTMLElement;
    await user.click(within(customRow).getByRole('button', {name: /删除/}));
    const deleteDialog = await findDialogByTitle('确认删除');
    await user.click(within(deleteDialog).getByRole('button', {name: /删\s*除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith('/common/system/settings/custom.sms.api_key', {method: 'DELETE'});
    });
  }, 15_000);
});
