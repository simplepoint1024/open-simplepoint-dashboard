import {act, fireEvent, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import PortalRenderer from './PortalRenderer';
import PortalWidgetFrame from './PortalWidgetFrame';
import {
  getPortalWidgetRenderer,
  listRegisteredPortalWidgets,
  PortalWidgetErrorBoundary,
  PortalWidgetHost,
  registerPortalWidget,
  type PortalWidgetRenderer,
} from './registry';
import {
  PORTAL_CONTRACT_VERSION,
  type ActivePortalBundleView,
  type PortalSwitchOptionView,
  type PortalWidgetContext,
  type PortalWidgetInstance,
} from './types';

function makeContext(overrides: Partial<PortalWidgetContext> = {}): PortalWidgetContext {
  return {
    locale: 'zh-CN',
    t: (_key, fallback, vars) => {
      let text = fallback ?? _key;
      if (vars) {
        for (const [k, v] of Object.entries(vars)) {
          text = text.replace(`{{${k}}}`, String(v)).replace(`{${k}}`, String(v));
        }
      }
      return text;
    },
    designMode: false,
    customizeMode: false,
    navigate: vi.fn(),
    routes: [],
    ...overrides,
  };
}

function makeWidget(overrides: Partial<PortalWidgetInstance> = {}): PortalWidgetInstance {
  return {
    instanceId: 'w-1',
    widgetType: 'test.echo',
    title: '测试区块',
    layout: {span: 12, minHeight: 200, order: 0},
    mobile: {visible: true, order: 0, mode: 'FULL'},
    locked: false,
    config: {},
    ...overrides,
  };
}

function makePortalOption(overrides: Partial<PortalSwitchOptionView> = {}): PortalSwitchOptionView {
  return {
    id: 'portal-1',
    code: 'MAIN',
    name: '主工作台',
    description: '默认工作台门户',
    priority: 1,
    systemDefault: true,
    allowUserCustomization: true,
    ...overrides,
  };
}

function makeBundle(overrides: Partial<ActivePortalBundleView> = {}): ActivePortalBundleView {
  const defaultPortal = makePortalOption();
  const widgets = [makeWidget()];
  const doc = {
    contractVersion: PORTAL_CONTRACT_VERSION,
    layout: {columns: 24, rowHeight: 40, gap: 16},
    widgets,
  };
  return {
    activePortal: defaultPortal,
    availablePortals: [defaultPortal],
    baseDocument: doc,
    effectiveDocument: doc,
    personalOverlay: {
      portalId: defaultPortal.id,
      hiddenInstanceIds: [],
      widgetOrder: [],
      widgetSpans: {},
      mobileHiddenInstanceIds: [],
      mobileWidgetOrder: [],
      widgetConfigOverrides: {},
    },
    canCustomize: true,
    canManage: false,
    fallback: false,
    widgetCatalog: [],
    capabilities: {
      scopeType: 'TENANT',
      runtimeView: true,
      runtimeSwitch: true,
      runtimeCustomize: true,
      runtimeReset: true,
      manageView: Boolean(overrides.canManage),
      manageCreate: false,
      manageEdit: false,
      managePublish: false,
      manageArchive: false,
      manageDelete: false,
      manageDuplicate: false,
      managePreview: false,
      manageRevisions: false,
      manageNavigation: false,
    },
    ...overrides,
  };
}

describe('Portal registry & PortalWidgetErrorBoundary', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('registers, resolves, and lists local portal widget renderers', () => {
    const CustomWidget: PortalWidgetRenderer = ({instance}) => (
      <div data-testid="registered-widget">{instance.title}</div>
    );

    registerPortalWidget('test.registry.lookup', CustomWidget);

    expect(getPortalWidgetRenderer('test.registry.lookup')).toBe(CustomWidget);
    expect(listRegisteredPortalWidgets()).toContain('test.registry.lookup');
    expect(getPortalWidgetRenderer('test.registry.nonexistent')).toBeUndefined();
  });

  it('isolates thrown child render errors inside PortalWidgetErrorBoundary', () => {
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});

    function BrokenChild(): never {
      throw new Error('Widget exploded');
    }

    renderWithPlatform(
      <div>
        <PortalWidgetErrorBoundary title="故障区块" errorMessage="该区块渲染异常，不影响其他区块">
          <BrokenChild />
        </PortalWidgetErrorBoundary>
        <div data-testid="healthy-sibling">正常区块</div>
      </div>,
    );

    expect(screen.getByText('故障区块')).toBeInTheDocument();
    expect(screen.getByText('该区块渲染异常，不影响其他区块')).toBeInTheDocument();
    expect(screen.getByTestId('healthy-sibling')).toHaveTextContent('正常区块');
    expect(warnSpy).toHaveBeenCalled();
    expect(errorSpy).toHaveBeenCalled();
  });

  it('resolves PortalWidgetHost in priority order: hostSlots -> remote -> local -> fallback alert', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const LocalRenderer: PortalWidgetRenderer = ({instance}) => (
      <div data-testid="local-widget">Local:{instance.title}</div>
    );
    const RemoteRenderer: PortalWidgetRenderer = ({instance}) => (
      <div data-testid="remote-widget">Remote:{instance.title}</div>
    );
    registerPortalWidget('test.host.priority', LocalRenderer);

    const instance = makeWidget({widgetType: 'test.host.priority', title: '优先级区块'});

    // 1. Host slot overrides everything
    const {rerender} = renderWithPlatform(
      <PortalWidgetHost
        instance={instance}
        context={makeContext({
          hostSlots: {
            'test.host.priority': () => <div data-testid="host-slot">HostSlot</div>,
          },
        })}
      />,
    );
    expect(screen.getByTestId('host-slot')).toHaveTextContent('HostSlot');

    // 2. Remote component loads via Suspense when not in designMode
    const remoteLoader = vi.fn(async () => ({default: RemoteRenderer}));
    rerender(
      <PortalWidgetHost
        instance={instance}
        definition={{
          widgetType: 'test.host.priority',
          version: '1',
          category: 'EXTENSION',
          title: 'Remote',
          defaultLayout: {span: 12, order: 0},
          defaultMobile: {visible: true, order: 0, mode: 'FULL'},
          requiredAuthorities: [],
          remoteComponent: 'remote/SuccessWidget',
          supportedClients: ['WEB'],
          configurable: false,
          allowMultiple: true,
          builtin: false,
        }}
        context={makeContext({loadRemoteWidget: remoteLoader})}
      />,
    );

    await waitFor(() => {
      expect(screen.getByTestId('remote-widget')).toHaveTextContent('Remote:优先级区块');
    });

    // 3. Failed remote component falls back gracefully to local renderer
    const failingLoader = vi.fn(async () => {
      throw new Error('Remote chunk unavailable');
    });
    rerender(
      <PortalWidgetHost
        instance={instance}
        definition={{
          widgetType: 'test.host.priority',
          version: '1',
          category: 'EXTENSION',
          title: 'RemoteFail',
          defaultLayout: {span: 12, order: 0},
          defaultMobile: {visible: true, order: 0, mode: 'FULL'},
          requiredAuthorities: [],
          remoteComponent: 'remote/FailWithFallback',
          supportedClients: ['WEB'],
          configurable: false,
          allowMultiple: true,
          builtin: false,
        }}
        context={makeContext({loadRemoteWidget: failingLoader})}
      />,
    );

    await waitFor(() => {
      expect(screen.getByTestId('local-widget')).toHaveTextContent('Local:优先级区块');
    });
    expect(warnSpy).toHaveBeenCalled();

    // 4. Failed remote component with no local renderer shows warning Alert
    rerender(
      <PortalWidgetHost
        instance={makeWidget({widgetType: 'test.host.no-local', title: '仅远程区块'})}
        definition={{
          widgetType: 'test.host.no-local',
          version: '1',
          category: 'EXTENSION',
          title: 'RemoteOnly',
          defaultLayout: {span: 12, order: 0},
          defaultMobile: {visible: true, order: 0, mode: 'FULL'},
          requiredAuthorities: [],
          remoteComponent: 'remote/StrictFailWidget',
          supportedClients: ['WEB'],
          configurable: false,
          allowMultiple: true,
          builtin: false,
        }}
        context={makeContext({loadRemoteWidget: failingLoader})}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('扩展组件加载失败，不影响其他区块正常使用')).toBeInTheDocument();
    });

    // 5. Unregistered widget without remote shows info Alert with widgetType description
    rerender(
      <PortalWidgetHost
        instance={makeWidget({widgetType: 'unknown.plugin.widget', title: '未知插件'})}
        context={makeContext()}
      />,
    );

    expect(screen.getByText('扩展组件未注册或加载失败')).toBeInTheDocument();
    expect(screen.getByText('unknown.plugin.widget')).toBeInTheDocument();
  });
});

