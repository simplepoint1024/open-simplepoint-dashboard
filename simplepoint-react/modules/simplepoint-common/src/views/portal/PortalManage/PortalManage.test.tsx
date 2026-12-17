import '@testing-library/jest-dom/vitest';
import type {
  PortalCapabilitiesView,
  PortalSummaryView,
  PortalTemplateView,
} from '@simplepoint/components/Portal';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import type {TableSchema, TableSchemaProps} from '@simplepoint/shared/hooks/useSchema';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import type {Page} from '@simplepoint/shared/types/request';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import PortalManagePage from './index';
import {buildPortalManageColumnOverrides, enrichPortalTableSchema} from './portalManageColumns';
import {PortalTemplatePickerModal} from './PortalTemplatePickerModal';

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  };
});

const mockedGet = vi.mocked(apiMethods.get);

function installTestI18n(): () => void {
  const previous = window.spI18n;
  const i18n: I18nLike = {
    locale: 'zh-CN',
    messages: {},
    t: createTranslator({}),
    setLocale: () => {},
    ensure: async () => {},
  };
  window.spI18n = i18n;
  window.dispatchEvent(new Event('sp-i18n-updated'));
  return () => {
    window.spI18n = previous;
    window.dispatchEvent(new Event('sp-i18n-updated'));
  };
}

