import {useUserInfo} from '@/fetches/user';
import {
  rememberedWorkspace,
  rememberWorkspace,
  selectInitialWorkspace,
  workspaceUserId,
} from '@simplepoint/shared/preferences/workspace';
import '@/App.css';
import '@simplepoint/components/Simplepoint.css';
import 'antd/dist/reset.css';

import React, {useEffect, useMemo, useRef, useState, useSyncExternalStore} from 'react';
import {HashRouter, Route, Routes, useLocation} from 'react-router';
import {App as AntApp, ConfigProvider, Modal, Result} from 'antd';
import TableActions from '@simplepoint/components/Table/Actions';
import {asyncComponent} from '@simplepoint/components/AsyncComponent';
import {QuestionCircleOutlined} from '@simplepoint/shared/types/icon';

import NavigateBar from '@/layouts/navigation-bar';
import {NotificationProvider} from '@/notifications/NotificationProvider';

import {useI18n} from '@/layouts/i18n/useI18n';
import {isHttpError} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {fetchServiceRoutes, ServiceResourceRouteResult} from '@/fetches/routes';
import {localizeRouteNames} from '@simplepoint/shared/i18n/localizedText';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useCurrentTenants} from '@/fetches/tenants';
import {getTenantId, setTenantId} from '@/store/tenant';
import {getRoleId, setRoleId} from '@/store/role';
import {setContextId} from '@/store/contextId';
import {ensureContextId} from '@simplepoint/shared/api/contextId';
import {registerFeedbackBridge} from '@simplepoint/shared/api/feedbackBridge';
import {isSessionExiting, subscribeSessionExit} from '@simplepoint/shared/api/sessionLifecycle';
import {consumeReturnHash, redirectToLogout} from '@simplepoint/shared/api/session';

import {useLocaleLoader} from '@/hooks/useLocaleLoader';
import {useSessionKeepAlive} from '@/hooks/useSessionKeepAlive';
import {useRegisterRemotes} from '@/hooks/useRegisterRemotes';
import {useRegisterPluginRemotes} from '@/hooks/useRegisterPluginRemotes';
import {useLeafRoutes} from '@/hooks/useLeafRoutes';
import {useRefreshKeyMap} from '@/hooks/useRefreshKeyMap';
import {useGlobalLoading} from '@/hooks/useGlobalLoading';
import {AppearanceContext, useAccountAppearance} from '@/appearance/useAppearance';
import {createAppearanceTheme} from '@/appearance/theme';

import {GlobalLoading} from '@/components/GlobalLoading';
import {MandatoryTwoFactorModal} from '@/components/MandatoryTwoFactorModal';
import {TitleSync} from '@/components/TitleSync';
import {collectAvailablePaths} from '@/components/availableRoutes';
import {renderRoutes} from '@/components/RouteRenderer.tsx';

export type RuntimeScopeContext = {
  scopeType?: string;
  actorRole?: string;
  tenantId?: string;
  userId?: string;
};

const RUNTIME_SCOPE_EVENT = 'sp-runtime-scope';
const ShortcutsTable = asyncComponent(() => import('@simplepoint/components/DataTable'));
const MobileWorkbench = asyncComponent(() => import('@/views/mobile'));

const HostShell: React.FC<{
  routes?: import('@/store/routes').RouteInfo[];
  leafRoutes: import('@/store/routes').RouteInfo[];
  availablePaths?: ReadonlySet<string>;
  remoteRegistryKey?: string;
  queryScopeKey: string;
  routesReady: boolean;
  refreshKeyMap: Record<string, number>;
  t: (key: string, fallback?: string) => string;
  tenantType?: 'SYSTEM' | 'PLATFORM' | 'PERSONAL' | 'ORGANIZATION';
}> = ({
  routes,
  leafRoutes,
  availablePaths,
  remoteRegistryKey,
  queryScopeKey,
  routesReady,
  refreshKeyMap,
  t,
  tenantType,
}) => {
  const location = useLocation();
  const isMobileRoute = location.pathname === '/m' || location.pathname.startsWith('/m/');

  if (isMobileRoute) {
    return (
      <Routes key={`mobile:${queryScopeKey}`}>
        <Route path="/m" element={<MobileWorkbench routes={routes ?? []} leafRoutes={leafRoutes} />} />
        <Route path="/m/:tab" element={<MobileWorkbench routes={routes ?? []} leafRoutes={leafRoutes} />} />
      </Routes>
    );
  }

  return (
    <NavigateBar data={routes} availablePaths={availablePaths} remoteRegistryKey={remoteRegistryKey}>
      <Routes key={queryScopeKey}>
        {routesReady ? renderRoutes(leafRoutes, refreshKeyMap, t, tenantType, remoteRegistryKey) : null}
      </Routes>
    </NavigateBar>
  );
};

