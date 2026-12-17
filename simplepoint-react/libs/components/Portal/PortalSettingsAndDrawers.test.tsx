import {fireEvent, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import * as portalApi from './api';
import type {PortalDesignerMeta} from './PortalDesigner';
import PortalNavigationDrawer from './PortalNavigationDrawer';
import PortalRevisionDrawer from './PortalRevisionDrawer';
import {PortalSettingsModal, toPortalDesignerMeta} from './PortalSettingsModal';
import {
  PORTAL_CONTRACT_VERSION,
  type PortalDefinitionView,
  type PortalNavigationView,
  type PortalRevisionView,
} from './types';

const translate = (_key: string, fallback?: string) => fallback ?? _key;

function makeMeta(overrides: Partial<PortalDesignerMeta> = {}): PortalDesignerMeta {
  return {
    id: 'portal-1',
    scopeType: 'TENANT',
    code: 'portal_exec',
    name: '高管门户',
    nameLocalization: {
      defaultValue: '高管门户',
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': '高管门户', 'en-US': 'Executive Portal'},
    },
    description: '经营驾驶舱门户',
    descriptionLocalization: {
      defaultValue: '经营驾驶舱门户',
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': '经营驾驶舱门户'},
    },
    icon: 'DashboardOutlined',
    priority: 100,
    allowUserCustomization: true,
    showInHomeSwitcher: true,
    resourceCode: 'portal.page.exec',
    effectiveFrom: null,
    effectiveTo: null,
    audience: {
      scope: 'ALL',
      roleAuthorities: [],
      departmentIds: [],
      includeSubDepartments: true,
    },
    version: 1,
    ...overrides,
  };
}

describe('PortalSettingsModal (ResourceDrawer + SForm)', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('maps PortalDefinitionView via toPortalDesignerMeta', () => {
    const detail: PortalDefinitionView = {
      id: 'p-1',
      tenantId: 't-1',
      scopeType: 'TENANT',
      code: 'portal_ops',
      name: '运维门户',
      icon: 'AppstoreOutlined',
      priority: 80,
      status: 'PUBLISHED',
      audience: {scope: 'ALL', roleAuthorities: [], departmentIds: [], includeSubDepartments: true},
      draftDocument: {
        contractVersion: PORTAL_CONTRACT_VERSION,
        layout: {columns: 24, rowHeight: 72, gap: 16},
        widgets: [],
      },
      allowUserCustomization: false,
      showInHomeSwitcher: false,
      resourceCode: 'portal.page.ops',
      version: 3,
    };
    const mapped = toPortalDesignerMeta(detail);
    expect(mapped.code).toBe('portal_ops');
    expect(mapped.priority).toBe(80);
    expect(mapped.resourceCode).toBe('portal.page.ops');
    expect(mapped.effectiveFrom).toBeNull();
  });

  it('renders inside ResourceDrawer with SForm, submits updated metadata, and discards on cancel', async () => {
    const user = userEvent.setup();
    let currentMeta = makeMeta();
    const onChangeMeta = vi.fn(updater => {
      currentMeta = typeof updater === 'function' ? updater(currentMeta) : updater;
    });
    const onClose = vi.fn();

    renderWithPlatform(
      <PortalSettingsModal
        open
        meta={currentMeta}
        locale="zh-CN"
        isTenantScope
        orgTreeData={[
          {
            value: 'org-hq',
            title: '总部',
            children: [{value: 'org-sales', title: '营销中心', children: []}],
          },
        ]}
        t={translate}
        onChangeMeta={onChangeMeta}
        onClose={onClose}
      />,
    );

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('门户属性与受众')).toBeInTheDocument();
    expect(within(drawer).getByText('portal.page.exec')).toBeInTheDocument();
    expect(screen.getByRole('separator')).toBeInTheDocument();

    // Wait for lazy SForm to hydrate the code input
    const codeInput = await waitFor(
      () => within(drawer).getByPlaceholderText('portal_exec') as HTMLInputElement,
    );
    expect(codeInput.value).toBe('portal_exec');

    fireEvent.change(codeInput, {target: {value: 'portal_exec_v2'}});

    const applyButton = within(drawer).getByRole('button', {name: /确\s*定/});
    await user.click(applyButton);

    await waitFor(() => {
      expect(onChangeMeta).toHaveBeenCalledTimes(1);
      expect(onClose).toHaveBeenCalledTimes(1);
    });
    expect(currentMeta.code).toBe('portal_exec_v2');
    expect(currentMeta.name).toBe('高管门户');

    // Clicking cancel closes without calling onChangeMeta again
    const cancelButton = within(drawer).getByRole('button', {name: /取\s*消/});
    await user.click(cancelButton);
    expect(onClose).toHaveBeenCalledTimes(2);
    expect(onChangeMeta).toHaveBeenCalledTimes(1);
  });

  it('validates invalid portal code and effective window and shows RBAC hint for TARGETED scope', async () => {
    const user = userEvent.setup();
    const onChangeMeta = vi.fn();
    const onClose = vi.fn();

    renderWithPlatform(
      <PortalSettingsModal
        open
        meta={makeMeta({
          code: '!',
          effectiveFrom: '2026-12-20T00:00:00Z',
          effectiveTo: '2026-12-10T00:00:00Z',
          audience: {
            scope: 'TARGETED',
            roleAuthorities: ['ROLE_EXEC'],
            departmentIds: ['org-sales', 'org-legacy'],
            includeSubDepartments: true,
          },
        })}
        locale="zh-CN"
        isTenantScope
        orgTreeData={[{value: 'org-sales', title: '营销中心', children: []}]}
        t={translate}
        onChangeMeta={onChangeMeta}
        onClose={onClose}
      />,
    );

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText(/定向门户发布后将自动注册为托管资源/)).toBeInTheDocument();

    await waitFor(() => expect(within(drawer).getByPlaceholderText('portal_exec')).toBeInTheDocument());

    await user.click(within(drawer).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(
        within(drawer).getByText(
          /门户编码须为 2-64 位字母、数字、下划线或连字符/,
        ),
      ).toBeInTheDocument();
      expect(within(drawer).getByText(/生效开始时间必须早于失效结束时间/)).toBeInTheDocument();
    });
    expect(onChangeMeta).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();
  });
});