describe('PortalRenderer & TabContainerPortalWidget', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
    registerPortalWidget('test.echo', ({instance}) => (
      <div data-testid={`widget-${instance.instanceId}`}>
        {instance.title}:{String(instance.config.note ?? '')}
      </div>
    ));
    registerPortalWidget('test.crash', () => {
      throw new Error('Intentional widget crash');
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('renders grid layout spans, isolates a crashing widget, and renders empty state when no widgets exist', () => {
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});

    const widgets = [
      makeWidget({instanceId: 'w-left', title: '左侧卡片', layout: {span: 8, minHeight: 240, order: 0}, config: {note: 'OK'}}),
      makeWidget({instanceId: 'w-boom', widgetType: 'test.crash', title: '异常卡片', layout: {span: 16, minHeight: 180, order: 1}}),
    ];
    const doc = {contractVersion: PORTAL_CONTRACT_VERSION, layout: {columns: 24, rowHeight: 40, gap: 16}, widgets};

    const {container, rerender} = renderWithPlatform(
      <PortalRenderer
        bundle={makeBundle({baseDocument: doc, effectiveDocument: doc})}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
      />,
    );

    const gridItems = container.querySelectorAll<HTMLElement>('.sp-portal-grid-item');
    expect(gridItems).toHaveLength(2);
    expect(gridItems[0].style.gridColumn).toBe('span 8');
    expect(gridItems[0].style.minHeight).toBe('240px');
    expect(gridItems[1].style.gridColumn).toBe('span 16');

    expect(screen.getByTestId('widget-w-left')).toHaveTextContent('左侧卡片:OK');
    expect(screen.getByText('异常卡片')).toBeInTheDocument();
    expect(screen.getByText('扩展组件加载失败，不影响其他区块正常使用')).toBeInTheDocument();
    expect(warnSpy).toHaveBeenCalled();
    expect(errorSpy).toHaveBeenCalled();

    // Empty widget document shows Empty placeholder
    const emptyDoc = {contractVersion: PORTAL_CONTRACT_VERSION, layout: {columns: 24, rowHeight: 40, gap: 16}, widgets: []};
    rerender(
      <PortalRenderer
        bundle={makeBundle({baseDocument: emptyDoc, effectiveDocument: emptyDoc})}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
      />,
    );
    expect(screen.getByText('当前门户暂无可展示区块')).toBeInTheDocument();
  });

  it('renders layout.tabs container widget, switches tabs on click, and excludes nested layout.tabs', async () => {
    const user = userEvent.setup();
    const tabsWidget = makeWidget({
      instanceId: 'w-tabs',
      widgetType: 'layout.tabs',
      title: '聚合页签',
      layout: {span: 24, order: 0},
      config: {
        tabs: [
          {tabId: 'tab-1', title: '待办视图', widgetType: 'test.echo', config: {note: '第一页内容'}},
          {tabId: 'tab-2', title: '报表视图', widgetType: 'test.echo', config: {note: '第二页内容'}},
          // Nested layout.tabs must be filtered out
          {tabId: 'tab-nested', title: '嵌套非法页签', widgetType: 'layout.tabs', config: {}},
        ],
      },
    });
    const doc = {contractVersion: PORTAL_CONTRACT_VERSION, layout: {columns: 24, rowHeight: 40, gap: 16}, widgets: [tabsWidget]};

    renderWithPlatform(
      <PortalRenderer
        bundle={makeBundle({baseDocument: doc, effectiveDocument: doc})}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
      />,
    );

    expect(screen.getByText('聚合页签')).toBeInTheDocument();
    expect(screen.getByRole('tab', {name: '待办视图'})).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('tab', {name: '报表视图'})).toHaveAttribute('aria-selected', 'false');
    expect(screen.queryByRole('tab', {name: '嵌套非法页签'})).not.toBeInTheDocument();
    expect(screen.getByTestId('widget-w-tabs__tab-1')).toHaveTextContent('待办视图:第一页内容');

    await user.click(screen.getByRole('tab', {name: '报表视图'}));
    expect(screen.getByRole('tab', {name: '报表视图'})).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByTestId('widget-w-tabs__tab-2')).toHaveTextContent('报表视图:第二页内容');
  });

  it('supports expanding dock, filtering & switching portals, and calling onOpenManage', async () => {
    const user = userEvent.setup();
    const onSwitchPortal = vi.fn(async () => {});
    const onOpenManage = vi.fn();

    const portals: PortalSwitchOptionView[] = [
      makePortalOption({id: 'p-1', code: 'EXEC', name: '高管驾驶舱', description: '经营总览', priority: 1}),
      makePortalOption({id: 'p-2', code: 'HR', name: '人事工作台', description: '考勤与薪酬', priority: 2}),
      makePortalOption({id: 'p-3', code: 'FIN', name: '财务工作台', description: '报销审批', priority: 3}),
      makePortalOption({id: 'p-4', code: 'OPS', name: '运维工作台', description: '系统健康', priority: 4}),
      makePortalOption({id: 'p-5', code: 'SALES', name: '销售门户', description: '商机线索', priority: 5}),
    ];

    renderWithPlatform(
      <PortalRenderer
        bundle={makeBundle({
          activePortal: portals[0],
          availablePortals: portals,
          canManage: true,
        })}
        context={makeContext()}
        onSwitchPortal={onSwitchPortal}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
        onOpenManage={onOpenManage}
      />,
    );

    // Expand floating dock
    await user.click(screen.getByRole('button', {name: '展开门户操作'}));

    // Open portal switcher drawer
    await user.click(screen.getByRole('button', {name: '切换门户'}));

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('切换工作台门户')).toBeInTheDocument();

    // More than 4 portals renders search input
    const searchInput = within(drawer).getByPlaceholderText('搜索门户名称或说明');
    await user.type(searchInput, '销售');

    expect(within(drawer).getByText('销售门户')).toBeInTheDocument();
    expect(within(drawer).queryByText('财务工作台')).not.toBeInTheDocument();

    // Switch via keyboard Enter on portal card
    const salesCard = within(drawer).getByRole('button', {name: /销售门户/});
    fireEvent.keyDown(salesCard, {key: 'Enter'});

    await waitFor(() => {
      expect(onSwitchPortal).toHaveBeenCalledTimes(1);
      expect(onSwitchPortal).toHaveBeenCalledWith('p-5');
    });

    // Re-expand dock and trigger manage callback
    await user.click(screen.getByRole('button', {name: '展开门户操作'}));
    await user.click(screen.getByRole('button', {name: '管理门户'}));
    expect(onOpenManage).toHaveBeenCalledTimes(1);
  });

  it('supports personal customize mode: cycle span, protect locked widgets, hide/restore, save overlay, and reset', async () => {
    const user = userEvent.setup();
    const onSavePersonalOverlay = vi.fn(async () => {});
    const onResetPersonalOverlay = vi.fn(async () => {});

    const lockedWidget = makeWidget({
      instanceId: 'w-locked',
      title: '核心公告',
      locked: true,
      layout: {span: 12, order: 0},
    });
    const flexWidget = makeWidget({
      instanceId: 'w-flex',
      title: '快捷待办',
      locked: false,
      layout: {span: 12, order: 1},
    });
    const doc = {
      contractVersion: PORTAL_CONTRACT_VERSION,
      layout: {columns: 24, rowHeight: 40, gap: 16},
      widgets: [lockedWidget, flexWidget],
    };

    renderWithPlatform(
      <PortalRenderer
        bundle={makeBundle({baseDocument: doc, effectiveDocument: doc, canCustomize: true})}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={onSavePersonalOverlay}
        onResetPersonalOverlay={onResetPersonalOverlay}
      />,
    );

    // Enter customize mode through dock
    await user.click(screen.getByRole('button', {name: '展开门户操作'}));
    await user.click(screen.getByRole('button', {name: '自定义门户'}));

    expect(screen.getByText('已锁定')).toBeInTheDocument();
    // Only the unlocked widget has span/hide controls
    const spanBtn = screen.getByRole('button', {name: /12\/24/});
    await user.click(spanBtn);
    expect(screen.getByRole('button', {name: /16\/24/})).toBeInTheDocument();

    // Hide the unlocked widget (match tile's "隐藏" action, not banner's "已隐藏区块 (0)")
    const getHideButton = () =>
      screen.getByRole('button', {name: /^(?:eye-invisible\s+)?隐\s*藏$/});
    await user.click(getHideButton());
    expect(screen.queryByTestId('widget-w-flex')).not.toBeInTheDocument();
    expect(screen.getByRole('button', {name: /已隐藏区块 \(1\)/})).toBeInTheDocument();

    // Open hidden widgets drawer and restore it
    await user.click(screen.getByRole('button', {name: /已隐藏区块 \(1\)/}));
    const hiddenDrawer = await waitFor(() => screen.getByRole('dialog'));
    await user.click(within(hiddenDrawer).getByRole('button', {name: /重新显示/}));
    expect(screen.getByTestId('widget-w-flex')).toBeInTheDocument();

    // Close hidden drawer so banner buttons are unobstructed, hide again and save
    const closeHiddenBtn = within(hiddenDrawer).getByRole('button', {name: /Close/i});
    await user.click(closeHiddenBtn);
    await user.click(getHideButton());
    await user.click(screen.getByRole('button', {name: /保存个人布局/}));

    await waitFor(() => {
      expect(onSavePersonalOverlay).toHaveBeenCalledTimes(1);
    });
    expect(onSavePersonalOverlay).toHaveBeenCalledWith(
      'portal-1',
      expect.objectContaining({
        hiddenInstanceIds: ['w-flex'],
      }),
    );

    // Re-enter customize mode and confirm reset
    await user.click(screen.getByRole('button', {name: '展开门户操作'}));
    await user.click(screen.getByRole('button', {name: '自定义门户'}));
    await user.click(screen.getByRole('button', {name: /恢复默认门户/}));

    const confirmDialog = await waitFor(() => screen.getByRole('dialog'));
    expect(confirmDialog).toHaveTextContent('恢复默认门户布局？');
    const okButton = within(confirmDialog).getByRole('button', {name: /OK|确\s*定/i});
    await user.click(okButton);

    await waitFor(() => {
      expect(onResetPersonalOverlay).toHaveBeenCalledTimes(1);
      expect(onResetPersonalOverlay).toHaveBeenCalledWith('portal-1');
    });
  });

  it('triggers manual and auto refresh in PortalWidgetFrame outside designMode', () => {
    vi.useFakeTimers();
    const onRefresh = vi.fn();

    renderWithPlatform(
      <PortalWidgetFrame
        instance={makeWidget({refreshIntervalSeconds: 30})}
        context={makeContext({designMode: false})}
        icon="AppstoreOutlined"
        title="实时指标"
        onRefresh={onRefresh}
      >
        <div>指标详情</div>
      </PortalWidgetFrame>,
    );

    expect(screen.getByText('30s')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', {name: /刷\s*新/}));
    expect(onRefresh).toHaveBeenCalledTimes(1);

    act(() => {
      vi.advanceTimersByTime(30_000);
    });
    expect(onRefresh).toHaveBeenCalledTimes(2);
  });

  it('renders empty state gracefully instead of throwing when backend returns an incomplete bundle', () => {
    const incompleteBundle = {} as ActivePortalBundleView;
    renderWithPlatform(
      <PortalRenderer
        bundle={incompleteBundle}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
      />,
    );

    expect(screen.getByText('当前门户暂无可展示区块')).toBeInTheDocument();
  });

  it('enforces Fail-Closed dock capabilities when server capabilities are absent or denied', () => {
    const portals: PortalSwitchOptionView[] = [
      makePortalOption({id: 'p-1', code: 'A', name: '门户 A'}),
      makePortalOption({id: 'p-2', code: 'B', name: '门户 B'}),
    ];
    renderWithPlatform(
      <PortalRenderer
        bundle={makeBundle({
          activePortal: portals[0],
          availablePortals: portals,
          canCustomize: true,
          canManage: false,
          capabilities: undefined,
        })}
        context={makeContext()}
        onSwitchPortal={vi.fn(async () => {})}
        onSavePersonalOverlay={vi.fn(async () => {})}
        onResetPersonalOverlay={vi.fn(async () => {})}
      />,
    );

    // Without explicit server capabilities, dock actions must be hidden Fail-Closed.
    expect(screen.queryByRole('button', {name: '展开门户操作'})).not.toBeInTheDocument();
  });
});