const FeedbackBridgeRegistrar: React.FC = () => {
  const {message, modal} = AntApp.useApp();

  useEffect(() => registerFeedbackBridge({message, modal}), [message, modal]);

  return null;
};

const App: React.FC = () => {
  const {t, locale, ready: i18nReady, loading: i18nLoading} = useI18n();
  const currentLocale = useLocaleLoader(locale);

  const [shortcutsOpen, setShortcutsOpen] = useState(false);

  useEffect(() => {
    const handler = (e: KeyboardEvent) => {
      if (
        e.key === '?' &&
        !e.ctrlKey &&
        !e.metaKey &&
        !(e.target instanceof HTMLInputElement) &&
        !(e.target instanceof HTMLTextAreaElement)
      ) {
        setShortcutsOpen((prev) => !prev);
      }
    };
    window.addEventListener('keydown', handler);
    return () => window.removeEventListener('keydown', handler);
  }, []);

  useEffect(() => {
    const handler = () => setShortcutsOpen((prev) => !prev);
    window.addEventListener('sp-open-shortcuts', handler);
    return () => window.removeEventListener('sp-open-shortcuts', handler);
  }, []);

  const shortcuts = useMemo(
    () => [
      {key: 'Ctrl + K', desc: t('shortcuts.openMenuSearch', '打开菜单搜索')},
      {key: '?', desc: t('shortcuts.toggleHelp', '显示/隐藏快捷键')},
      {key: 'Ctrl + B', desc: t('shortcuts.toggleSidebar', '折叠/展开侧边栏（预留）')},
      {key: 'Ctrl + D', desc: t('shortcuts.toggleTheme', '切换深色/浅色模式（预留）')},
      {key: 'Ctrl + W', desc: t('shortcuts.closeCurrentTab', '关闭当前标签页（预留）')},
      {key: 'F11', desc: t('shortcuts.toggleFullscreen', '全屏/退出全屏')},
      {key: 'Alt + ←', desc: t('shortcuts.browserBack', '返回上一页（浏览器）')},
    ],
    [t],
  );

  // Restore only after resolving the account and its current memberships.
  const sessionExiting = useSyncExternalStore(subscribeSessionExit, isSessionExiting, () => false);
  const workspaceUserQuery = useUserInfo();
  const workspaceOwner =
    !sessionExiting && workspaceUserQuery.isFetchedAfterMount ? workspaceUserId(workspaceUserQuery.data) : undefined;
  const requiresTwoFactorSetup = Boolean(
    !sessionExiting &&
      workspaceOwner &&
      workspaceUserQuery.data?.twoFactorSetupRequired === true &&
      workspaceUserQuery.data?.twoFactorEnabled !== true,
  );
  const sessionWatch = useSessionKeepAlive(Boolean(workspaceOwner) && !sessionExiting, workspaceUserQuery.data);
  // Capture the initial hash before HashRouter's root <Navigate to="/dashboard" replace /> runs.
  const landingHashRef = useRef<string>(typeof window !== 'undefined' ? window.location.hash : '');
  const restoredReturnHashRef = useRef(false);
  useEffect(() => {
    if (!workspaceOwner || restoredReturnHashRef.current) return;
    restoredReturnHashRef.current = true;
    const landingHash = landingHashRef.current;
    if (!landingHash || landingHash === '#' || landingHash === '#/') {
      const target = consumeReturnHash();
      if (target) {
        window.location.hash = target;
      }
    } else {
      // Clear any stale saved route when the user already navigated directly to a deep link.
      consumeReturnHash();
    }
  }, [workspaceOwner]);
  const appearance = useAccountAppearance(workspaceUserQuery.isSuccess ? workspaceOwner : undefined);
  const {preset, size} = appearance.appearance;
  const {resolvedMode} = appearance;
  const platformTheme = useMemo(() => createAppearanceTheme(preset, resolvedMode), [preset, resolvedMode]);
  const [restoredWorkspaceOwner, setRestoredWorkspaceOwner] = useState<string>();
  const [tenantId, setTenantIdState] = useState<string | undefined>(() => getTenantId());
  const [roleId, setRoleIdState] = useState<string | undefined>(() => getRoleId(getTenantId()));
  const [contextReady, setContextReady] = useState(false);
  const queryScope = useQueryScope();
  const [scopeTenantId, scopeRoleId, scopeContextId] = queryScope;
  const contextId = scopeContextId ?? undefined;
  const contextRequestSeq = useRef(0);
  // Start a non-persisting authorization-context preflight once at boot in parallel with
  // /userinfo and /common/tenants/current for returning workspaces so reloads avoid an extra
  // serial RTT. The result is adopted only after membership validation confirms the workspace.
  const initialContextPreflightStartedRef = useRef(false);
  const initialContextPreflightRef = useRef<{
    tenantId: string;
    roleId?: string;
    promise: Promise<string | undefined>;
  } | null>(null);
  useEffect(() => {
    if (initialContextPreflightStartedRef.current) return;
    initialContextPreflightStartedRef.current = true;
    const storedTenant = getTenantId();
    if (!storedTenant || isSessionExiting()) return;
    const storedRole = getRoleId(storedTenant);
    initialContextPreflightRef.current = {
      tenantId: storedTenant,
      roleId: storedRole,
      promise: ensureContextId(storedTenant, {
        force: true,
        roleId: storedRole,
        persist: false,
      }),
    };
  }, []);
  const {
    data: currentTenants,
    isLoading: tenantsLoading,
    isFetching: tenantsFetching,
    isError: tenantsFailed,
    error: tenantsError,
    refetch: refetchTenants,
  } = useCurrentTenants();
  const revalidatedTenantRef = useRef<string | undefined>(undefined);
  const selectedTenantExists = useMemo(() => {
    if (!workspaceOwner || restoredWorkspaceOwner !== workspaceOwner || !tenantId || !currentTenants) return false;
    return currentTenants.some((tenant) => tenant.tenantId === tenantId);
  }, [tenantId, currentTenants, workspaceOwner, restoredWorkspaceOwner]);

  // 当前选中租户的类型（用于路由鉴权：PERSONAL 租户访问 requireOrgTenant 路由时显示错误页）
  const currentTenantType = useMemo(() => {
    if (!tenantId || !currentTenants) return undefined;
    return currentTenants.find((t) => t.tenantId === tenantId)?.tenantType;
  }, [tenantId, currentTenants]);

  useEffect(() => {
    // Use the same active storage snapshot as query keys, including changes
    // made in another tab. Ignore event payloads for inactive workspaces.
    setTenantIdState(scopeTenantId ?? undefined);
    setRoleIdState(scopeRoleId ?? undefined);
    setContextReady(false);
  }, [scopeTenantId, scopeRoleId]);

  useEffect(() => {
    if (isSessionExiting() || !currentTenants || !workspaceOwner) return;
    const availableIds = currentTenants.map((tenant) => tenant.tenantId);
    if (restoredWorkspaceOwner !== workspaceOwner) {
      const remembered = rememberedWorkspace(workspaceOwner);
      const candidate = remembered ?? tenantId;
      if (tenantsFetching && candidate && !availableIds.includes(candidate)) {
        return;
      }
      const next = selectInitialWorkspace(remembered, tenantId, availableIds);
      setTenantId(next);
      rememberWorkspace(workspaceOwner, next);
      setTenantIdState(next);
      setRestoredWorkspaceOwner(workspaceOwner);
      return;
    }

    if (selectedTenantExists) {
      revalidatedTenantRef.current = undefined;
      return;
    }

    if (tenantsFetching) return;

    if (tenantId && revalidatedTenantRef.current !== tenantId) {
      revalidatedTenantRef.current = tenantId;
      void refetchTenants();
      return;
    }

    if (tenantId) {
      setContextId(undefined, tenantId);
      setRoleId(undefined, tenantId);
    }

    const first = currentTenants[0]?.tenantId;
    if (first) {
      setTenantId(first);
      setTenantIdState(first);
      return;
    }

    if (tenantId) {
      setTenantId(undefined);
      setTenantIdState(undefined);
      setContextId(undefined);
    }
  }, [
    tenantId,
    currentTenants,
    selectedTenantExists,
    workspaceOwner,
    restoredWorkspaceOwner,
    tenantsFetching,
    refetchTenants,
  ]);

  // 2) 上下文其次：tenant 确定后，优先加载/刷新 contextId
  useEffect(() => {
    let cancelled = false;
    const requestSeq = ++contextRequestSeq.current;
    const activeTenantId = selectedTenantExists ? tenantId : undefined;
    const run = async () => {
      setContextReady(false);

      if (isSessionExiting() || !activeTenantId) return;

      const activeRoleId = roleId;
      const preflight = initialContextPreflightRef.current;
      initialContextPreflightRef.current = null;
      let ctxId: string | undefined;
      if (preflight && preflight.tenantId === activeTenantId && (preflight.roleId ?? '') === (activeRoleId ?? '')) {
        ctxId = await preflight.promise;
      }
      if (!ctxId) {
        ctxId = await ensureContextId(activeTenantId, {force: true, roleId: activeRoleId});
      }
      if (isSessionExiting() || cancelled || contextRequestSeq.current !== requestSeq) return;
      if (getTenantId() !== activeTenantId) return;

      const storedRoleId = getRoleId(activeTenantId);
      if ((storedRoleId ?? '') !== (activeRoleId ?? '')) {
        // 角色存储与 React 状态在同一次工作空间切换中可能短暂错位。
        // 主动同步状态并触发下一轮上下文加载，避免 contextReady 永久为 false。
        setRoleIdState(storedRoleId);
        return;
      }

      setContextId(ctxId, activeTenantId, activeRoleId);
      setContextReady(true);
    };
    void run();
    return () => {
      cancelled = true;
    };
  }, [tenantId, roleId, selectedTenantExists]);

  // 3) 路由/菜单最后：必须在 contextId ready 后再加载
  const routesEnabled = Boolean(
    selectedTenantExists && contextReady && (tenantId ?? null) === scopeTenantId && (roleId ?? null) === scopeRoleId,
  );
  const {
    data: rawRoutes,
    isLoading,
    isError: routesFailed,
    error: routesError,
    refetch: refetchRoutes,
  } = useData<ServiceResourceRouteResult>(
    useMemo(() => ['fetchServiceRoutes', tenantId, roleId, contextId] as const, [tenantId, roleId, contextId]),
    ({signal}) => fetchServiceRoutes(signal),
    {
      enabled: routesEnabled,
    },
  );

  const res = useMemo(
    () => (rawRoutes ? {...rawRoutes, routes: localizeRouteNames(rawRoutes.routes, locale)} : undefined),
    [rawRoutes, locale],
  );

  // 远程模块注册
  const {remoteRegistryKey, remotesReady} = useRegisterRemotes(res, isLoading);
  // Tier 2 动态远程插件注册（非阻塞：插件同步失败不阻断宿主启动）
  useRegisterPluginRemotes(routesEnabled, tenantId, remotesReady);

  useEffect(() => {
    const detail: RuntimeScopeContext = res?.authorizationContext || {};
    try {
      window.dispatchEvent(new CustomEvent(RUNTIME_SCOPE_EVENT, {detail}));
    } catch {
      // Runtime scope broadcast is advisory for subscribed remotes.
    }
  }, [res?.authorizationContext]);

  // 展平后的叶子路由
  const leafRoutes = useLeafRoutes(res?.routes);
  // 当前工作空间已注册的可访问内部路由集合，供消息/通知来源跳转校验避免 404
  const availablePaths = useMemo(
    () => (routesEnabled && res ? collectAvailablePaths(leafRoutes, currentTenantType) : undefined),
    [routesEnabled, res, leafRoutes, currentTenantType],
  );
  // 每个 path 对应的刷新 key
  const refreshKeyMap = useRefreshKeyMap();

  const bootstrapError = workspaceUserQuery.error ?? tenantsError ?? routesError;
  const redirectingToLogin =
    isHttpError(bootstrapError) && bootstrapError.status === 401 && !bootstrapError.sessionActive;
  const bootstrapFailed = (workspaceUserQuery.isError || tenantsFailed || routesFailed) && !redirectingToLogin;

  // 全局 loading 状态：租户、上下文、路由任一未就绪都保持 loading
  const showLoading = useGlobalLoading(
    i18nLoading,
    i18nReady,
    !bootstrapFailed && (isLoading || tenantsLoading || !routesEnabled || !remotesReady),
  );

  const retryBootstrap = () => {
    if (workspaceUserQuery.isError) void workspaceUserQuery.refetch();
    void refetchTenants();
    if (routesEnabled) {
      void refetchRoutes();
    }
  };

  return (
    <div className="content" style={{position: 'relative'}}>
      <AppearanceContext.Provider value={appearance}>
        <ConfigProvider locale={currentLocale} componentSize={size} theme={platformTheme}>
          <AntApp>
            <GlobalLoading visible={showLoading} text={t('loading.resources', '正在加载资源...')} />
            <FeedbackBridgeRegistrar />
            <HashRouter useTransitions={false}>
              <TitleSync leafRoutes={leafRoutes} t={t} />
              {bootstrapFailed ? (
                <div style={{minHeight: '100vh', display: 'grid', placeItems: 'center', padding: 24}}>
                  <Result
                    status="error"
                    title={t('error.resourcesLoadFailed', '工作空间资源加载失败')}
                    subTitle={
                      bootstrapError instanceof Error ? bootstrapError.message : t('error.requestFailed', '请求失败')
                    }
                    extra={
                      <TableActions
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'retry',
                            sort: 0,
                            type: 'primary',
                            text: t('action.retry', '重试'),
                            onClick: retryBootstrap,
                          },
                        ]}
                      />
                    }
                  />
                </div>
              ) : (
                <NotificationProvider
                  key={JSON.stringify(queryScope)}
                  enabled={routesEnabled}
                  availablePaths={availablePaths}
                >
                  <HostShell
                    routes={res?.routes}
                    leafRoutes={leafRoutes}
                    availablePaths={availablePaths}
                    remoteRegistryKey={remoteRegistryKey}
                    queryScopeKey={JSON.stringify(queryScope)}
                    routesReady={routesEnabled && remotesReady}
                    refreshKeyMap={refreshKeyMap}
                    t={t}
                    tenantType={currentTenantType}
                  />
                </NotificationProvider>
              )}
            </HashRouter>
            <MandatoryTwoFactorModal
              open={requiresTwoFactorSetup}
              onCompleted={() => {
                void workspaceUserQuery.refetch();
              }}
              onLogout={() => {
                void redirectToLogout();
              }}
            />
            <Modal
              title={t('session.expiring.title', '登录会话即将过期')}
              open={Boolean(sessionWatch.warning) && !sessionExiting}
              onCancel={sessionWatch.dismissWarning}
              maskClosable={false}
              footer={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={
                    sessionWatch.warning?.reason === 'idle'
                      ? [
                          {
                            key: 'logout',
                            sort: 0,
                            text: t('session.expiring.logout', '退出登录'),
                            disabled: sessionWatch.extending,
                          },
                          {
                            key: 'extend',
                            sort: 1,
                            type: 'primary',
                            text: t('session.expiring.continue', '继续保持登录'),
                            loading: sessionWatch.extending,
                          },
                        ]
                      : [
                          {
                            key: 'dismiss',
                            sort: 0,
                            type: 'primary',
                            text: t('session.expiring.acknowledge', '我知道了'),
                          },
                        ]
                  }
                  onButtonEvents={{
                    extend: () => {
                      void sessionWatch.extendNow();
                    },
                    logout: () => {
                      void redirectToLogout();
                    },
                    dismiss: sessionWatch.dismissWarning,
                  }}
                />
              }
            >
              {sessionWatch.warning?.reason === 'idle'
                ? t(
                    'session.expiring.idleDescription',
                    '当前登录状态将在约 {minutes} 分钟后因长时间未操作而失效。点击“继续保持登录”即可延长会话，避免未保存内容丢失。',
                    {minutes: Math.max(1, Math.ceil((sessionWatch.warning?.remainingSeconds ?? 60) / 60))},
                  )
                : t(
                    'session.expiring.absoluteDescription',
                    '当前登录已接近最大有效时长，将在约 {minutes} 分钟后需要重新登录，请先保存当前未提交的编辑内容。',
                    {minutes: Math.max(1, Math.ceil((sessionWatch.warning?.remainingSeconds ?? 60) / 60))},
                  )}
            </Modal>
            <Modal
              title={
                <>
                  <QuestionCircleOutlined style={{marginRight: 6}} />
                  {t('shortcuts.title', '快捷键')}
                </>
              }
              open={shortcutsOpen}
              onCancel={() => setShortcutsOpen(false)}
              footer={null}
              width={400}
            >
              <ShortcutsTable
                storageKey="host.shortcuts"
                query={{mode: 'local', scope: 'complete', fields: {key: {type: 'string'}, desc: {type: 'string'}}}}
                dataSource={shortcuts}
                pagination={false}
                size="small"
                rowKey="key"
                columns={[
                  {
                    title: t('shortcuts.column.key', '快捷键'),
                    dataIndex: 'key',
                    width: 160,
                    render: (v: string) => (
                      <kbd
                        style={{
                          background: 'rgba(0,0,0,0.06)',
                          border: '1px solid rgba(0,0,0,0.12)',
                          borderRadius: 4,
                          padding: '2px 8px',
                          fontFamily: 'monospace',
                          fontSize: 12,
                        }}
                      >
                        {v}
                      </kbd>
                    ),
                  },
                  {title: t('shortcuts.column.description', '说明'), dataIndex: 'desc'},
                ]}
              />
            </Modal>
          </AntApp>
        </ConfigProvider>
      </AppearanceContext.Provider>
    </div>
  );
};

export default App;