function renderWithPlatform(ui: ReactElement) {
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

const translate = (_key: string, fallback?: string) => fallback ?? _key;

const samplePortalRow: PortalSummaryView = {
  id: 'portal-1',
  scopeType: 'TENANT',
  code: 'portal_exec',
  name: '高管门户',
  description: '高管经营分析门户',
  icon: 'DashboardOutlined',
  priority: 100,
  status: 'DRAFT',
  audience: {scope: 'ALL', roleAuthorities: [], departmentIds: [], includeSubDepartments: true},
  publishedVersion: null,
  publishedAt: null,
  allowUserCustomization: true,
  showInHomeSwitcher: true,
  resourceCode: 'portal.page.exec',
  widgetCount: 3,
  version: 1,
  createdAt: '2026-12-16T08:00:00Z',
  updatedAt: '2026-12-16T09:00:00Z',
};

const baseSchema: TableSchema = {
  type: 'object',
  title: '门户配置',
  'x-query': {
    version: 1,
    fields: {
      name: {operators: ['like', 'equals'], sortable: true, javaType: 'String'},
      code: {operators: ['like', 'equals'], sortable: true, javaType: 'String'},
      status: {operators: ['equals', 'in'], sortable: true, javaType: 'PortalStatus'},
      priority: {operators: ['equals', 'than:equal:greater'], sortable: true, javaType: 'int'},
      widgetCount: {operators: ['equals'], sortable: true, javaType: 'int'},
      publishedVersion: {operators: ['equals'], sortable: true, javaType: 'Integer'},
      updatedAt: {operators: ['between'], sortable: true, javaType: 'Instant'},
    },
    relations: [],
    maxNodes: 20,
    maxDepth: 4,
    maxSort: 3,
    maxPageSize: 500,
  },
  properties: {
    id: {type: 'string', 'x-ui': {'x-list-visible': false}},
    name: {type: 'string', title: '门户名称', 'x-ui': {'x-list-visible': true}},
    code: {type: 'string', title: '门户编码', 'x-ui': {'x-list-visible': true}},
    status: {
      type: 'string',
      title: '发布状态',
      enum: ['DRAFT', 'PUBLISHED', 'ARCHIVED'],
      'x-ui': {'x-list-visible': true},
    },
    priority: {type: 'integer', title: '展示优先级', 'x-ui': {'x-list-visible': true}},
    audience: {type: 'object', title: '分发受众', 'x-ui': {'x-list-visible': true}},
    widgetCount: {type: 'integer', title: '区块数', 'x-ui': {'x-list-visible': true}},
    publishedVersion: {type: 'integer', title: '已发布版本', 'x-ui': {'x-list-visible': true}},
    updatedAt: {type: 'string', format: 'date-time', title: '更新时间', 'x-ui': {'x-list-visible': true}},
  },
};

function makePage(rows: PortalSummaryView[]): Page<PortalSummaryView> {
  return {
    content: rows,
    page: {size: 50, number: 0, totalElements: rows.length, totalPages: 1},
  };
}

describe('PortalManage standardization', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
    mockedGet.mockReset();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('enriches status schema with localized oneOf labels and provides column overrides', () => {
    const enriched = enrichPortalTableSchema(baseSchema, {
      draft: '草稿',
      published: '已发布',
      archived: '已归档',
    });
    expect(enriched.properties?.status?.enum).toBeUndefined();
    expect(enriched.properties?.status?.oneOf).toEqual([
      {const: 'DRAFT', title: '草稿'},
      {const: 'PUBLISHED', title: '已发布'},
      {const: 'ARCHIVED', title: '已归档'},
    ]);

    const overrides = buildPortalManageColumnOverrides({t: translate, locale: 'zh-CN'});
    expect(Object.keys(overrides)).toEqual(
      expect.arrayContaining([
        'name',
        'code',
        'status',
        'priority',
        'audience',
        'widgetCount',
        'publishedVersion',
        'updatedAt',
      ]),
    );
  });

  it('renders PortalTemplatePickerModal inside ResourceDrawer and selects blank or template', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    const onCancel = vi.fn();
    const template: PortalTemplateView = {
      templateId: 'tpl-exec',
      suggestedCode: 'portal_exec',
      name: '高管经营驾驶舱',
      description: '适合企业高管查看核心经营指标',
      icon: 'DashboardOutlined',
      scenarioTag: '经营分析',
      suggestedPriority: 90,
      document: {
        contractVersion: 'portal.v1',
        layout: {columns: 24, rowHeight: 72, gap: 16},
        widgets: [],
      },
    };

    renderWithPlatform(
      <PortalTemplatePickerModal
        open
        loading={false}
        templates={[template]}
        locale="zh-CN"
        t={translate}
        onSelect={onSelect}
        onCancel={onCancel}
      />,
    );

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('选择门户模板')).toBeInTheDocument();
    expect(screen.getByRole('separator')).toBeInTheDocument();

    await user.click(within(drawer).getByText('空白起步门户'));
    expect(onSelect).toHaveBeenCalledWith();

    await user.click(within(drawer).getByText('高管经营驾驶舱'));
    expect(onSelect).toHaveBeenCalledWith(template);

    await user.click(within(drawer).getByRole('button', {name: /取\s*消/}));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it('renders SimpleTable fail-closed with zero write buttons when server schema returns empty buttons and removes legacy header clutter', async () => {
    const viewOnlyCaps: PortalCapabilitiesView = {
      scopeType: 'TENANT',
      runtimeView: true,
      runtimeSwitch: false,
      runtimeCustomize: false,
      runtimeReset: false,
      manageView: true,
      manageCreate: false,
      manageEdit: false,
      managePublish: false,
      manageArchive: false,
      manageDelete: false,
      manageDuplicate: false,
      managePreview: false,
      manageRevisions: false,
      manageNavigation: false,
    };

    mockedGet.mockImplementation(async (url: string) => {
      if (url === '/common/portal/capabilities') return viewOnlyCaps;
      if (url === '/common/portal/definitions/page/schema') {
        return {schema: baseSchema, buttons: []} satisfies TableSchemaProps;
      }
      if (url === '/common/portal/definitions/page') return makePage([samplePortalRow]);
      return [];
    });

    renderWithPlatform(<PortalManagePage />);

    expect(await screen.findByText('高管门户')).toBeInTheDocument();
    expect(screen.getByText('portal_exec')).toBeInTheDocument();
    // No legacy page title heading, segmented filter, or top search bar
    expect(screen.queryByRole('heading', {name: '门户配置'})).not.toBeInTheDocument();
    expect(screen.queryByPlaceholderText('按门户名称或编码搜索')).not.toBeInTheDocument();
    // Fail-closed: zero write buttons exposed when schema returns empty buttons
    expect(screen.queryByRole('button', {name: /新建门户/})).not.toBeInTheDocument();
    expect(screen.queryByRole('button', {name: /编排布局/})).not.toBeInTheDocument();
    expect(screen.queryByRole('button', {name: /删除门户/})).not.toBeInTheDocument();
  });

  it('opens template picker ResourceDrawer when clicking server-authorized add button', async () => {
    const user = userEvent.setup();
    const fullCaps: PortalCapabilitiesView = {
      scopeType: 'TENANT',
      runtimeView: true,
      runtimeSwitch: true,
      runtimeCustomize: true,
      runtimeReset: true,
      manageView: true,
      manageCreate: true,
      manageEdit: true,
      managePublish: true,
      manageArchive: true,
      manageDelete: true,
      manageDuplicate: true,
      managePreview: true,
      manageRevisions: true,
      manageNavigation: true,
    };
    const schemaWithButtons: TableSchemaProps = {
      schema: baseSchema,
      buttons: [
        {
          key: 'add',
          title: '新建门户',
          icon: 'PlusCircleOutlined',
          sort: 0,
          argumentMinSize: 0,
          argumentMaxSize: 0,
          type: 'primary',
        },
        {
          key: 'navigation',
          title: '目录与菜单',
          icon: 'ApartmentOutlined',
          sort: 1,
          argumentMinSize: 0,
          argumentMaxSize: 0,
        },
        {
          key: 'edit',
          title: '编排布局',
          icon: 'EditOutlined',
          sort: 2,
          argumentMinSize: 1,
          argumentMaxSize: 1,
        },
        {
          key: 'publish',
          title: '发布门户',
          icon: 'RocketOutlined',
          sort: 3,
          argumentMinSize: 1,
          argumentMaxSize: 1,
        },
        {
          key: 'archive',
          title: '下线归档',
          icon: 'StopOutlined',
          sort: 4,
          argumentMinSize: 1,
          argumentMaxSize: 1,
        },
      ],
    };

    mockedGet.mockImplementation(async (url: string) => {
      if (url === '/common/portal/capabilities') return fullCaps;
      if (url === '/common/portal/definitions/page/schema') return schemaWithButtons;
      if (url === '/common/portal/definitions/page') return makePage([samplePortalRow]);
      if (url === '/common/portal/templates') return [];
      if (url === '/common/portal/widgets') return [];
      if (url === '/common/portal/audience/organizations') return [];
      return [];
    });

    renderWithPlatform(<PortalManagePage />);

    expect(await screen.findByText('高管门户')).toBeInTheDocument();
    const addButton = screen.getByRole('button', {name: /新建门户/});
    await user.click(addButton);

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('选择门户模板')).toBeInTheDocument();
  });
});