describe('PortalRevisionDrawer & PortalNavigationDrawer', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('renders bounded revision DataTable inside ResourceDrawer and rolls back on confirm', async () => {
    const user = userEvent.setup();
    const revision: PortalRevisionView = {
      id: 'rev-1',
      portalId: 'portal-1',
      revisionNumber: 2,
      summary: '新增经营指标卡片',
      priority: 100,
      allowUserCustomization: true,
      audience: {scope: 'ALL', roleAuthorities: [], departmentIds: [], includeSubDepartments: true},
      document: {
        contractVersion: PORTAL_CONTRACT_VERSION,
        layout: {columns: 24, rowHeight: 72, gap: 16},
        widgets: [],
      },
      widgetCount: 4,
      createdAt: '2026-12-16T08:00:00Z',
    };
    const updatedDef: PortalDefinitionView = {
      id: 'portal-1',
      tenantId: 't-1',
      code: 'portal_exec',
      name: '高管门户',
      priority: 100,
      status: 'PUBLISHED',
      audience: revision.audience,
      draftDocument: revision.document,
      allowUserCustomization: true,
    };

    const fetchSpy = vi.spyOn(portalApi, 'fetchPortalRevisions').mockResolvedValue([revision]);
    const rollbackSpy = vi.spyOn(portalApi, 'rollbackPortalRevision').mockResolvedValue(updatedDef);
    const onRolledBack = vi.fn();
    const onClose = vi.fn();

    renderWithPlatform(
      <PortalRevisionDrawer
        open
        portalId="portal-1"
        portalName="高管门户"
        t={translate}
        onClose={onClose}
        onRolledBack={onRolledBack}
      />,
    );

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledWith('portal-1', expect.any(AbortSignal)));
    expect(await within(drawer).findByText('新增经营指标卡片')).toBeInTheDocument();
    expect(drawer.querySelector('.sp-data-table-fit')).toBeInTheDocument();

    await user.click(within(drawer).getByRole('button', {name: /恢复草稿/}));
    const dialogs = await waitFor(() => screen.getAllByRole('dialog'));
    const confirmModal = dialogs[dialogs.length - 1];
    expect(within(confirmModal).getByText('确认恢复历史快照至草稿')).toBeInTheDocument();

    await user.click(within(confirmModal).getByRole('button', {name: /确\s*认/}));

    await waitFor(() => {
      expect(rollbackSpy).toHaveBeenCalledWith('portal-1', 'rev-1', false);
      expect(onRolledBack).toHaveBeenCalledWith(updatedDef);
    });
  });

  it('renders PortalNavigationDrawer inside ResourceDrawer and saves directories and placements', async () => {
    const user = userEvent.setup();
    const navData: PortalNavigationView = {
      rootName: '企业门户',
      rootIcon: 'LayoutOutlined',
      tenantParentCode: null,
      navigationRevision: 3,
      directories: [],
      placements: [
        {
          portalId: 'portal-1',
          portalCode: 'portal_exec',
          portalName: '高管门户',
          status: 'PUBLISHED',
          resourceCode: 'portal.page.exec',
          directoryId: null,
          sortOrder: 10,
          showInHomeSwitcher: true,
        },
      ],
    };

    vi.spyOn(portalApi, 'fetchPortalNavigation').mockResolvedValue(navData);
    vi.spyOn(portalApi, 'searchPortalParentDirectories').mockResolvedValue({
      content: [{id: 'dir-sys', code: 'tenant.root', name: '企业工作台'}],
      totalElements: 1,
    });
    const saveSpy = vi.spyOn(portalApi, 'savePortalNavigation').mockResolvedValue({
      ...navData,
      navigationRevision: 4,
    });
    const onSaved = vi.fn();
    const onClose = vi.fn();

    renderWithPlatform(
      <PortalNavigationDrawer
        open
        locale="zh-CN"
        t={translate}
        onClose={onClose}
        onSaved={onSaved}
      />,
    );

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(await within(drawer).findByText('rev.3')).toBeInTheDocument();
    expect(within(drawer).getByText('高管门户')).toBeInTheDocument();
    expect(screen.getByRole('separator')).toBeInTheDocument();

    // Add a sub-directory and save
    await user.click(within(drawer).getByRole('button', {name: /新建目录/}));
    expect(within(drawer).getByDisplayValue('portal_dir_1')).toBeInTheDocument();

    await user.click(within(drawer).getByRole('button', {name: /保存并同步菜单/}));

    await waitFor(() => {
      expect(saveSpy).toHaveBeenCalledTimes(1);
      expect(onSaved).toHaveBeenCalledTimes(1);
      expect(onClose).toHaveBeenCalledTimes(1);
    });
    expect(saveSpy.mock.calls[0][0].directories).toHaveLength(1);
  });
});
